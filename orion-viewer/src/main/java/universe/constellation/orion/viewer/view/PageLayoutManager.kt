package universe.constellation.orion.viewer.view

import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.math.MathUtils
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import universe.constellation.orion.viewer.BuildConfig
import universe.constellation.orion.viewer.Controller
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.PageInfo
import universe.constellation.orion.viewer.bitmap.BitmapManager
import universe.constellation.orion.viewer.errorInDebug
import universe.constellation.orion.viewer.layout.LayoutPosition
import universe.constellation.orion.viewer.layout.calcPageLayout
import universe.constellation.orion.viewer.log
import universe.constellation.orion.viewer.logTrace
import universe.constellation.orion.viewer.offsetAtFraction
import universe.constellation.orion.viewer.selection.PageAndSelection
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round
import kotlin.math.truncate

private const val VISIBLE_PAGE_LIMIT = 5

class PageLayoutManager(val controller: Controller, val scene: OrionDrawScene) {

    /** Pixels between consecutive pages in the continuous mode, see [changePageGap]. */
    var pageGap: Int = gapInPixels(controller.activity.globalOptions.PAGE_GAP.value)
        private set

    /** The PAGE_GAP option, in dp, to whole pixels: pages stand at whole pixels, see [alignPages]. */
    private fun gapInPixels(gapDp: Int): Int =
        round(gapDp.coerceAtLeast(0) * controller.activity.resources.displayMetrics.density).toInt()

    /** Applies the PAGE_GAP option to the open book: the first page on the screen keeps its place. */
    fun changePageGap(gapDp: Int) {
        val gap = gapInPixels(gapDp)
        if (gap == pageGap) return
        pageGap = gap
        chainPages(activePages.indexOfFirst { it.isOnScreen }.coerceAtLeast(0))
        updateCacheAndRender()
        scene.invalidate()
    }

    class Callback(val page: Int, val job: CompletableJob, val body: (PageInfo) -> Unit)

    private val analytics = controller.activity.analytics

    private val handler = CoroutineExceptionHandler { _, ex ->
        errorInDebug("Processing error in PageLayoutManager", ex)
        analytics.error(ex)
    }

    val bitmapManager: BitmapManager = BitmapManager(this)

    val activePages: MutableList<PageView> = arrayListOf()

    val visiblePages: List<PageView>
        get() = activePages.filter { it.isActivePage }

    val PageView.isActivePage: Boolean
        get() = isOnScreen && (!isSinglePageMode || pageNum == activePage)

    private val PageView.isActiveOrOnScreen: Boolean
        get() = isOnScreen || pageNum == activePage

    private var onPageSizeCalculatedCallback: Callback? = null

    var isSinglePageMode = false

    private var activePage = -1

    val sceneRect = Rect(0, 0, scene.width, scene.height)

    private val tmpRect = Rect()
    private val tmpRectF = RectF()
    private val tmpRectF2 = RectF()


    private var sceneWidth: Int
        get() = sceneRect.width()
        set(value) {
            sceneRect.right = value
        }

    private var sceneHeight: Int
        get() = sceneRect.height()
        set(value)  {
            sceneRect.bottom = value
        }

    fun onDimensionChanged(newWidth: Int, newHeight: Int) {
        if (sceneWidth != newWidth || newHeight != sceneHeight) {
            log("New scene size: $newWidth $newHeight, old=$sceneRect")
            sceneWidth = newWidth
            sceneHeight = newHeight
            updateRenderingParameters()
        }
    }

    private fun updateRenderingParameters() {
        //zoom
        isSinglePageMode = false
        updateCacheAndRender()
    }

    fun forcePageUpdate() {
        activePages.forEach {
            it.invalidateAndUpdate()
            logTrace { "Page force update " + it.pageNum }
        }
    }

    fun destroy() {
        activePages.forEach {
            it.destroy()
        }
        activePages.clear()
    }

