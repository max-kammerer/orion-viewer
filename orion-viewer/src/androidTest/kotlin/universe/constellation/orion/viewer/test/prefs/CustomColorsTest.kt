package universe.constellation.orion.viewer.test.prefs

import android.content.DialogInterface
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.loadBookParameters
import universe.constellation.orion.viewer.prefs.CustomColorsDialog
import universe.constellation.orion.viewer.prefs.GlobalOptions
import universe.constellation.orion.viewer.prefs.OrionApplication
import universe.constellation.orion.viewer.prefs.OrionBookPreferencesActivityX
import universe.constellation.orion.viewer.prefs.OrionPreferenceActivityX
import universe.constellation.orion.viewer.prefs.initalizer
import universe.constellation.orion.viewer.prefs.readingMatrix
import universe.constellation.orion.viewer.save
import universe.constellation.orion.viewer.util.ColorUtil
import universe.constellation.orion.viewer.util.CustomColors

class CustomColorsTest {
    private val options = ApplicationProvider.getApplicationContext<OrionApplication>().options
    private val initialColors = listOf(
        GlobalOptions.DAY_NIGHT_MODE, GlobalOptions.COLOR_MODE, GlobalOptions.CUSTOM_COLORS,
        GlobalOptions.NIGHT_COLOR_MODE, GlobalOptions.NIGHT_CUSTOM_COLORS
    ).associateWith { options.prefs.getString(it, null) }

    @Before
    fun startWithDefaultColors() {
        options.prefs.edit().apply { initialColors.keys.forEach { remove(it) } }.commit()
    }

    @After
    fun restoreColors() {
        options.prefs.edit().apply {
            initialColors.forEach { (key, value) ->
                if (value == null) remove(key) else putString(key, value)
            }
        }.commit()
    }

    @Test
    fun presetsExposeTheirBlackAndWhiteEndpoints() {
        val app = ApplicationProvider.getApplicationContext<OrionApplication>()
        val modes = app.resources.getStringArray(R.array.color_mode)
        val pairs = mapOf(
            "CM_NORMAL" to "#000000 #FFFFFF",
            "CM_INVERTED" to "#FFFFFF #000000",
            "CM_BLACK_ON_YELLOWISH" to "#000000 #FAE6C7",
            "CM_GRAYSCALE_LIGHT" to "#000000 #E6E6E6",
            "CM_GRAYSCALE" to "#000000 #BEBEBE",
            "CM_GRAYSCALE_DARK" to "#000000 #808080",
            "CM_WHITE_ON_BLUE" to "#FFFFFF #051938"
        )
        assertEquals(pairs.keys.toList() + CustomColors.MODE, modes.toList())
        for ((key, pair) in pairs) {
            val colors = ColorUtil.presetColors(key)
            assertEquals(key, pair, colors.hexPair)
            assertEquals(key, key.startsWith("CM_GRAYSCALE"), colors.desaturate)
        }
    }

    @Test
    fun rgbByDefaultAndLuminanceOnRequest() {
        val info = LastPageInfo().apply { colorMode = CustomColors.MODE }
        fun transform(pair: String, pixel: Int): Int {
            info.customColors = pair
            return ColorUtil.transformColor(pixel, options.readingMatrix(info))
        }
        val sample = 0x7F1278BC
        assertEquals(sample, transform("#000000 #FFFFFF", sample))
        assertEquals(0x7FED8743, transform("#FFFFFF #000000", sample))
        assertEquals(0xFFAB3456.toInt(), transform("#123456 #ABCDEF", Color.RED))
        assertEquals(0xFF4C4C4C.toInt(), transform("#000000 #FFFFFF gray", Color.RED))
        assertEquals(0xFFB3B3B3.toInt(), transform("#FFFFFF #000000 gray", Color.RED))
        assertNull(CustomColors.parse("#000000 #FFFFFF invalid"))
    }

