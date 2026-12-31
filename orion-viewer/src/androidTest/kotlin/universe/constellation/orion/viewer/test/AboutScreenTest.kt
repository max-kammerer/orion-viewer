package universe.constellation.orion.viewer.test

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager.widget.ViewPager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import universe.constellation.orion.viewer.OrionHelpActivity
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.GlobalOptions

class AboutScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val intent = Intent(instrumentation.targetContext, OrionHelpActivity::class.java)
        .putExtra(OrionHelpActivity.OPEN_ABOUT_TAB, true)

    @Test
    fun chartLabelsOpenLocalCardsAndSurviveRecreation() {
        val cards = mapOf(
            R.string.orion_betelgeuse to R.array.orion_betelgeuse_card,
            R.string.orion_bellatrix to R.array.orion_bellatrix_card,
            R.string.orion_belt to R.array.orion_belt_card,
            R.string.orion_saiph to R.array.orion_saiph_card,
            R.string.orion_rigel to R.array.orion_rigel_card
        )
        val settings = PreferenceManager.getDefaultSharedPreferences(instrumentation.targetContext)
        val theme = settings.getString(GlobalOptions.APPLICATION_THEME, null)
        settings.edit().putString(GlobalOptions.APPLICATION_THEME, "GRAPHITE").commit()
        try {
            ActivityScenario.launch<OrionHelpActivity>(intent).use { scenario ->
                for ((name, card) in cards) {
                    scenario.onActivity { activity ->
                        val chart = activity.findViewById<ViewGroup>(R.id.about_header).getChildAt(0) as ViewGroup
                        val target = chart.children.single { it.contentDescription == activity.getString(name) }
                        assertTrue(target.performClick())
                    }
                    instrumentation.waitForIdleSync()
                    if (name == R.string.orion_betelgeuse) scenario.recreate()
                    scenario.onActivity { activity ->
                        val about = activity.supportFragmentManager.fragments.filterIsInstance<OrionHelpActivity.AboutFragment>().single()
                        val star = about.childFragmentManager.fragments.filterIsInstance<OrionHelpActivity.StarDialog>().single()
                        val dialog = star.requireDialog()
                        assertTrue(dialog.isShowing)
                        val message = dialog.findViewById<TextView>(android.R.id.message)
                        assertEquals(activity.resources.getStringArray(card)[1], message.text.toString())
                        star.dismissNow()
                    }
                }
            }
        } finally {
            settings.edit().putString(GlobalOptions.APPLICATION_THEME, theme).commit()
        }
    }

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