    /**
     * Lays the pages out where the pinch left them: the scene drew them scaled by [zoom] and
     * moved back by ([offsetX], [offsetY]), see [OrionDrawScene.onDraw], so the same here keeps
     * the picture in place, a finger move included. [endFocus] is where the fingers ended.
     */
    fun performTouchZoom(zoom: Float, endFocus: PointF, offsetX: Float, offsetY: Float) {
        activePages.forEach {
            it.invalidateAndDecreaseToCalcGeom()
        }

        val tmp = PointF()
        activePages.forEach {
            tmp.set(it.layoutData.position)
            tmp.zoom(zoom)
            tmp.offset(-offsetX, -offsetY)
            it.layoutData.position.set(tmp)
            it.wholePageRect.zoom(zoom)
        }
        alignPages(endFocus)

        //TODO delete pages
        activePages.forEach {
            it.reinit(operation = Operation.PINCH_ZOOM)
        }
    }

    /**
     * Puts the pages back at whole pixels with exactly [pageGap] between consecutive ones, the
     * page nearest to [focus] keeping its place: a zoom rounds the page sizes apart from their
     * positions, which leaves gaps of other widths, or holes when they should touch. Nearest,
     * not under: a pinch in a gap or past the first or the last page has none under it, and
     * aligning from a page off the screen would shift the visible ones.
     */
    private fun alignPages(focus: PointF) {
        if (activePages.isEmpty()) return
        val anchorIndex = activePages.indices.minBy { activePages[it].distanceY(focus.y) }
        activePages.forEach { it.layoutData.position.x = round(it.layoutData.position.x) }
        val anchor = activePages[anchorIndex].layoutData.position
        anchor.y = round(anchor.y)
        chainPages(anchorIndex)
    }

    /** Lays the pages out above and below the one at [anchorIndex], [pageGap] apart. */
    private fun chainPages(anchorIndex: Int) {
        for (i in anchorIndex + 1 until activePages.size) {
            activePages[i].layoutData.position.y = activePages[i - 1].pageEndY + pageGap
        }
        for (i in anchorIndex - 1 downTo 0) {
            val page = activePages[i]
            page.layoutData.position.y = activePages[i + 1].layoutData.position.y - page.height - pageGap
        }
    }

    /*
     * Pages move by whole pixels only: at a fractional position the filtered page bitmap is
     * blurred, and the page borders fall differently on every boundary.
     */
    private val scrollX = WholePixels()
    private val scrollY = WholePixels()

    fun currentPageLayout(): LayoutPosition? {
        val page = if (isSinglePageMode) {
            activePages.firstOrNull { it.pageNum == activePage && it.isOnScreen }
                //?: errorInDebugOr("No page in isSinglePageMode") { null }
        } else {
            activePages.firstOrNull { it.isOnScreen } //?: errorInDebugOr("No page in general mode") { null }
        }

        val layoutInfo = page?.layoutInfo ?: return null
        val position = page.layoutData.position
        layoutInfo.x.offset = -position.x.toInt()
        layoutInfo.y.offset = -position.y.toInt()
        return layoutInfo
    }

    private fun setSinglePageMode(enable: Boolean, page: Int) {
        isSinglePageMode = enable
        activePage = if (isSinglePageMode) page else -1
    }

    fun doScroll(xPos: Float, yPos: Float, distanceX: Float, distanceY: Float) {
        scene.unfreeze()
        setSinglePageMode(false, -1)
        doScrollAndDoRendering(xPos, yPos, distanceX, distanceY, isFingerMove = true)
        scene.postInvalidate()
    }

