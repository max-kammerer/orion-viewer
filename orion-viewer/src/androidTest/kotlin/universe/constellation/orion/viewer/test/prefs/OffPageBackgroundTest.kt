package universe.constellation.orion.viewer.test.prefs

import android.content.DialogInterface
import android.graphics.Color
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.SeekBar
import androidx.appcompat.app.AlertDialog
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.GlobalOptions
import universe.constellation.orion.viewer.prefs.OffPageBackground
import universe.constellation.orion.viewer.prefs.OffPageBackgroundDialog
import universe.constellation.orion.viewer.prefs.OrionApplication
import universe.constellation.orion.viewer.prefs.OrionPreferenceActivityX
import universe.constellation.orion.viewer.util.ColorUtil
import universe.constellation.orion.viewer.util.CustomColors

class OffPageBackgroundTest {
    @Test
    fun automaticUsesBookPaletteAndPreservesLegacyDefaults() {
        val night = ColorUtil.presetMatrix("CM_INVERTED")
        val old = OffPageBackground.parse("", true)
        assertEquals(0xFFE6E6E6.toInt(), old.color(null))
        assertEquals(0xFF191919.toInt(), old.color(night))
        val paper = OffPageBackground.parse("", false)
        assertEquals(Color.WHITE, paper.color(null))
        assertEquals(Color.BLACK, paper.color(night))
        val colors = CustomColors.DEFAULT
        assertEquals(colors.background, paper.color(colors.matrix()))
        assertEquals(colors.text, OffPageBackground(100).color(colors.matrix()))
        assertEquals(old, OffPageBackground.parse("150 invalid", true))
    }

    @Test
    fun fixedColorBypassesFiltersAndStatusBarKeepsContrast() {
        val fixed = OffPageBackground(30, Color.RED)
        assertEquals(fixed, OffPageBackground.parse(fixed.encode(), true))
        for (mode in listOf("CM_INVERTED", "CM_GRAYSCALE", "CM_NORMAL")) {
            assertEquals(Color.RED, fixed.color(ColorUtil.presetMatrix(mode)))
        }
        assertEquals(Color.WHITE, OffPageBackground.readableInk(Color.BLACK, Color.BLACK))
        assertEquals(Color.BLACK, OffPageBackground.readableInk(Color.WHITE, Color.WHITE))
        assertEquals(Color.BLUE, OffPageBackground.readableInk(Color.BLUE, Color.WHITE))
    }

    private val OrionPreferenceActivityX.settings get() =
        supportFragmentManager.findFragmentById(R.id.settings_container) as PreferenceFragmentCompat

    private fun ActivityScenario<OrionPreferenceActivityX>.editBackground(block: AlertDialog.() -> Unit) {
        val inst = InstrumentationRegistry.getInstrumentation()
        onActivity { it.settings.findPreference<Preference>("OFF_PAGE_BACKGROUND")!!.performClick() }
        inst.waitForIdleSync()
        onActivity {
            val fragment = it.settings.childFragmentManager.findFragmentByTag("OFF_PAGE_BACKGROUND")
            block((fragment as OffPageBackgroundDialog).requireDialog() as AlertDialog)
        }
        inst.waitForIdleSync()
    }

    @Test
    fun dayAndNightSaveTogetherAndCancelDiscardsBoth() {
        val options = ApplicationProvider.getApplicationContext<OrionApplication>().options
        val prefs = options.prefs
        val day = prefs.getString(GlobalOptions.DAY_BACKGROUND, null)
        val night = prefs.getString(GlobalOptions.NIGHT_BACKGROUND, null)
        val active = options.nightReading
        try {
            prefs.edit().remove(GlobalOptions.DAY_BACKGROUND).remove(GlobalOptions.NIGHT_BACKGROUND).commit()
            ActivityScenario.launch(OrionPreferenceActivityX::class.java).use { scenario ->
                scenario.onActivity { it.settings.findPreference<Preference>("APPEARANCE")!!.performClick() }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.editBackground {
                    val dayView = findViewById<View>(R.id.day_background)!!
                    val nightView = findViewById<View>(R.id.night_background)!!
                    dayView.findViewById<SeekBar>(R.id.background_amount).progress = 35
                    nightView.findViewById<View>(R.id.background_swatch).performClick()
                    assertFalse(nightView.findViewById<CheckBox>(R.id.background_auto).isChecked)
                    val input = nightView.findViewById<EditText>(R.id.background_color)
                    val ok = getButton(DialogInterface.BUTTON_POSITIVE)
                    input.setText("#ABC")
                    assertFalse(ok.isEnabled)
                    input.setText("#182538")
                    assertTrue(ok.isEnabled)
                    ok.performClick()
                }
                assertEquals(OffPageBackground(35), options.offPageBackground(false))
                assertEquals(0xFF182538.toInt(), options.offPageBackground(true).custom)
                scenario.editBackground {
                    val nightView = findViewById<View>(R.id.night_background)!!
                    assertEquals("#182538", nightView.findViewById<EditText>(R.id.background_color).text.toString())
                    nightView.findViewById<CheckBox>(R.id.background_auto).performClick()
                    findViewById<View>(R.id.day_background)!!.findViewById<SeekBar>(R.id.background_amount).progress = 0
                    getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
                }
                assertEquals(OffPageBackground(35), options.offPageBackground(false))
                assertEquals(0xFF182538.toInt(), options.offPageBackground(true).custom)
                assertEquals(active, options.nightReading)
            }
        } finally {
            prefs.edit().putString(GlobalOptions.DAY_BACKGROUND, day)
                .putString(GlobalOptions.NIGHT_BACKGROUND, night).commit()
        }
    }
}
