package universe.constellation.orion.viewer.view

import kotlin.math.abs
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.TextUtils
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import universe.constellation.orion.viewer.Controller
import universe.constellation.orion.viewer.LayoutData
import universe.constellation.orion.viewer.PageInfo
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.bitmap.FlexibleBitmap
import universe.constellation.orion.viewer.document.Document
import universe.constellation.orion.viewer.geometry.RectF
import universe.constellation.orion.viewer.layout.LayoutPosition
import universe.constellation.orion.viewer.layout.SimpleLayoutStrategy
import universe.constellation.orion.viewer.logTrace
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import universe.constellation.orion.viewer.traceTiming


private const val STORE_SHRINK_PERCENT = 75

/* The loading indicator on a page not rendered yet, at most this big. */
private const val MAX_LOADING_ICON_DP = 64

enum class PageState(val interactWithUUI: Boolean) {
    STUB(false),
    CALC_GEOMETRY(false),
    SIZE_AND_BITMAP_CREATED(true),
    DESTROYED(false)
}

class PageView(
    pageNum: Int,
    document: Document,
    controller: Controller,
    rootJob: Job,
    val pageLayoutManager: PageLayoutManager
): CorePageView(pageNum, document, controller, rootJob) {

    val layoutData: LayoutData = LayoutData().apply {
        wholePageRect.set(pageLayoutManager.defaultSize())
    }

    internal var scene: OrionDrawScene? = null


    @Volatile
    var bitmap: FlexibleBitmap? = null

    //TODO reset on lp changes
    @Volatile
    var state: PageState = PageState.STUB

    @Volatile
    var pageInfo: PageInfo? = null

    init {
        wholePageRect.set(pageLayoutManager.defaultSize())
    }

    val layoutInfo: LayoutPosition = LayoutPosition(pageNumber = pageNum)

    @Volatile
    lateinit var pageInfoJob: Job
        private set

    @Volatile
    var lastMainRenderingJob: Job? = null
        private set


    fun init() {
       reinit("init", Operation.DEFAULT)
    }

    fun destroy() {
        logTrace { "Page view $pageNum: destroying" }
        state = PageState.DESTROYED
        cancelChildJobs(allJobs = true)
        bitmap?.disableAll(controller.bitmapCache)

        controller.scope.launch {
            waitJobsCancellation(allJobs = true)
            freePagePointer()
//            shrinkMupdfStore(STORE_SHRINK_PERCENT, "page $pageNum destroyed")
//            logNativeMemory("page $pageNum destroyed", force = true)
//            logNativeMemoryBreakdown("page $pageNum destroyed")
        }
    }

    private fun freePagePointer() {
        page.destroy()
    }

    fun reinit(marker: String = "reinit", operation: Operation = Operation.DEFAULT) {
        if (state == PageState.SIZE_AND_BITMAP_CREATED) return
        logTrace { "Page $pageNum $marker $state $document" }
        cancelChildJobs()
        if (::pageInfoJob.isInitialized) {
            pageInfoJob.cancel()
        }

        pageInfo = null
        pageInfoJob = dataPageScope.launchTracked(Dispatchers.Main) {
            val info = getPageInfo(controller.layoutStrategy as SimpleLayoutStrategy)
            if (isActive) {
                controller.layoutStrategy.reset(layoutInfo, info)
                initBitmap(layoutInfo, info, operation)
            }
        }
    }

    private fun initBitmap(layoutInfo: LayoutPosition, info: PageInfo, operation: Operation) {
        if (state == PageState.SIZE_AND_BITMAP_CREATED) return
        val oldSize = Rect(wholePageRect)
        wholePageRect.set(0, 0, layoutInfo.x.pageDimension, layoutInfo.y.pageDimension)
        bitmap = bitmap?.resize(wholePageRect.width(), wholePageRect.height(), controller.bitmapCache)
            ?: pageLayoutManager.bitmapManager.createDefaultBitmap(wholePageRect.width(), wholePageRect.height(), pageNum)
        logTrace { "PageView.initBitmap $pageNum ${controller.document} $wholePageRect" }
        pageInfo = info
        setInitialLayoutAndXPosition(operation, state)
        state = PageState.SIZE_AND_BITMAP_CREATED
        pageLayoutManager.onPageSizeCalculated(this, oldSize, info, operation)
    }

    fun draw(canvas: Canvas, scene: OrionDrawScene) {
        canvas.save()
        try {
            canvas.translate(layoutData.position.x, layoutData.position.y)
            val loadError = page.loadError
            if (state == PageState.SIZE_AND_BITMAP_CREATED && loadError != null) {
                logTrace { "Draw broken page $pageNum: $loadError" }
                drawBrokenPage(canvas, scene, loadError)
            } else if (state == PageState.SIZE_AND_BITMAP_CREATED && bitmap != null) {
                //draw bitmap
                logTrace { "Draw page $pageNum in state $state ${bitmap?.width} ${bitmap?.height} " }
                draw(canvas, bitmap!!, scene.defaultPaint!!, scene)
            } else {
                logTrace { "Draw border $pageNum in state $state" }
                drawBlankLoadingPage(canvas, scene)
                drawBorder(canvas, scene)
            }
        } finally {
            canvas.restore()
        }
    }

    internal fun precacheData() {
        readRawSizeFromUI()
        readPageDataFromUI()
    }

    /** Whether the page shows its final picture: laid out and its visible part rendered, or broken. */
    val isVisiblePartRendered: Boolean
        get() {
            if (state != PageState.SIZE_AND_BITMAP_CREATED) return false
            if (page.loadError != null) return true
            val visible = visibleRect() ?: return true
            return bitmap?.isRendered(visible) == true
        }

    fun visibleRect(): Rect? {
        return layoutData.visibleOnScreenPart(pageLayoutManager.sceneRect)
    }

    private fun setInitialLayoutAndXPosition(operation: Operation, oldState: PageState) {
        val pageWidth = wholePageRect.width()
        val sceneWidth = pageLayoutManager.sceneRect.width()

        if (pageWidth <= sceneWidth) {
            layoutData.position.x = ((sceneWidth - pageWidth) / 2).toFloat()
        } else {
            if (operation != Operation.PINCH_ZOOM || oldState == PageState.STUB) {
                layoutData.position.x = -layoutInfo.x.offset.toFloat()
            }
        }
    }

    internal fun renderVisible(): Job? {
        if (!isOnScreen) {
            logTrace { "Non visible $pageNum" }
            lastMainRenderingJob = null
        } else {
            lastMainRenderingJob = renderingScopeOnUI.launchTracked {
                layoutData.visibleOnScreenPart(pageLayoutManager.sceneRect)?.let {
                    render(it, true, "Render visible")
                }
            }
        }
        return lastMainRenderingJob
    }

    fun renderInvisible(rect: Rect, tag: String, joinJob: Job?) {
        //TODO yield
        if (Rect.intersects(rect, wholePageRect)) {
            renderingScopeOnUI.launchTracked {
                joinJob?.join()
                render(rect, false, "Render invisible $tag")
            }
        }
    }

    private suspend fun render(rect: Rect, fromUI: Boolean, tag: String) {
        readPageDataFromUI().fastJoin()

        val layoutStrategy = controller.layoutStrategy
        if (!(layoutStrategy.viewWidth > 0 &&  layoutStrategy.viewHeight > 0)) return

        if (state != PageState.SIZE_AND_BITMAP_CREATED) {
            return
        }
        //val bound = tempRegion.bounds
        val bound = Rect(rect)
        val bitmap = bitmap!!

        withContext(renderingScope.coroutineContext) {
            traceTiming({ "$tag $pageNum page in rendering engine: $bound" }) {
                bitmap.render(bound, layoutInfo, page)
            }
        }

        if (coroutineContext.isActive) {
            if (fromUI) {
                logTrace { "PageView ($tag) invalidate: $pageNum $layoutData ${scene != null}" }
                with(pageLayoutManager) {
                    if (this@PageView.isActivePage) {
                        scene.invalidate()
                    }
                }
            }
        } else {
            logTrace { "PageView.render $pageNum $layoutData: canceled" }
        }
    }

    private val drawTmp  = Rect()
    private val drawTmpF  = RectF()
    private val sceneTmpF  = RectF()

    private fun draw(canvas: Canvas, bitmap: FlexibleBitmap, defaultPaint: Paint, scene: OrionDrawScene) {
        drawBlankLoadingPage(canvas, scene)
        bitmap.draw(canvas, calcDrawRect(scene) ?: return, defaultPaint)
        drawBorder(canvas, scene)
        scene.runAdditionalTaskInPageCanvasAndCoord(canvas, pageNum)
    }

    private fun drawBlankLoadingPage(
        canvas: Canvas,
        scene: OrionDrawScene
    ) {
        val pageRect = layoutData.wholePageRect
        canvas.drawRect(
            pageRect,
            scene.stuff.blankPagePaint
        )
        /* Capped: before Android 5 VectorDrawableCompat draws through a cached bitmap of its own
           size, and a tenth of a page zoomed in a lot made it megabytes (OOM on Android 4). */
        val size = min(min(pageRect.width(), pageRect.height()) / 10, (MAX_LOADING_ICON_DP * scene.resources.displayMetrics.density).toInt())
        scene.loadingDrawable.setBounds(
            pageRect.centerX() - size / 2,
            pageRect.centerY() - size / 2,
            pageRect.centerX() + size / 2,
            pageRect.centerY() + size / 2
        )
        scene.loadingDrawable.draw(canvas)
    }

    private val brokenPageTitle by lazy {
        controller.activity.getString(R.string.page_cannot_be_displayed, pageNum + 1)
    }

    /**
     * A page the engine failed to load has nothing to render: instead of the loading indicator,
     * which would spin forever, it says so, with the engine's own message underneath (usually
     * about a broken or unsupported image). Both lines are shrunk to the page width.
     */
    private fun drawBrokenPage(canvas: Canvas, scene: OrionDrawScene, loadError: String) {
        val pageRect = layoutData.wholePageRect
        canvas.drawRect(pageRect, scene.stuff.blankPagePaint)

        val paint = scene.stuff.errorTextPaint
        val density = controller.activity.resources.displayMetrics.density
        val titleSize = (pageRect.width() / 16f).coerceIn(12 * density, 24 * density)
        val maxWidth = pageRect.width() * 0.9f
        val centerX = pageRect.exactCenterX()
        val centerY = pageRect.exactCenterY()

        paint.textSize = titleSize
        val title = TextUtils.ellipsize(brokenPageTitle, paint, maxWidth, TextUtils.TruncateAt.END)
        canvas.drawText(title, 0, title.length, centerX, centerY - paint.descent(), paint)

        paint.textSize = titleSize * 0.75f
        val details = TextUtils.ellipsize(loadError, paint, maxWidth, TextUtils.TruncateAt.END)
        canvas.drawText(details, 0, details.length, centerX, centerY - paint.ascent(), paint)

        drawBorder(canvas, scene)
    }

    private fun calcDrawRect(scene: OrionDrawScene): Rect? {
        if (scene.inScalingMode && scene.scale < 1f)
            return layoutData.wholePageRect
        else {
            sceneTmpF.set(pageLayoutManager.sceneRect)
            sceneTmpF.offset(-layoutData.position.x, -layoutData.position.y)

            drawTmpF.set(layoutData.wholePageRect)
            if (drawTmpF.intersect(sceneTmpF)) {
                drawTmp.set(
                    floor(drawTmpF.left).toInt(),
                    floor(drawTmpF.top).toInt(),
                    ceil(drawTmpF.right).toInt(),
                    ceil(drawTmpF.bottom).toInt()
                )
                return drawTmp
            }
        }
        return null
    }

    private val borderRect = RectF()

    /*
     * A hairline on a whole coordinate falls between two pixels and is drawn half dark in both:
     * half a pixel out, it takes the pixels right outside the page, one dark pixel wide, and
     * leaves the page itself whole. In the gap between pages the borders of both fill it; with no
     * gap the next page covers this one's bottom line and its own top line remains, one pixel.
     * A side off the screen is simply not seen. The one exception: a centered page as wide as the
     * screen or 1 px narrower has room for one side only, which would make it look shifted; it
     * gets the top and the bottom lines alone, the screen edges bound it.
     */
    private fun drawBorder(
        canvas: Canvas,
        scene: OrionDrawScene,
    ) {
        if (!controller.drawBorder.value) return
        val paint = scene.borderPaint!!
        borderRect.set(layoutData.wholePageRect)
        borderRect.inset(-0.5f, -0.5f)
        //on the screen, as a pinch shows the page
        val left = scene.screenX(layoutData.position.x + layoutData.wholePageRect.left)
        val right = scene.screenX(layoutData.position.x + layoutData.wholePageRect.right)
        val screenRight = pageLayoutManager.sceneRect.right
        val oneSideOnly = (left >= 1) != (right <= screenRight - 1)
        if (oneSideOnly && abs(left - (screenRight - right)) <= 1) {
            canvas.drawLine(borderRect.left, borderRect.top, borderRect.right, borderRect.top, paint)
            canvas.drawLine(borderRect.left, borderRect.bottom, borderRect.right, borderRect.bottom, paint)
        } else {
            canvas.drawRect(borderRect, paint)
        }
    }

    fun invalidateAndUpdate() {
        invalidateAndDecreaseToCalcGeom()
        reinit(operation = Operation.DEFAULT)
    }

    fun invalidateAndDecreaseToCalcGeom() {
        if (state != PageState.STUB) {
            state = PageState.CALC_GEOMETRY
        }
        cancelChildJobs()
    }

    fun getSceneRect(pageRect: RectF): RectF {
        val rect = android.graphics.RectF(pageRect)
        val layoutInfo = layoutInfo
        val zoom  = layoutInfo.docZoom
        rect.zoom(zoom.toFloat())
        rect.offset(-layoutInfo.x.marginLeft.toFloat(), -layoutInfo.y.marginLeft.toFloat())
        rect.offset(layoutData.position)
        return rect
    }

}

val PageView.isOnScreen
    get() = pageLayoutManager.isVisible(this)

val PageView.height: Int
    get() = wholePageRect.height()

val PageView.width: Int
    get() = wholePageRect.width()

val PageView.wholePageRect
    get() = layoutData.wholePageRect

val PageView.pageEndY: Float
    get() = layoutData.position.y + wholePageRect.height()

//suspend fun <T> Deferred<T>.getOrAwait(): T {
//    if (isCompleted)  {
//        coroutineContext.ensureActive()
//    } else {
//
//    }
//}
//
//
suspend fun <T> Deferred<T>.fastJoin() {
    if (isCompleted)  {
        coroutineContext.ensureActive()
    } else {
        join()
    }
}