    private fun doScrollAndDoRendering(
        xPos: Float,
        yPos: Float,
        rawDistanceX: Float,
        rawDistanceY: Float,
        isTapNavigation: Boolean = false,
        isFingerMove: Boolean = false
    ) {
        /* Finger and fling moves keep the part of a pixel they haven't moved yet for the next
           move. Any other move is exact and drops it: added to a tap move, it made the page stop
           a pixel short of its edge, and at a page edge the next tap went to that pixel instead
           of the next page (issue #250). */
        if (!isFingerMove) {
            scrollX.reset()
            scrollY.reset()
        }
        val wholeY = scrollY.take(rawDistanceY)
        val distanceY2 = if (isTapNavigation) wholeY else clampLimits(wholeY)
        //stopped at the first or the last page: nothing left to scroll that way
        if (distanceY2 != wholeY) scrollY.reset()
        val distanceX = scrollX.take(rawDistanceX)
        if (distanceY2 == 0f && distanceX == 0f) {
            scene.invalidate()
            return
        }

        activePages.forEach {
            val layoutData = it.layoutData
            if (layoutData.containsY(yPos)) {
                val leftDelta = layoutData.globalLeft - sceneRect.left
                val righDelta = sceneRect.right - layoutData.globalRight
                if (layoutData.wholePageRect.width() < sceneRect.width()) {
                    if (abs(leftDelta - righDelta) >= abs(leftDelta - righDelta + 2 * distanceX)) {
                        layoutData.position.x += distanceX
                    }
                } else if (!isTapNavigation) {
                    var newDistance = 0f
                    if (distanceX > 0 && layoutData.globalLeft < 0) {
                        newDistance = MathUtils.clamp(distanceX, distanceX, sceneRect.left - layoutData.globalLeft)
                    } else if (distanceX < 0 && layoutData.globalRight > sceneRect.right) {
                        newDistance = -MathUtils.clamp(-distanceX, -distanceX, layoutData.globalRight - sceneRect.right)
                    }
                    layoutData.position.x += newDistance
                } else {
                    layoutData.position.x += distanceX
                }
            }

            doYScrollAndUpdateState(distanceY2, it)
        }
        updateCacheAndRender()
        dump()
    }

    private fun doYScrollAndUpdateState(
        distanceY: Float,
        it: PageView
    ) {
        it.layoutData.position.y += distanceY
        it.updateState()
    }

    private val toDestroy = hashSetOf<PageView>()

    fun updateCacheAndRender() {
//        logNativeMemory("scroll: ${activePages.size} active pages")
        updateCache()

        //stop rendering
        for (page in activePages) {
            page.cancelChildJobs()
        }

        //First of all: render single active page and precache data around
        if (isSinglePageMode) {
            val mainPage = activePages.firstOrNull { it.isActivePage }
            logTrace { "Render... ${mainPage?.pageNum}" }
            //if (mainPage?.state != PageState.SIZE_AND_BITMAP_CREATED) return
            val mainTask = mainPage?.renderVisible()
            mainPage?.precache(mainTask)
        }

        //Second of all: render active or hidden on screen pages
        for (page in activePages) {
            if (isSinglePageMode && page.isActivePage) continue
            page.renderVisible()
        }

        //Third do precaching for all
        for (page in activePages) {
            if (isSinglePageMode && page.isActivePage) continue
            page.precache(page.lastMainRenderingJob)
        }

        activePages.firstOrNull()?.takeIf { it.isOnScreen }?.precacheNeighbours(false)

        activePages.lastOrNull()?.takeIf { it.isOnScreen }?.precacheNeighbours(true)
    }

    private fun updateCache() {
        var head = true
        activePages.zipWithNext { f, s ->
            val oldState = f.state
            if (head && !s.isActiveOrOnScreen && !f.isActiveOrOnScreen) {
                toDestroy.add(f)
                f.destroy()
                logTrace { "updateCache: ${f.pageNum} destroyed" }
            } else {
                head = false
            }
            if (f.state != oldState) {
                logTrace { "updateCache: ${f.pageNum} newState=${f.state} oldState=$oldState" }
            }
        }

        head = true
        activePages.asReversed().zipWithNext { f, s ->
            val oldState = f.state
            if (head && !s.isActiveOrOnScreen && !f.isActiveOrOnScreen) {
                if (toDestroy.add(f)) {
                    f.destroy()
                    logTrace { "updateCache: ${f.pageNum} destroyed" }
                }
            } else {
                head = false
            }
            if (f.state != oldState) {
                logTrace { "updateCache: ${f.pageNum} newState=${f.state} oldState=$oldState" }
            }
        }
        activePages.removeAll(toDestroy)
        toDestroy.clear()
    }