    @Test
    fun mapBlackToTextAndWhiteToPaper() {
        val info = LastPageInfo().apply {
            colorMode = CustomColors.MODE
            customColors = "#FEDCBA #123456"
        }
        val matrix = options.readingMatrix(info)
        assertEquals(0xFFFEDCBA.toInt(), ColorUtil.transformColor(Color.BLACK, matrix))
        assertEquals(0xFF123456.toInt(), ColorUtil.transformColor(Color.WHITE, matrix))
        assertEquals(0x80123456.toInt(), ColorUtil.transformColor(0x80FFFFFF.toInt(), matrix))
        info.customColors = "broken"
        assertNull(options.readingMatrix(info))
        info.colorMode = "CM_INVERTED"
        assertEquals(Color.WHITE, ColorUtil.transformColor(Color.BLACK, options.readingMatrix(info)))
    }

    private val FragmentActivity.settings
        get() = supportFragmentManager.findFragmentById(R.id.settings_container) as PreferenceFragmentCompat

    private fun <T : FragmentActivity> ActivityScenario<T>.editColors(
        key: String = GlobalOptions.COLOR_MODE,
        edit: AlertDialog.() -> Unit
    ) {
        onActivity { it.settings.findPreference<Preference>(key)!!.performClick() }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        onActivity {
            edit(it.colorsDialog(key))
        }
        // AlertDialog dispatches the button callback through the main looper.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun FragmentActivity.colorsDialog(key: String = GlobalOptions.COLOR_MODE) =
        (settings.childFragmentManager.findFragmentByTag(key) as CustomColorsDialog)
            .requireDialog() as AlertDialog

    private val AlertDialog.modes get() = findViewById<Spinner>(R.id.color_mode_picker)!!
    private val AlertDialog.ink get() = findViewById<EditText>(R.id.text_color)!!
    private val AlertDialog.paper get() = findViewById<EditText>(R.id.background_color)!!
    private val AlertDialog.desaturate get() = findViewById<CheckBox>(R.id.desaturate)!!
    private val AlertDialog.ok get() = getButton(DialogInterface.BUTTON_POSITIVE)

    @Test
    fun editingOnePalettePreservesTheOtherAndTheActiveMode() {
        val app = ApplicationProvider.getApplicationContext<OrionApplication>()
        val previous = app.currentBookParameters
        val book = LastPageInfo()
        app.currentBookParameters = book
        try {
            ActivityScenario.launch(OrionBookPreferencesActivityX::class.java).use { scenario ->
                scenario.editColors(GlobalOptions.NIGHT_COLOR_MODE) {
                    assertEquals("#FFFFFF", ink.text.toString())
                    assertEquals("#000000", paper.text.toString())
                    ink.setText("#F8DFB7")
                    paper.setText("#182538")
                    desaturate.isChecked = true
                    ok.performClick()
                }
                assertFalse(options.nightReading)
                assertEquals("", book.colorMode)
                assertEquals("#F8DFB7 #182538 gray", book.nightCustomColors)

                options.nightReading = true
                scenario.editColors {
                    assertEquals("#FFFFFF", paper.text.toString())
                    assertFalse(desaturate.isChecked)
                    paper.setText("#FFF5DA")
                    ok.performClick()
                }
                assertTrue(options.nightReading)
                assertEquals("#000000 #FFF5DA", book.customColors)
                assertEquals(0xFF182538.toInt(), ColorUtil.transformColor(Color.WHITE, options.readingMatrix(book, true)))
                assertEquals(0xFFFFF5DA.toInt(), ColorUtil.transformColor(Color.WHITE, options.readingMatrix(book, false)))
                scenario.editColors(GlobalOptions.NIGHT_COLOR_MODE) {
                    assertEquals("#182538", paper.text.toString())
                    assertTrue(desaturate.isChecked)
                    paper.setText("#000000")
                    getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
                }
                assertTrue(options.nightReading)
                assertEquals("#000000 #FFF5DA", book.customColors)
                assertEquals("#F8DFB7 #182538 gray", book.nightCustomColors)
            }
        } finally {
            app.currentBookParameters = previous
        }
    }

    @Test
    fun bookColorsSurviveSwitchingModesAndReopening() {
        val app = ApplicationProvider.getApplicationContext<OrionApplication>()
        val previous = app.currentBookParameters
        val defaults = app.options.customColors
        val book = LastPageInfo()
        app.currentBookParameters = book
        try {
            ActivityScenario.launch(OrionBookPreferencesActivityX::class.java).use { scenario ->
                scenario.editColors {
                    assertFalse(desaturate.isChecked)
                    desaturate.performClick()
                    assertEquals(modes.count - 1, modes.selectedItemPosition)
                    ink.setText("nope")
                    assertFalse(ok.isEnabled)
                    ink.setText("abcdef")
                    paper.setText("#ABCDEF")
                    assertFalse(ok.isEnabled)
                    paper.setText("#123456")
                    assertTrue(ok.isEnabled)
                    getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
                    assertEquals(0xFF123456.toInt(), findViewById<TextView>(R.id.color_preview)!!.currentTextColor)
                    ok.performClick()
                }
                assertEquals(CustomColors.MODE, book.colorMode)
                assertEquals("#123456 #ABCDEF gray", book.customColors)

                scenario.editColors {
                    modes.setSelection(1) // Explicit normal colors, after the inheritance option.
                }
                scenario.onActivity { it.colorsDialog().ok.performClick() }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.editColors {
                    assertEquals("#000000", ink.text.toString())
                    assertFalse(desaturate.isChecked)
                    modes.setSelection(modes.count - 1)
                }
                scenario.onActivity {
                    with(it.colorsDialog()) {
                        assertEquals("#123456", ink.text.toString())
                        assertTrue(desaturate.isChecked)
                        desaturate.performClick()
                        ink.setText("#000000")
                        getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
                    }
                }
                assertEquals("CM_NORMAL", book.colorMode)
                assertEquals("#123456 #ABCDEF gray", book.customColors)
                assertEquals(defaults, app.options.customColors)

                scenario.onActivity { activity ->
                    val path = "custom-colors-${System.nanoTime()}.pdf"
                    book.fileData = loadBookParameters(activity, path) {}.fileData
                    try {
                        book.save(activity)
                        assertEquals(book.customColors, loadBookParameters(activity, path) {}.customColors)
                    } finally {
                        activity.deleteFile(book.fileData)
                    }
                }
            }
        } finally {
            app.currentBookParameters = previous
        }
    }

    @Test
    fun pickerUpdatesOnlyTheChosenField() {
        val app = ApplicationProvider.getApplicationContext<OrionApplication>()
        val previous = app.currentBookParameters
        val book = LastPageInfo()
        app.currentBookParameters = book
        try {
            ActivityScenario.launch(OrionBookPreferencesActivityX::class.java).use { scenario ->
                scenario.editColors {
                    val picker = findViewById<View>(R.id.color_picker)!!
                    fun tap(x: Float, y: Float) {
                        val now = SystemClock.uptimeMillis()
                        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                            val event = MotionEvent.obtain(now, now, action, x, y, 0)
                            picker.dispatchTouchEvent(event)
                            event.recycle()
                        }
                    }
                    findViewById<View>(R.id.pick_background_color)!!.performClick()
                    // Pick cyan with the hue strip, then move from gray to full saturation.
                    tap(picker.width / 2f, picker.height - 1f)
                    tap(0f, picker.height / 3f)
                    tap(picker.width - 1f, 0f)
                    assertEquals("#00FFFF", paper.text.toString())
                    assertEquals("#000000", ink.text.toString())
                    assertEquals(modes.count - 1, modes.selectedItemPosition)
                    ok.performClick()
                }
                assertEquals(CustomColors.MODE, book.colorMode)
                assertEquals("#000000 #00FFFF", book.customColors)
            }
        } finally {
            app.currentBookParameters = previous
        }
    }

