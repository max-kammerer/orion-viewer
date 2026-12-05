/*
 * Orion Viewer - pdf, djvu, xps and cbz file viewer for android devices
 *
 * Copyright (C) 2011-2013  Michael Bogdanov & Co
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package universe.constellation.orion.viewer

import android.app.ActivityManager
import android.content.Context.ACTIVITY_SERVICE
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import universe.constellation.orion.viewer.bitmap.DeviceInfo
import universe.constellation.orion.viewer.document.Document
import universe.constellation.orion.viewer.document.LinkTarget
import universe.constellation.orion.viewer.document.OutlineItem
import universe.constellation.orion.viewer.document.Page
import universe.constellation.orion.viewer.document.PageLink
import universe.constellation.orion.viewer.document.TextAndSelection
import universe.constellation.orion.viewer.document.findAt
import universe.constellation.orion.viewer.document.lastPageNum0
import universe.constellation.orion.viewer.document.toDocPlace
import universe.constellation.orion.viewer.document.withPage
import universe.constellation.orion.viewer.layout.CropMargins
import universe.constellation.orion.viewer.layout.LayoutPosition
import universe.constellation.orion.viewer.layout.LayoutStrategy
import universe.constellation.orion.viewer.util.ColorUtil
import universe.constellation.orion.viewer.view.PageLayoutManager
import universe.constellation.orion.viewer.view.PageView
import universe.constellation.orion.viewer.view.ViewDimensionAware

class Controller(
    val activity: OrionViewerActivity,
    val document: Document,
    val layoutStrategy: LayoutStrategy,
    val rootJob: Job = Job(),
    val context: CoroutineDispatcher = Dispatchers.Default
) : ViewDimensionAware {

    val scope = CoroutineScope(context + rootJob)

    @OptIn(ExperimentalCoroutinesApi::class)
    val renderingDispatcher = Dispatchers.Default.limitedParallelism(
        (Runtime.getRuntime().availableProcessors() - 1).coerceAtLeast(1)
    )

    internal var bitmapCache: BitmapCache = BitmapCache()

    private val layoutInfo: LayoutPosition?
        get() = pageLayoutManager.currentPageLayout()

    private val listener: DocumentViewAdapter

    lateinit var screenOrientation: String

    private var lastScreenSize: Point? = null

    private var contrast: Int = 0
    private var threshold: Int = 0

    private var hasPendingEvents = false

    val drawBorder = activity.globalOptions.DRAW_PAGE_BORDER

    lateinit var pageLayoutManager: PageLayoutManager

    /* Before init() the page layout manager doesn't exist yet: it takes the current gap itself. */
    fun changePageGap(gapDp: Int) {
        if (::pageLayoutManager.isInitialized) pageLayoutManager.changePageGap(gapDp)
    }

    var cropPadding = 5

    init {
        log("Creating controller for `$document`")
        listener = object : DocumentViewAdapter() {
            override fun renderingParametersChanged() {
                log("viewParametersChanged")
                hasPendingEvents = if (this@Controller.activity._isResumed) {
                    pageLayoutManager.forcePageUpdate()
                    false
                } else {
                    true
                }
            }
        }

        cropPadding = activity.dpToPixels(5f)
    }

    /** Jumps remember the place they leave, so [navigateBack] can return to it. */
    val history = NavigationHistory()

    /** Where the last [NavKind.STEP] landed: the series goes on while the user is still there. */
    private var lastStepTarget: DocPlace? = null

    /**
     * The single way to move to a place in the document. [kind] decides whether the current
     * place is remembered in [history]; every move opens the target in single page mode.
     */
    @JvmOverloads
    fun goTo(place: DocPlace, kind: NavKind = NavKind.JUMP): PageView? {
        log("Controller goTo $document $place: $kind")
        val current = currentPlace()
        val remember = when (kind) {
            NavKind.JUMP -> true
            NavKind.STEP -> lastStepTarget?.let { current?.isSamePlace(it) } != true
            NavKind.PAGING -> false
        }
        if (remember && current != null) history.leave(current)
        lastStepTarget = place.takeIf { kind == NavKind.STEP }
        val page = place.page.coerceIn(0, pageCount - 1)
        return pageLayoutManager.renderPageAtFraction(page, place.xFraction, place.yFraction, true)
    }

    /** How document pages map to the numbers printed in the book, see the book options. */
    var pageNumbering = PageNumbering()
        private set

    private var logicalPageOffset = 0
    private var pagesPerSheet = 1

    fun changeLogicalPageOffset(offset: Int) {
        logicalPageOffset = offset
        updatePageNumbering()
    }

    fun changePagesPerSheet(pagesPerSheet: Int) {
        this.pagesPerSheet = pagesPerSheet
        updatePageNumbering()
    }

    private fun updatePageNumbering() {
        val numbering = PageNumbering(logicalPageOffset, pagesPerSheet)
        if (numbering != pageNumbering) {
            log("New page numbering $numbering")
            pageNumbering = numbering
            //the status bar takes the page label on redraw
            activity.view.postInvalidate()
        }
    }

    /** Book page numbers of the current document page. */
    fun currentPageNumbers(): IntRange = pageNumbering.numbersOn(currentPage)

    /** Jump to the document page holding the book page [number] as printed. */
    fun goToBookPage(number: Int, kind: NavKind = NavKind.JUMP): PageView? =
        goToPage(pageNumbering.docPageOf(number, pageCount), kind)

    /**
     * Ends browsing that moved with [NavKind.PAGING] (the goto dialog): one history entry for the
     * place it started from, as a single jump would leave, unless it came back there.
     */
    fun commitBrowsingFrom(origin: DocPlace) {
        val current = currentPlace() ?: return
        if (!current.isSamePlace(origin)) history.leave(origin)
        lastStepTarget = null
    }

    /** Document pages behind a jump of [bookPages] book pages. */
    fun docPagesFor(bookPages: Int): Int = if (pageNumbering.isSpread) (bookPages + 1) / 2 else bookPages

    @JvmOverloads
    fun goToPage(pageNum: Int, kind: NavKind = NavKind.JUMP): PageView? = goTo(DocPlace(pageNum), kind)

    /** Reopens the document where it was closed: the saved pixel offsets and page mode are used as is. */
    fun restorePosition(info: LastPageInfo): PageView? {
        log("Controller restorePosition $document ${info.pageNumber}: ${info.newOffsetX} ${info.newOffsetY}")
        return pageLayoutManager.renderPageAt(info.pageNumber, -info.newOffsetX, -info.newOffsetY, info.isSinglePageMode)
    }

    fun navigateBack(): Boolean = navigateHistory { history.back(it) }

    fun navigateForward(): Boolean = navigateHistory { history.forward(it) }

    private inline fun navigateHistory(step: (DocPlace) -> DocPlace?): Boolean {
        val target = step(currentPlace() ?: return false) ?: return false
        goTo(target, NavKind.PAGING)
        return true
    }

    fun currentPlace(): DocPlace? = pageLayoutManager.currentPageLayout()?.toDocPlace()

    /**
     * The link under the scene point (view pixels), if the page there has one. Runs on the UI
     * thread on every tap, so only links already read by the page view are consulted: a tap
     * that lands before they are loaded is an ordinary tap.
     */
    fun findLinkAt(x: Float, y: Float): PageLink? {
        val probe = Rect(x.toInt() - 1, y.toInt() - 1, x.toInt() + 1, y.toInt() + 1)
        val hit = pageLayoutManager.findPageAndPageRect(probe).firstOrNull() ?: return null
        val pageRect = hit.absoluteRectWithoutCrop
        return hit.page.loadedLinks()?.findAt(pageRect.exactCenterX(), pageRect.exactCenterY())
    }

    /** Follows the link under the scene point; false when there is none. */
    fun openLinkAt(x: Float, y: Float): Boolean {
        val link = findLinkAt(x, y) ?: return false
        log("Following $link")
        followLink(link)
        return true
    }

    /** An internal link is a jump (the place left is remembered), an external one is handed to the activity. */
    fun followLink(link: PageLink) {
        when (val target = link.target) {
            is LinkTarget.Internal -> {
                val place = document.withPage(target.page) { target.toDocPlace(getPageSize()) }
                goTo(place, NavKind.JUMP)
            }
            is LinkTarget.External -> activity.openExternalLink(target.uri)
        }
    }

    fun processPendingEvents() {
        if (hasPendingEvents) {
            log("Processing pending updates...")
            sendViewChangeNotification()
        }
    }

    override fun onDimensionChanged(newWidth: Int, newHeight: Int) {
        if (newWidth > 0 && newHeight > 0) {
            log("New screen size ${newWidth}x$newHeight")
            layoutStrategy.setViewSceneDimension(newWidth, newHeight)
            val options = activity.globalOptions
            layoutStrategy.changeOverlapping(options.horizontalOverlapping, options.verticalOverlapping)
            pageLayoutManager.onDimensionChanged(newWidth, newHeight)
            sendViewChangeNotification()
        }
    }

    fun drawNext(): PageView? {
        return pageLayoutManager.renderNextOrPrev(true, isTapNavigation = true)
    }

    fun drawPrev(): PageView? {
        return pageLayoutManager.renderNextOrPrev(false, isTapNavigation = true)
    }

    /** Applies a finished pinch: [offsetX], [offsetY] are those the scene drew it with, see [universe.constellation.orion.viewer.util.MoveUtil.calcOffset]. */
    fun translateAndZoom(zoomScaling: Float, endFocus: PointF, offsetX: Float, offsetY: Float) {
        layoutInfo?.let {
            layoutStrategy.changeZoom((10000.0f * zoomScaling * it.docZoom).toInt())
            pageLayoutManager.performTouchZoom(zoomScaling, endFocus, offsetX, offsetY)
            //TODO split notification into page geometry and book info
            //sendViewChangeNotification()
        }
    }

    fun changeZoom(zoom: Int) {
        if (layoutStrategy.changeZoom(zoom)) {
            sendViewChangeNotification()
        }
    }

    val zoom10000Factor: Int
        get() = layoutStrategy.zoom

    val currentPageZoom: Double
        get() = layoutInfo?.docZoom ?: 1.0

    fun changeCropMargins(cropMargins: CropMargins) {
        if (layoutStrategy.changeCropMargins(cropMargins)) {
            //TODO: cache auto crop and reset it here
            sendViewChangeNotification()
        }
    }

    val margins: CropMargins
        get() = layoutStrategy.margins

    fun destroy() {
        activity.subscriptionManager.unSubscribe(listener)
        activity.view.pageLayoutManager = null

        if (::pageLayoutManager.isInitialized)
            pageLayoutManager.destroy()

        GlobalScope.launch(Dispatchers.Default) {
            log("Destroying controller for $document...")
            rootJob.cancelAndJoin()
            if (context != Dispatchers.Default && context is ExecutorCoroutineDispatcher) {
                context.close()
            }
            document.destroy()
            bitmapCache.free()
        }
    }

    fun onPause() {
    }

    fun changeOverlap(horizontal: Int, vertical: Int) {
        if (layoutStrategy.changeOverlapping(horizontal, vertical)) {
            sendViewChangeNotification()
        }
    }

    var rotation: Int
        get() = layoutStrategy.rotation
        set(rotation) {
            if (layoutStrategy.changeRotation(rotation)) {
                sendViewChangeNotification()
            }
        }

    val currentPage: Int
        get() = pageLayoutManager.currentPageLayout()?.pageNumber
            ?: errorInDebugOr("No active page $document") { 0 }

    val pageCount: Int
        get() = document.pageCount


    fun init(info: LastPageInfo, viewWidth: Int, viewHeight: Int) {
        task("init controller: viewWidth=$viewWidth viewHeight=$viewHeight") {
            document.setContrast(info.contrast)
            document.setThreshold(info.threshold)

            layoutStrategy.init(info, activity.globalOptions)
            logicalPageOffset = info.logicalPageOffset
            pagesPerSheet = info.pagesPerSheet
            updatePageNumbering()
            history.restore(info.navigationHistory)

            lastScreenSize = Point(info.screenWidth, info.screenHeight)
            changeOrinatation(screenOrientation)
            changeColorMode(info.colorMode, false)

            pageLayoutManager = PageLayoutManager(this, activity.view)
            activity.subscriptionManager.addDocListeners(listener)
            activity.view.pageLayoutManager = pageLayoutManager

            onDimensionChanged(viewWidth, viewHeight)
        }
    }

    fun serializeAndSave(info: LastPageInfo, activity: OrionBaseActivity) {
        layoutStrategy.serialize(info)
        pageLayoutManager.serialize(info)
        info.newOffsetX = layoutInfo?.x?.offset ?: 0
        info.newOffsetY = layoutInfo?.y?.offset ?: 0
        info.pageNumber = layoutInfo?.pageNumber ?: 0
        info.screenOrientation = screenOrientation
        info.navigationHistory = history.serialize()
        info.save(activity)
    }

    private fun sendViewChangeNotification() {
        activity.subscriptionManager.sendViewChangeNotification()
    }

    val direction: String
        get() = layoutStrategy.walker.order.name

    val layout: Int
        get() = layoutStrategy.layout

    fun setDirectionAndLayout(walkOrder: String, pageLayout: Int) {
        if (layoutStrategy.changeWalkOrder(walkOrder) or layoutStrategy.changePageLayout(pageLayout)) {
            sendViewChangeNotification()
        }
    }

    fun changetWalkOrder(walkOrder: String) {
        if (layoutStrategy.changeWalkOrder(walkOrder)) {
            sendViewChangeNotification()
        }
    }

    fun changetPageLayout(pageLayout: Int) {
        if (layoutStrategy.changePageLayout(pageLayout)) {
            sendViewChangeNotification()
        }
    }

    fun changeContrast(contrast: Int) {
        if (this.contrast != contrast) {
            this.contrast = contrast
            document.setContrast(contrast)
            sendViewChangeNotification()
        }
    }

    fun changeThreshhold(threshold: Int) {
        if (this.threshold != threshold) {
            this.threshold = threshold
            document.setThreshold(threshold)
            sendViewChangeNotification()
        }
    }

    //zero based
    val isEvenPage: Boolean
        get() = currentPage.isZeroBasedEvenPage

    fun changeOrinatation(orientationId: String) {
        screenOrientation = orientationId
        log("New orientation $screenOrientation")
        var realOrintationId = orientationId
        if ("DEFAULT" == orientationId) {
            realOrintationId = activity.applicationDefaultOrientation
        }
        activity.changeOrientation(activity.getScreenOrientation(realOrintationId))
    }

    fun changeColorMode(colorMode: String, invalidate: Boolean) {
        activity.fullScene.setColorMatrix(ColorUtil.getColorMode(colorMode))
        if (invalidate) {
            activity.view.invalidate()
        }
    }

    fun getOutline(): Array<OutlineItem>? = document.outline

    suspend fun authenticate(password: String): Boolean {
        val result = withContext(context) { document.authenticate(password) }
        if (result) {
            sendViewChangeNotification()
        }
        return result
    }

    fun createPageView(pageNum: Int): PageView {
        return PageView(
            pageNum,
            document,
            controller = this,
            rootJob = rootJob,
            pageLayoutManager = pageLayoutManager
        ).apply { init() }
    }

    companion object {
        //https://docs.oracle.com/javase/7/docs/api/java/util/regex/Pattern.html
        val PUNCTUATION_CHARS = "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~".toSet()
    }

    fun getDeviceInfo(): DeviceInfo {
        val am = activity.getSystemService(ACTIVITY_SERVICE) as ActivityManager
        Runtime.getRuntime().maxMemory() / 1024
        Runtime.getRuntime().totalMemory()
        val dm = DisplayMetrics()
        activity.windowManager.defaultDisplay.getMetrics(dm);

        val width = dm.widthPixels
        val height = dm.heightPixels
        return DeviceInfo(am.memoryClass, width, height, Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1)
    }

    override fun toString(): String {
        return "Controller for $document (controller identity hashCode=${System.identityHashCode(this)}})"
    }

    suspend fun <T> runInBackground(body: Controller.() -> T): T {
        return withContext(context + rootJob) {
            this@Controller.body()
        }
    }

    fun runInScope(body: suspend Controller.() -> Unit) {
        scope.launch {
            this@Controller.body()
        }
    }
}

val Controller.lastPageNum0
    get() = document.lastPageNum0