    private fun clampLimits(distanceY: Float): Float {
        if (activePages.isNotEmpty()) {
            if (distanceY > 0) {
                val first = activePages.first()
                if (first.pageNum == 0) {
                    val pageYPos = first.layoutData.position.y
                    return MathUtils.clamp(distanceY, distanceY, max(0f, -pageYPos))
                }
            } else if (distanceY < 0) {
                val last = activePages.last()
                if (last.pageNum == controller.pageCount - 1) {
                    val bottomPage = last.layoutData.globalBottom
                    return -MathUtils.clamp(-distanceY, -distanceY, max(0f, bottomPage - sceneRect.bottom))
                }
            }
        }
        return distanceY
    }

    internal fun uploadPrevPage(page: PageView, addIfAbsent: Boolean = false): PageView? {
        if (page.pageNum <= 0) return null
        val prevPageNum = page.pageNum - 1
        val existingPage = activePages.firstOrNull { it.pageNum == prevPageNum }
        if (existingPage != null) {
            //updateStateAndRenderVisible(existingPage)
            return existingPage
        }

        val pageStart = page.layoutData.position.y
        if (pageStart > 5 || addIfAbsent) {
            val newView = controller.createPageView(prevPageNum)
            addPageInPosition(
                newView,
                0f,
                page.layoutData.position.y - newView.layoutData.wholePageRect.height() - pageGap,
                0
            )
            return newView
        }
        return null
    }

    internal fun uploadNextPage(page: PageView, addIfAbsent: Boolean = false): PageView? {
        val nextPageNum = page.pageNum + 1
        if (nextPageNum >= controller.pageCount) return null
        val existingPage = activePages.firstOrNull { it.pageNum == nextPageNum }
        if (existingPage != null) {
            return existingPage
        }

        val pageEnd = page.pageEndY + pageGap
        if (pageEnd < sceneHeight || addIfAbsent) {
            return addPageInPosition(nextPageNum, pageEnd)
        }
        return null
    }

    private fun addPageInPosition(pageNum: Int, pageYPos: Float): PageView {
        val view = controller.createPageView(pageNum)
        addPageInPosition(view, pageYPos = pageYPos)
        return view
    }

    private fun addPageInPosition(view: PageView, pageXPos: Float = 0f, pageYPos: Float, index: Int = activePages.size) {
        view.layoutData.position.y = pageYPos
        view.layoutData.position.x = pageXPos
        activePages.add(index, view)
        view.scene = scene
        view.updateState()
    }

    private fun PageView.updateState() {
        bitmapManager.actualizeActive(this)
    }

    fun findPageAndPageRect(screenRect: Rect): List<PageAndSelection> {
        return activePages.mapNotNull {
            val pageSelection = it.layoutData.pagePartOnScreen(screenRect, Rect()) ?: return@mapNotNull null
            log("page intersection: " + it.pageNum + " " + pageSelection)
            //TODO zoom and crop
            pageSelection.minusOffset(it.layoutData.position)
            val layoutInfo = it.layoutInfo
            val zoom  = layoutInfo.docZoom
            pageSelection.offset(layoutInfo.x.marginLeft, layoutInfo.y.marginLeft)
            pageSelection.set((pageSelection.left/zoom).toInt(),
                (pageSelection.top/zoom).toInt(),
                (pageSelection.right/zoom).toInt(), (pageSelection.bottom/zoom).toInt()
            )
            log("selection: " + it.pageNum + " " + pageSelection)
            PageAndSelection(it, pageSelection)
        }
    }

    /** Whether every page on the screen shows its final picture, see [PageView.isVisiblePartRendered]. */
    fun areVisiblePagesRendered(): Boolean {
        if (isSinglePageMode) {
            return activePages.firstOrNull { it.pageNum == activePage }?.isVisiblePartRendered ?: true
        }
        val onScreen = activePages.filter { it.isOnScreen }
        if (onScreen.isEmpty()) return activePages.isEmpty()
        /* the screen must be covered too: the pages coming into view are added only once the
           sizes of their neighbours are known, and would show up blank */
        val first = onScreen.first()
        val last = onScreen.last()
        if (first.pageNum > 0 && first.layoutData.position.y > sceneRect.top) return false
        if (last.pageNum < controller.pageCount - 1 && last.pageEndY < sceneRect.bottom) return false
        return onScreen.all { it.isVisiblePartRendered }
    }