    @Test
    fun defaultsApplyToNewBooksWithoutOverwritingAnOpenBooksOwnColors() {
        val app = ApplicationProvider.getApplicationContext<OrionApplication>()
        val previous = app.currentBookParameters
        val open = LastPageInfo().apply {
            colorMode = CustomColors.MODE
            customColors = "#112233 #DDCCBB"
        }
        app.currentBookParameters = open
        val book = LastPageInfo().apply(initalizer(options))
        try {
            ActivityScenario.launch(OrionPreferenceActivityX::class.java).use { scenario ->
                scenario.onActivity { it.settings.findPreference<Preference>("BOOK_DEFAULT")!!.performClick() }
                scenario.editColors {
                    assertEquals(app.resources.getStringArray(R.array.color_mode).size, modes.count)
                    ink.setText("00aa11")
                    paper.setText("#FFEEDD")
                    desaturate.isChecked = true
                    ok.performClick()
                }
                scenario.editColors(GlobalOptions.NIGHT_COLOR_MODE) {
                    ink.setText("#FFCC99")
                    paper.setText("#100800")
                    desaturate.isChecked = false
                    ok.performClick()
                }
                assertFalse(options.nightReading)
                assertEquals("", book.colorMode)
                assertEquals("", book.nightColorMode)
                assertEquals("#112233 #DDCCBB", open.customColors)
                assertEquals("", open.nightColorMode)
                assertEquals("", open.nightCustomColors)
                assertEquals(0xFFDDCCBB.toInt(), ColorUtil.transformColor(Color.WHITE, options.readingMatrix(open)))
                assertEquals(0xFFFFEEDD.toInt(), ColorUtil.transformColor(Color.WHITE, options.readingMatrix(book)))
                assertEquals(0xFF100800.toInt(), ColorUtil.transformColor(Color.WHITE, options.readingMatrix(open, true)))
                assertEquals("#00AA11 #FFEEDD gray", options.customColors)
                assertEquals("#FFCC99 #100800", options.nightCustomColors)
            }
        } finally {
            app.currentBookParameters = previous
        }
    }

