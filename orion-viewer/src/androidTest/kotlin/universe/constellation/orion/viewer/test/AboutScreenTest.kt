package universe.constellation.orion.viewer.test

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.RequiresApi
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
        settings.edit().putString(GlobalOptions.APPLICATION_THEME, "LIGHT").commit()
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
    fun firstStepsShowDefaultTapZonesInScreenOrder() {
        val help = Intent(instrumentation.targetContext, OrionHelpActivity::class.java)
        ActivityScenario.launch<OrionHelpActivity>(help).use { scenario ->
            scenario.onActivity { activity ->
                val map = activity.findViewById<ViewGroup>(R.id.help_tap_map)
                val back = activity.getString(R.string.action_prev_page)
                val next = activity.getString(R.string.action_next_page)
                val menu = activity.getString(R.string.action_menu)
                val rows = map.children.map { row ->
                    (row as ViewGroup).children.sortedBy { it.left }.map { it.contentDescription }.toList()
                }.toList()
                assertEquals(listOf(
                    listOf(back, back, back),
                    listOf(back, menu, next),
                    listOf(back, next, next)
                ), rows)
                assertTrue(map.isShown)
                activity.findViewById<View>(R.id.help_start_heading).performClick()
                assertFalse(map.isShown)
            }
        }
    }

    @Test
    fun helpRestoresExpandedTopicsWhenSwitchingTabsAndRecreating() {
        val help = Intent(instrumentation.targetContext, OrionHelpActivity::class.java)
        ActivityScenario.launch<OrionHelpActivity>(help).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(activity.findViewById<View>(R.id.help_start).isShown)
                assertTrue(activity.findViewById<View>(R.id.help_menu).isShown)
                assertFalse(activity.findViewById<View>(R.id.help_zoom).isShown)
                activity.findViewById<View>(R.id.help_start_heading).performClick()
                activity.findViewById<View>(R.id.help_zoom_heading).performClick()
                activity.findViewById<ViewPager>(R.id.viewpager).setCurrentItem(2, false)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { it.findViewById<ViewPager>(R.id.viewpager).setCurrentItem(0, false) }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse(activity.findViewById<View>(R.id.help_start).isShown)
                assertTrue(activity.findViewById<View>(R.id.help_zoom).isShown)
                assertTrue(activity.findViewById<View>(R.id.help_menu).isShown)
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
            R.id.missing_credit to email
        )
        checkLinks(intent, destinations)
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun contributionRowsOpenTheirDestinations() {
        val project = "https://github.com/max-kammerer/orion-viewer"
        val contribute = Intent(instrumentation.targetContext, OrionHelpActivity::class.java)
            .putExtra(OrionHelpActivity.OPEN_CONTRIBUTION_TAB, true)
        checkLinks(contribute, mapOf(
            R.id.contribution_vote to "$project/issues?q=is%3Aissue%20is%3Aopen%20sort%3Areactions-%2B1-desc",
            R.id.contribution_feature to "$project/issues/new?template=feature_request.md",
            R.id.contribution_report_bug to "$project/issues",
            R.id.contribution_discuss to "$project/discussions",
            R.id.contribution_do_translation to "$project/wiki/Translations",
            R.id.contribution_design to "$project/discussions/categories/ideas",
            R.id.contribution_code to "$project#setting-up-build-and-working-environment",
            R.id.contribution_star to project,
            R.id.contribution_review to "https://play.google.com/store/apps/details?id=universe.constellation.orion.viewer"
        ))
    }

    @RequiresApi(26)
    private fun checkLinks(launchIntent: Intent, destinations: Map<Int, String>) {
        ActivityScenario.launch<OrionHelpActivity>(launchIntent).use { scenario ->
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
            R.id.libraries_heading to R.id.about_libraries,
            R.id.artwork_heading to R.id.artwork_section
        )
        ActivityScenario.launch<OrionHelpActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse(activity.findViewById<View>(R.id.license_heading).isClickable)
                for (id in sections.values) {
                    assertEquals(View.VISIBLE, activity.findViewById<View>(id).visibility)
                }
                assertTrue(activity.findViewById<View>(R.id.project_credits).isShown)
                assertTrue(activity.findViewById<View>(R.id.translator_credits).isShown)
                assertTrue(activity.findViewById<View>(R.id.missing_credit).isShown)
                activity.findViewById<View>(R.id.project_heading).performClick()
                activity.findViewById<View>(R.id.libraries_heading).performClick()
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse(activity.findViewById<View>(R.id.project_credits).isShown)
                assertFalse(activity.findViewById<View>(R.id.translator_credits).isShown)
                assertFalse(activity.findViewById<View>(R.id.missing_credit).isShown)
                for ((header, id) in sections) {
                    val collapsed = header == R.id.project_heading || header == R.id.libraries_heading
                    val expected = if (collapsed) View.GONE else View.VISIBLE
                    assertEquals(expected, activity.findViewById<View>(id).visibility)
                }
            }
        }
    }
}