    fun renderVisiblePages(canvas: Canvas, scene: OrionDrawScene) {
        if (isSinglePageMode) {
            val active = activePages.firstOrNull { it.pageNum == activePage }
            if (active != null) {
                renderPage(active, canvas, scene, true)
                return
            }
            errorInDebug("No active page for $activePage (page is null)")
        }

        var first = true
        activePages.forEach {
            if (it.isOnScreen) {
                renderPage(it, canvas, scene, first)
                first = false
            }
        }
    }

    private fun renderPage(
        it: PageView,
        canvas: Canvas,
        scene: OrionDrawScene,
        isFirst: Boolean
    ) {
        it.draw(canvas, scene)
        if (isFirst) {
            val visibleRect = it.visibleRect()
            val numbering = controller.pageNumbering
            scene.statusBar.onPageUpdate(
                numbering.sheetLabel(it.pageNum),
                numbering.label(numbering.lastOn(controller.pageCount - 1)),
                visibleRect,
                it.width,
                it.height
            )
        }
    }

    fun renderNextOrPrev(next: Boolean, isTapNavigation: Boolean = false): PageView? {
        currentPageLayout()?.let {
            val copy = it.copy()
            val layoutStrategy = controller.layoutStrategy
            val currentPageNum = copy.pageNumber
            log("renderNextOrPrev $copy")
            when (val res = layoutStrategy.calcPageLayout(copy, next)) {
                0 -> {
                    log("renderNextOrPrev new params: $copy")
                    if (isTapNavigation && !next && copy.y.offset < 0) { copy.y.offset = 0 }
                    return renderPageAt(copy.pageNumber, -copy.x.offset, -copy.y.offset, isTapNavigation)
                }

                1 ->
                    if (currentPageNum + 1 < controller.document.pageCount) {
                        renderPageAt(currentPageNum + 1, 0, 0, isTapNavigation) { page, info ->
                            val pos = page.layoutInfo.copy()
                            layoutStrategy.reset(pos, info, next)
                            val oldPosition = page.layoutData.position
                            val x = -pos.x.offset
                            val y = getCenteredYInSinglePageMode(-pos.y.offset.toFloat(), page.height)
                            //val y = -pos.y.offset

                            doScrollAndDoRendering(
                                oldPosition.x,
                                oldPosition.y,
                                x - oldPosition.x,
                                y - oldPosition.y,
                                isTapNavigation
                            )
                        }
                    }

                -1 ->
                    if (currentPageNum > 0) {
                        return renderPageAt(currentPageNum - 1, 0, 0, isTapNavigation) { page, info ->
                            val pos = page.layoutInfo.copy()
                            layoutStrategy.reset(pos, info, next)
                            val oldPosition = page.layoutData.position
                            val x = -pos.x.offset
                            val y = getCenteredYInSinglePageMode(-pos.y.offset.toFloat(), page.height)
                            //val y = -pos.y.offset
                            doScrollAndDoRendering(
                                oldPosition.x,
                                oldPosition.y,
                                x - oldPosition.x,
                                y - oldPosition.y,
                                isTapNavigation
                            )
                        }
                    }

                else -> throw RuntimeException("Unknown result $res")
            }
        }
        return null
    }

    fun getCenteredYInSinglePageMode(y: Float, pageHeight: Int): Float {
        if (isSinglePageMode) {
            if (pageHeight <= sceneHeight) {
                return ((sceneHeight - pageHeight) / 2).toFloat()
            }
        }
        return y
    }

    /**
     * Shows the page with the viewport at the given fractions of it. The pixel offsets are
     * derived once the page is laid out, so they match the zoom and crop in effect right then.
     */
    fun renderPageAtFraction(pageNum: Int, xFraction: Float, yFraction: Float, isTapNavigation: Boolean): PageView? {
        return renderPageAt(pageNum, 0, 0, isTapNavigation) { page, _ ->
            val layout = page.layoutInfo
            scrollLaidOutPageTo(
                page,
                -layout.x.offsetAtFraction(xFraction),
                -layout.y.offsetAtFraction(yFraction),
                isTapNavigation
            )
        }
    }

