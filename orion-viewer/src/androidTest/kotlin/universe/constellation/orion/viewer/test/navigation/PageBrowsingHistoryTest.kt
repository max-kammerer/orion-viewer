package universe.constellation.orion.viewer.test.navigation

import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import universe.constellation.orion.viewer.Controller
import universe.constellation.orion.viewer.NavKind
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.test.framework.BaseTest
import universe.constellation.orion.viewer.test.framework.BookFile

/**
 * Browsing pages in the goto dialog (issue #249): the pages passed on the way leave no history,
 * applying records one jump from where browsing started, cancelling returns there.
 */
class PageBrowsingHistoryTest {

    private fun withController(body: (Controller) -> Unit) {
        ActivityScenario.launch<OrionViewerActivity>(BookFile(BaseTest.SICP).toOpenIntent()).use { scenario ->
            var controller: Controller? = null
            repeat(100) {
                if (controller == null) {
                    scenario.onActivity { controller = it.controller }
                    if (controller == null) Thread.sleep(100)
                }
            }
            scenario.onActivity { body(it.controller!!) }
        }
    }

    @Test
    fun browsingThenApplyingLeavesOneEntry() = withController { controller ->
        controller.history.clear()
        val origin = controller.currentPlace()!!
        listOf(3, 7, 12).forEach { controller.goToPage(it, NavKind.PAGING) }
        assertTrue("pages passed on the way", controller.history.backEntries().isEmpty())

        controller.commitBrowsingFrom(origin)
        assertEquals(listOf(origin.page), controller.history.backEntries().map { it.page })
    }

    @Test
    fun browsingBackToTheStartLeavesNothing() = withController { controller ->
        controller.history.clear()
        val origin = controller.currentPlace()!!
        controller.goToPage(5, NavKind.PAGING)
        controller.goTo(origin, NavKind.PAGING)
        controller.commitBrowsingFrom(origin)
        assertTrue(controller.history.backEntries().isEmpty())
    }

    @Test
    fun menuSliderStepsLeaveOnlyTheStart() = withController { controller ->
        controller.history.clear()
        val origin = controller.currentPlace()!!
        listOf(3, 4, 5, 6).forEach { controller.goToPage(it, NavKind.STEP) }
        assertEquals(listOf(origin.page), controller.history.backEntries().map { it.page })
    }
}
