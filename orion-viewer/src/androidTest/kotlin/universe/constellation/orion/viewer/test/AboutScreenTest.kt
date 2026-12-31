package universe.constellation.orion.viewer.test

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager.widget.ViewPager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import universe.constellation.orion.viewer.OrionHelpActivity
import universe.constellation.orion.viewer.R

class AboutScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val intent = Intent(instrumentation.targetContext, OrionHelpActivity::class.java)
        .putExtra(OrionHelpActivity.OPEN_ABOUT_TAB, true)

    @Test
    fun contributeOpensTheAdjacentTab() {
        ActivityScenario.launch<OrionHelpActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val pager = activity.findViewById<ViewPager>(R.id.viewpager)
                assertEquals(1, pager.currentItem)
                activity.findViewById<View>(R.id.about_contribute).performClick()
                assertEquals(2, pager.currentItem)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun projectLinksOpenTheirDestinations() {
        val project = "https://github.com/max-kammerer/orion-viewer"
        val email = "mailto:mikhael.bogdanov+orion@gmail.com"
        val destinations = mapOf(
            R.id.project_ino_1 to project,
            R.id.project_ino_2 to "$project/issues",
            R.id.discussions to "$project/discussions",
            R.id.discussions_ru to "https://4pda.to/forum/index.php?showtopic=362925",
            R.id.about_email to email,
            R.id.missing_contributor to email,
            R.id.missing_translator to email
        )
        ActivityScenario.launch<OrionHelpActivity>(intent).use { scenario ->
            val opened = mutableListOf<String?>()
            val monitor = object : Instrumentation.ActivityMonitor() {
                override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult {
                    opened.add(intent.dataString)
                    return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
                }
            }
            instrumentation.addMonitor(monitor)
            try {
                scenario.onActivity { activity ->
                    destinations.keys.forEach { activity.findViewById<View>(it).performClick() }
                }
                assertEquals(destinations.values.toList(), opened)
            } finally {
                instrumentation.removeMonitor(monitor)
            }
        }
    }

    @Test
    fun sectionsStartExpandedAndRememberIndependentChanges() {
        val sections = mapOf(
            R.id.project_heading to R.id.project_section,
            R.id.translator_heading to R.id.translation_section,
            R.id.libraries_heading to R.id.about_libraries,
            R.id.artwork_heading to R.id.artwork_section
        )
        ActivityScenario.launch<OrionHelpActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse(activity.findViewById<View>(R.id.license_heading).isClickable)
                for (id in sections.values) {
                    assertEquals(View.VISIBLE, activity.findViewById<View>(id).visibility)
                }
                assertTrue(activity.findViewById<View>(R.id.missing_contributor).isShown)
                activity.findViewById<View>(R.id.project_heading).performClick()
                activity.findViewById<View>(R.id.libraries_heading).performClick()
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse(activity.findViewById<View>(R.id.missing_contributor).isShown)
                assertTrue(activity.findViewById<View>(R.id.missing_translator).isShown)
                for ((header, id) in sections) {
                    val collapsed = header == R.id.project_heading || header == R.id.libraries_heading
                    val expected = if (collapsed) View.GONE else View.VISIBLE
                    assertEquals(expected, activity.findViewById<View>(id).visibility)
                }
            }
        }
    }
}