    /**
     * Moves an already laid out page so that its viewport lands at (x, y). Valid only once the
     * page size is known, i.e. from the [renderPageAt] doScroll callback: the move is a delta
     * from the page's current position, and [getCenteredYInSinglePageMode] needs the real height.
     */
    private fun scrollLaidOutPageTo(page: PageView, x: Int, y: Int, isTapNavigation: Boolean) {
        val oldPosition = page.layoutData.position
        val newY = getCenteredYInSinglePageMode(y.toFloat(), page.height)
        doScrollAndDoRendering(
            oldPosition.x,
            oldPosition.y,
            x - oldPosition.x,
            newY - oldPosition.y,
            isTapNavigation
        )
    }

    fun renderPageAt(
        pageNum: Int,
        x: Int,
        y: Int,
        isTapNavigation: Boolean = false,
        doScroll: (PageView, PageInfo) -> Unit = { page, _ -> scrollLaidOutPageTo(page, x, y, isTapNavigation) }
    ): PageView? {
        logTrace { "RenderPageAt page=$pageNum x=$x y=$y isTapNavigation=$isTapNavigation" }
        scene.unfreeze()
        setSinglePageMode(isTapNavigation, pageNum)

        val index = activePages.binarySearch { it.pageNum.compareTo(pageNum) }

        val page = if (index >= 0) {
            activePages[index]
        } else {
            val insertIndex = -(index + 1)

            val destroy = when (insertIndex) {
                0 -> (activePages.firstOrNull()?.pageNum ?: -1) != pageNum + 1
                activePages.size -> (activePages.lastOrNull()?.pageNum ?: -1) != pageNum - 1
                else -> false
            }
            logTrace { "Page $ rendering pageNum: insertIndex=$insertIndex activePages=${activePages.size} destroyThem=$destroy" }
            if (destroy) {
                destroyPages()
            }
            val newPage = if (activePages.isEmpty()) {
                val newPage = controller.createPageView(pageNum)
                addPageInPosition(newPage, -x.toFloat(), -y.toFloat(), if (destroy) 0 else insertIndex)
                newPage
            } else {
                val page = if (insertIndex == 0) {
                    uploadPrevPage(activePages.first(), addIfAbsent = true)
                } else {
                    uploadNextPage(activePages.last(), addIfAbsent = true)
                }
                val toMove = 0 - page!!.layoutData.position.y
                activePages.forEach {
                    doYScrollAndUpdateState(toMove, it)
                }
                page
            }
            newPage
        }

        onPageSizeCalculatedCallback?.job?.cancel()
        if (page.state == PageState.SIZE_AND_BITMAP_CREATED) {
            logTrace { "onPageSizeCalculatedCallback: inplace" }
            onPageSizeCalculatedCallback = null
            val completed = page.pageInfo!!
            doScroll(page, completed) //TODO process errors
        } else {
            if (page.state == PageState.SIZE_AND_BITMAP_CREATED) {
                dump()
                errorInDebug("Unexpected state ${page.pageNum} + ${page.pageInfoJob.isCompleted}")
            }
            onPageSizeCalculatedCallback = Callback(pageNum, Job(controller.rootJob)) {
                logTrace { "onPageSizeCalculatedCallback: call" }
                doScroll(page, it)
            }
        }
        return page
    }

    private fun destroyPages() {
        log("Destroying all pages in layout manager")
        val iterator = activePages.iterator()
        for (page in iterator) {
            //TODO optimize
            page.destroy()
            iterator.remove()
        }
    }

