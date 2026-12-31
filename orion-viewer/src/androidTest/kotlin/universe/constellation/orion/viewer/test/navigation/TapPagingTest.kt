package universe.constellation.orion.viewer.test.navigation

import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Test
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.layout.calcPageLayout
import universe.constellation.orion.viewer.test.framework.BaseTest
import universe.constellation.orion.viewer.test.framework.BookFile
import universe.constellation.orion.viewer.test.framework.awaitPage

/**
 * A tap turn lands exactly where the page walker says (issue #250). Finger scrolls keep the part
 * of a pixel they haven't moved yet; added to the exact move of a tap, it made the page stop a
 * pixel short of its edge, and the next tap was spent on that pixel instead of turning the page.
 */
class TapPagingTest {

    @Test
    fun tapLandsWhereTheWalkerSaysAfterAFingerScroll() {
        ActivityScenario.launch<OrionViewerActivity>(BookFile(BaseTest.SICP).toOpenIntent()).use { scenario ->
            scenario.awaitPage()
            scenario.onActivity { it.controller!!.changeZoom(13000) }
            scenario.awaitPage()
            repeat(12) { step ->
                var expected = ""
                scenario.onActivity {
                    val controller = it.controller!!
                    //less than a pixel: the page doesn't move, the remainder stays for the next move
                    controller.pageLayoutManager.doScroll(0f, 0f, 0.6f, -0.6f)
                    val layout = controller.pageLayoutManager.currentPageLayout()!!.copy()
                    val nextPage = controller.layoutStrategy.calcPageLayout(layout, true) != 0
                    expected = if (nextPage) "next page" else "p=${layout.pageNumber} x=${layout.x.offset} y=${layout.y.offset}"
                    controller.drawNext()
                }
                scenario.awaitPage()
                scenario.onActivity {
                    if (expected != "next page") {
                        val layout = it.controller!!.pageLayoutManager.currentPageLayout()!!
                        assertEquals("step $step", expected, "p=${layout.pageNumber} x=${layout.x.offset} y=${layout.y.offset}")
                    }
                }
            }
        }
    }

    /**
     * A tap turn to the previous page lands where it lands without a finger scroll before it: a
     * remainder of the other sign than the move of the turn took a pixel off.
     */
    @Test
    fun tapTurnBackIsExactAfterAFingerScroll() {
        ActivityScenario.launch<OrionViewerActivity>(BookFile(BaseTest.SICP).toOpenIntent()).use { scenario ->
            scenario.awaitPage()
            scenario.onActivity { it.controller!!.changeZoom(13000) }
            scenario.awaitPage()
            fun turnBack(page: Int, remainder: Float): String {
                scenario.onActivity { it.controller!!.goToPage(page) }
                scenario.awaitPage()
                scenario.onActivity {
                    val controller = it.controller!!
                    //less than a pixel: the page doesn't move, the remainder stays for the next move
                    controller.pageLayoutManager.doScroll(0f, 0f, remainder, remainder)
                    controller.drawPrev()
                }
                scenario.awaitPage()
                var position = ""
                scenario.onActivity {
                    val layout = it.controller!!.pageLayoutManager.currentPageLayout()!!
                    position = "p=${layout.pageNumber} x=${layout.x.offset} y=${layout.y.offset}"
                }
                return position
            }
            for (page in 6 downTo 3) {
                val expected = turnBack(page, 0f)
                for (remainder in listOf(0.6f, -0.6f)) {
                    assertEquals("from page $page, remainder $remainder", expected, turnBack(page, remainder))
                }
            }
        }
    }
}
