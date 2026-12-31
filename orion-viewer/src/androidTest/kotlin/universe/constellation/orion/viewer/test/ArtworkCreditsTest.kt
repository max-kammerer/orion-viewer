package universe.constellation.orion.viewer.test

import android.content.Intent
import android.content.IntentFilter
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import universe.constellation.orion.viewer.OrionHelpActivity
import universe.constellation.orion.viewer.R

class ArtworkCreditsTest {
    @Test
    fun artworkLinksAndTogglesAreIndependent() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(instrumentation.targetContext, OrionHelpActivity::class.java)
            .putExtra(OrionHelpActivity.OPEN_ABOUT_TAB, true)
        val links = IntentFilter(Intent.ACTION_VIEW).apply {
            addDataScheme("https")
            addDataScheme("http")
        }
        val monitor = instrumentation.addMonitor(links, null, true)
        try {
            ActivityScenario.launch<OrionHelpActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    val rows = activity.findViewById<ViewGroup>(R.id.artwork_credits)
                    val first = rows.getChildAt(0)
                    assertEquals(View.VISIBLE, first.findViewById<View>(R.id.artwork_preview).visibility)
                    first.findViewById<View>(R.id.artwork_toggle).performClick()
                    assertEquals(0, monitor.hits)
                    first.findViewById<View>(R.id.artwork_source).performClick()
                    assertEquals(1, monitor.hits)
                    assertEquals(View.GONE, first.findViewById<View>(R.id.artwork_preview).visibility)
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val rows = activity.findViewById<ViewGroup>(R.id.artwork_credits)
                    val first = rows.getChildAt(0)
                    val second = rows.getChildAt(1)
                    assertEquals(View.GONE, first.findViewById<View>(R.id.artwork_preview).visibility)
                    assertEquals(View.VISIBLE, second.findViewById<View>(R.id.artwork_preview).visibility)
                    first.findViewById<View>(R.id.artwork_toggle).performClick()
                    assertEquals(View.VISIBLE, first.findViewById<View>(R.id.artwork_preview).visibility)
                    assertEquals(1, monitor.hits)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }
}