    private fun dump() {
        activePages.forEach{
            logTrace { "Dump ${it.pageNum} ${it.state}: ${it.layoutData.globalRect(tmpRectF)}" }
        }

        if (!BuildConfig.DEBUG) return

        activePages.zipWithNext().forEach {
            val rect1 = it.first.layoutData.globalRect(tmpRectF)
            val rect2 = it.second.layoutData.globalRect(tmpRectF2)
            if (RectF.intersects(rect1, rect2)) {
                val intersection = RectF(rect1)
                intersection.intersect(rect2)
                val message =
                    "intersected pages ${it.first.pageNum} and ${it.second.pageNum} rects: $rect1 $rect2, intersection $intersection"
                errorInDebug(message)
            }
        }
    }

    fun isVisible(view: PageView): Boolean {
        return view.layoutData.pagePartOnScreen(sceneRect, tmpRect) != null
    }

    fun onPageSizeCalculated(
        updatedView: PageView,
        oldArea: Rect,
        info: PageInfo,
        operation: Operation
    ) {
        logTrace { "onSizeCalculated ${updatedView.pageNum}: ${updatedView.layoutData} old=$oldArea" }
        val delta = updatedView.wholePageRect.height() - oldArea.height()

        var found = false
        val position = updatedView.layoutData.position
        if (position.y < 0) {
            for (page in activePages) {
                page.layoutData.position.y -= delta
                page.updateState()
                if (updatedView === page) break
            }
        } else {
            for (page in activePages) {
                if (found) {
                    page.layoutData.position.y += delta
                    page.updateState()
                } else if (page === updatedView) {
                    found = true
                }
            }
        }

        val callback = onPageSizeCalculatedCallback
        val job = if (callback?.page == updatedView.pageNum) {
            onPageSizeCalculatedCallback = null
            callback.body(info)
            callback.job
        } else {
            null
        }

        updatedView.updateState()
        updateCacheAndRender()

        if (operation != Operation.PINCH_ZOOM && updatedView.isActivePage) {
            logTrace { "Invalidate ${updatedView.pageNum} scene in onPageSizeCalculated: $operation" }
            scene.invalidate()
        }
        dump()
    }

    fun onViewSizeChanged() {
        //TODO find old anchor and use it for relayouting
    }

    fun defaultSize(): Rect {
        val rect = Rect(0, 0, scene.width, scene.height)
        if (rect.width() == 0) {
            rect.right = 400
        }

        if (rect.height() == 0) {
            rect.bottom = 400
        }
        return rect
    }

    fun serialize(info: LastPageInfo) {
        info.isSinglePageMode = isSinglePageMode
    }
}

/** How far [y] is from the page vertically, 0 inside it. */
private fun PageView.distanceY(y: Float): Float = when {
    y < layoutData.position.y -> layoutData.position.y - y
    y > pageEndY -> y - pageEndY
    else -> 0f
}

/**
 * Splits scroll distances into whole pixels: the part short of a pixel is kept and added to the
 * next distance, so a page lags the finger by less than a pixel and catches up on the next move.
 */
private class WholePixels {
    private var remainder = 0f

    /** The whole pixels of [distance] plus what was left from before; the rest is kept. */
    fun take(distance: Float): Float {
        val total = distance + remainder
        val whole = truncate(total)
        remainder = total - whole
        return whole
    }

    fun reset() {
        remainder = 0f
    }
}

fun Rect.offset(p: PointF) {
    this.offset(p.x.toInt(), p.y.toInt())
}

fun Rect.minusOffset(p: PointF) {
    this.offset(-p.x.toInt(), -p.y.toInt())
}

fun RectF.minusOffset(p: PointF) {
    this.offset(-p.x, -p.y)
}

fun RectF.offset(p: PointF) {
    this.offset(p.x, p.y)
}

fun PointF.offset(p: PointF) {
    this.offset(p.x, p.y)
}

fun PointF.zoom(zoom: Float) {
    this.set(x * zoom, y * zoom)
}

fun RectF.zoom(zoom: Float) {
    this.set(left * zoom, top * zoom, right * zoom, bottom * zoom)
}

fun Rect.zoom(zoom: Float) {
    this.set((left * zoom).toInt(), (top * zoom).toInt(), (right * zoom).toInt(), (bottom * zoom).toInt())
}

fun PointF.minusOffset(p: PointF) {
    this.offset(-p.x, -p.y)
}