    @Test
    fun inheritEditAndRevertPreservesLocalColorsAcrossReopening() {
        val app = ApplicationProvider.getApplicationContext<OrionApplication>()
        val previous = app.currentBookParameters
        val book = LastPageInfo().apply { nightColorMode = "CM_WHITE_ON_BLUE" }
        app.currentBookParameters = book
        try {
            options.prefs.edit().putString(GlobalOptions.COLOR_MODE, CustomColors.MODE)
                .putString(GlobalOptions.CUSTOM_COLORS, "#112233 #EEFFCC gray").commit()
            ActivityScenario.launch(OrionBookPreferencesActivityX::class.java).use { scenario ->
                scenario.editColors {
                    assertEquals(0, modes.selectedItemPosition)
                    assertEquals(context.getString(R.string.color_mode_inherit), modes.selectedItem)
                    assertEquals("#112233", ink.text.toString())
                    assertTrue(desaturate.isChecked)
                    paper.setText("#ABCDEF")
                    ok.performClick()
                }
                assertEquals(CustomColors.MODE, book.colorMode)
                assertEquals("#112233 #ABCDEF gray", book.customColors)
                assertEquals("#112233 #EEFFCC gray", options.customColors)
                scenario.editColors { modes.setSelection(0) }
                scenario.onActivity {
                    val dialog = it.colorsDialog()
                    assertEquals("#EEFFCC", dialog.paper.text.toString())
                    dialog.ok.performClick()
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertEquals("", book.colorMode)
                assertEquals("#112233 #ABCDEF gray", book.customColors)
                scenario.onActivity { activity ->
                    val path = "inherited-palette-${System.nanoTime()}.pdf"
                    book.fileData = loadBookParameters(activity, path) {}.fileData
                    try {
                        book.save(activity)
                        val restored = loadBookParameters(activity, path) {}
                        options.prefs.edit().putString(GlobalOptions.COLOR_MODE, "CM_INVERTED").apply()
                        assertEquals(Color.BLACK, ColorUtil.transformColor(Color.WHITE, options.readingMatrix(restored)))
                        assertEquals("CM_WHITE_ON_BLUE", restored.nightColorMode)
                        assertEquals(book.customColors, restored.customColors)
                    } finally {
                        activity.deleteFile(book.fileData)
                    }
                }
            }
        } finally {
            app.currentBookParameters = previous
        }
    }
}
