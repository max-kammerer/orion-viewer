package universe.constellation.orion.viewer.test.prefs

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.GlobalOptions
import universe.constellation.orion.viewer.prefs.ListPreferenceWithIconsLayoutDialog
import universe.constellation.orion.viewer.prefs.OrionApplication
import universe.constellation.orion.viewer.prefs.OrionBookPreferencesActivityX
import universe.constellation.orion.viewer.prefs.OrionPreferenceActivityX

class BookNavigationSettingsTest {
    private val app = ApplicationProvider.getApplicationContext<OrionApplication>()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val FragmentActivity.settings get() =
        supportFragmentManager.findFragmentById(R.id.settings_container) as PreferenceFragmentCompat

    private fun <T : FragmentActivity> ActivityScenario<T>.choose(key: String, option: Int, label: Int) {
        onActivity { it.settings.findPreference<ListPreference>(key)!!.performClick() }
        inst.waitForIdleSync()
        onActivity { activity ->
            val dialog = activity.supportFragmentManager.fragments.filterIsInstance<ListPreferenceWithIconsLayoutDialog>().single()
            val list = (dialog.requireDialog() as AlertDialog).listView
            val row = list.getChildAt(option - list.firstVisiblePosition)
                ?: list.adapter.getView(option, null, list)
            assertNotNull(row.findViewById<View>(R.id.navigation_preview))
            assertEquals(activity.getString(label), row.findViewById<TextView>(android.R.id.text1).text)
            list.performItemClick(row, option, list.getItemIdAtPosition(option))
        }
        inst.waitForIdleSync()
        onActivity {
            val preference = it.settings.findPreference<ListPreference>(key)!!
            assertEquals(it.getString(R.string.pref_category_tap_navigation), preference.parent?.title)
            assertEquals(it.getString(label), preference.summary)
            assertEquals(R.layout.navigation_preview, preference.widgetLayoutResource)
        }
    }

    @Test
    fun bookOptionsKeepTheOriginalLayoutAndOrderValues() {
        val previous = app.currentBookParameters
        val book = LastPageInfo()
        val defaults = app.options.pageLayout to app.options.walkOrder
        app.currentBookParameters = book
        try {
            ActivityScenario.launch(OrionBookPreferencesActivityX::class.java).use { scenario ->
                scenario.choose(GlobalOptions.PAGE_LAYOUT, 1, R.string.layout_inside_page)
                scenario.choose(GlobalOptions.WALK_ORDER, 3, R.string.walk_columns_rtl)
                assertEquals(1, book.pageLayout)
                assertEquals("BDAC", book.walkOrder)
                assertEquals(defaults, app.options.pageLayout to app.options.walkOrder)
            }
        } finally {
            app.currentBookParameters = previous
        }
    }

    @Test
    fun defaultsUseTheSameChoicesAndKeepTheirStorageTypes() {
        val previous = app.currentBookParameters
        val prefs = app.options.prefs
        val layout = prefs.all[GlobalOptions.PAGE_LAYOUT] as Int?
        val order = prefs.getString(GlobalOptions.WALK_ORDER, null)
        app.currentBookParameters = null
        try {
            prefs.edit().remove(GlobalOptions.WALK_ORDER).commit()
            ActivityScenario.launch(OrionPreferenceActivityX::class.java).use { scenario ->
                scenario.onActivity { it.settings.findPreference<Preference>("BOOK_DEFAULT")!!.performClick() }
                inst.waitForIdleSync()
                scenario.onActivity {
                    val preference = it.settings.findPreference<ListPreference>(GlobalOptions.WALK_ORDER)!!
                    assertEquals("ABCD", preference.value)
                    assertEquals(it.getString(R.string.walk_rows_ltr), preference.summary)
                }
                scenario.choose(GlobalOptions.PAGE_LAYOUT, 2, R.string.layout_past_bottom)
                scenario.choose(GlobalOptions.WALK_ORDER, 1, R.string.walk_columns_ltr)
                assertEquals(2, app.options.pageLayout)
                assertEquals("ACBD", app.options.walkOrder)
            }
        } finally {
            val edit = prefs.edit()
            if (order == null) edit.remove(GlobalOptions.WALK_ORDER)
            else edit.putString(GlobalOptions.WALK_ORDER, order)
            if (layout == null) edit.remove(GlobalOptions.PAGE_LAYOUT)
            else edit.putInt(GlobalOptions.PAGE_LAYOUT, layout)
            edit.commit()
            app.currentBookParameters = previous
        }
    }
}
