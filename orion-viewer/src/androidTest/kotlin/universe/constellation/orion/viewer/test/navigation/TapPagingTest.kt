package universe.constellation.orion.viewer.test.navigation

import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Test
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.layout.calcPageLayout
import universe.constellation.orion.viewer.test.framework.BaseTest
import universe.constellation.orion.viewer.test.framework.BookFile

/**
 * A tap turn lands exactly where the page walker says (issue #250). Finger scrolls keep the part
 * of a pixel they haven't moved yet; added to the exact move of a tap, it made the page stop a
 * pixel short of its edge, and the next tap was spent on that pixel instead of turning the page.
 */
class TapPagingTest {

    @Test
    fun tapLandsWhereTheWalkerSaysAfterAFingerScroll() {
        ActivityScenario.launch<OrionViewerActivity>(BookFile(BaseTest.SICP).toOpenIntent()).use { scenario ->
            Thread.sleep(3000)
            scenario.onActivity { it.controller!!.changeZoom(13000) }
            Thread.sleep(1500)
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
                Thread.sleep(500)
                scenario.onActivity {
                    if (expected != "next page") {
                        val layout = it.controller!!.pageLayoutManager.currentPageLayout()!!
                        assertEquals("step $step", expected, "p=${layout.pageNumber} x=${layout.x.offset} y=${layout.y.offset}")
                    }
                }
            }
        }
    }
}
