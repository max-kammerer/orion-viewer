package universe.constellation.orion.viewer.test.prefs

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.descendants
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.OrionApplication
import universe.constellation.orion.viewer.prefs.applicationThemeId
import kotlin.math.roundToInt

class ReaderThemeTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun px(dp: Int) = (dp * inst.targetContext.resources.displayMetrics.density).roundToInt()

    private fun forEachReaderMenu(check: (ViewGroup) -> Unit) {
        inst.runOnMainSync {
            for (theme in listOf("GRAPHITE", "PAPER", "E_INK", "DARK", "LIGHT", "ANDROID_DARK", "ANDROID_LIGHT")) {
                val context = ContextThemeWrapper(inst.targetContext, applicationThemeId(theme, Configuration.UI_MODE_NIGHT_NO, false))
                check(LayoutInflater.from(context).inflate(R.layout.new_menu, null) as ViewGroup)
            }
        }
    }

    @Test
    fun topActionsLeaveSpaceAfterExitAndFitBesideCutouts() {
        forEachReaderMenu { menu ->
            val top = menu.findViewById<ViewGroup>(R.id.menu_top_actions)
            val exit = top.findViewById<View>(R.id.exit_menu_item)
            val group = top.findViewById<LinearLayout>(R.id.menu_top_group)
            val extra = menu.findViewById<LinearLayout>(R.id.menu_top_extra)
            assertEquals(R.id.day_night_menu_item, group.getChildAt(0).id)
            assertEquals(R.id.more_menu_item, group.getChildAt(4).id)
            extra.visibility = View.VISIBLE
            for ((width, inset) in listOf(320 to 0, 360 to 40, 800 to 0)) {
                top.setPadding(px(5), 0, px(5 + inset), 0)
                menu.measure(
                    View.MeasureSpec.makeMeasureSpec(px(width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(px(640), View.MeasureSpec.EXACTLY)
                )
                menu.layout(0, 0, px(width), px(640))
                val bounds = Rect(0, 0, group.width, group.height)
                top.offsetDescendantRectToMyCoords(group, bounds)
                assertTrue(bounds.left >= exit.right + px(16))
                assertEquals(top.width - top.paddingRight, bounds.right)
                val available = bounds.right - exit.right - px(16)
                assertEquals(minOf(available, px(64) * 5), group.width)
                for (i in 0 until group.childCount) {
                    assertEquals(group.width / 5.0, group.getChildAt(i).width.toDouble(), 1.0)
                }
                assertEquals(px(width) - px(4), extra.right)
                assertEquals(top.bottom + px(4), extra.top)
                for (i in 0 until extra.childCount) assertEquals(px(64), extra.getChildAt(i).width)
            }
        }
    }

    @Test
    fun bottomActionsShrinkTogetherAndStayCenteredOnWideScreens() {
        forEachReaderMenu { menu ->
            val panel = menu.findViewById<LinearLayout>(R.id.menu_botton_actions_all)
            val row = menu.findViewById<LinearLayout>(R.id.menu_botton_actions)
            assertEquals(7, row.childCount)
            for ((width, height) in listOf(320 to 426, 320 to 480, 800 to 360, 400 to 800)) {
                menu.measure(
                    View.MeasureSpec.makeMeasureSpec(px(width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(px(height), View.MeasureSpec.EXACTLY)
                )
                menu.layout(0, 0, px(width), px(height))
                for (button in menu.descendants.filterIsInstance<ImageView>()) {
                    assertEquals(menu.resources.getResourceEntryName(button.id), px(48), button.height)
                }
                assertEquals(px(width), panel.width)
                assertEquals(minOf(panel.width, px(64) * row.childCount), row.width)
                assertEquals((panel.width - row.width) / 2, row.left)
                for (i in 0 until row.childCount) {
                    assertEquals(row.width.toDouble() / row.childCount, row.getChildAt(i).width.toDouble(), 1.0)
                }
            }
        }
    }

    @Test
    fun pageLabelsOverlayTheSliderAndLeaveRoomForTheKeyboardInEveryTheme() {
        forEachReaderMenu { menu ->
            val slider = menu.findViewById<SeekBar>(R.id.page_picker_seeker)
            val track = slider.parent as ViewGroup
            val keyboard = menu.findViewById<ImageView>(R.id.page_position)
            val next = menu.findViewById<View>(R.id.page_picker_plus)
            val page = menu.findViewById<TextView>(R.id.cur_page)
            val count = menu.findViewById<TextView>(R.id.page_count)
            for ((current, total) in listOf("49" to "77", "1234-1235" to "2400", "mmmdccclxxxviii-mmmdccclxxxix" to "456")) {
                page.text = current
                count.text = total
                menu.measure(
                    View.MeasureSpec.makeMeasureSpec(px(320), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(px(426), View.MeasureSpec.EXACTLY)
                )
                menu.layout(0, 0, px(320), px(426))
                assertEquals(track.width, slider.width)
                assertEquals(px(48), slider.height)
                assertEquals(track.right + px(8), keyboard.left)
                assertEquals(keyboard.right, next.left)
                assertEquals(px(48), keyboard.width)
                assertEquals(px(48), keyboard.height)
                val labels = page.parent as ViewGroup
                assertEquals(track, labels.parent)
                assertTrue(labels.left >= 0 && labels.right <= slider.width)
                assertTrue(page.width > 0 && count.right <= labels.width - labels.paddingRight)
                assertEquals(1, page.lineCount)
            }
        }
    }

    @Test
    fun legacyLightThemesUseDarkIconsOnEdgeToEdgeSystemBars() {
        val bars = intArrayOf(android.R.attr.windowLightStatusBar, android.R.attr.windowLightNavigationBar)
        for (name in listOf("LIGHT", "ANDROID_LIGHT", "DARK", "ANDROID_DARK")) {
            val theme = applicationThemeId(name, Configuration.UI_MODE_NIGHT_NO, false)
            val attrs = ContextThemeWrapper(inst.targetContext, theme).obtainStyledAttributes(bars)
            val light = Build.VERSION.SDK_INT >= 35 && name.endsWith("LIGHT")
            try {
                assertEquals(name, light, attrs.getBoolean(0, false))
                assertEquals(name, light, attrs.getBoolean(1, false))
            } finally {
                attrs.recycle()
            }
        }
    }

    @Test
    fun legacyThemesShareOrionArtworkWithPaperAndGraphite() {
        val attributes = intArrayOf(R.attr.orionSkyBackground, R.attr.orionStar, R.attr.orionGold, R.attr.orionPage, R.attr.orionCover)
        fun palette(name: String): List<Int> {
            val theme = applicationThemeId(name, Configuration.UI_MODE_NIGHT_NO, false)
            val context = ContextThemeWrapper(inst.targetContext, theme)
            return attributes.map { attr ->
                val value = TypedValue()
                assertTrue(name, context.theme.resolveAttribute(attr, value, true))
                if (attr == R.attr.orionSkyBackground) value.resourceId else value.data
            }
        }
        val light = palette("PAPER")
        val dark = palette("GRAPHITE")
        assertTrue(light != dark)
        assertEquals(light, palette("LIGHT"))
        assertEquals(light, palette("ANDROID_LIGHT"))
        assertEquals(dark, palette("DARK"))
        assertEquals(dark, palette("ANDROID_DARK"))
    }

    @Test
    fun automaticThemesFollowOnlyTheirSelectedMode() {
        val day = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_NO
        val night = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_YES
        assertEquals(R.style.Theme_Orion_Paper, applicationThemeId("SYSTEM", day, true))
        assertEquals(R.style.Theme_Orion_Graphite, applicationThemeId("SYSTEM", night, false))
        assertEquals(R.style.Theme_Orion_Paper, applicationThemeId("READING", night, false))
        assertEquals(R.style.Theme_Orion_Graphite, applicationThemeId("READING", day, true))
        val themes = InstrumentationRegistry.getInstrumentation().targetContext.resources
            .getStringArray(R.array.application_theme)
        for (theme in themes.filterNot { it == "SYSTEM" || it == "READING" }) {
            assertEquals(theme, applicationThemeId(theme, day, false), applicationThemeId(theme, night, true))
        }
    }

    @Test
    fun defaultUsesGraphiteAndExplicitThemesKeepTheirPanelColors() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as OrionApplication
        val legacy = setOf("DARK", "LIGHT", "ANDROID_DARK", "ANDROID_LIGHT")
        val themes = context.resources.getStringArray(R.array.application_theme)
        assertEquals(legacy + setOf("DEFAULT", "SYSTEM", "READING", "GRAPHITE", "PAPER", "E_INK"), themes.toSet())
        for (key in themes) {
            val resolved = app.resolveTheme(key)
            assertEquals(key, if (key == "DEFAULT") "GRAPHITE" else key, resolved)
            val themed = ContextThemeWrapper(context, applicationThemeId(resolved, Configuration.UI_MODE_NIGHT_NO, false))
            val hasPanelBorder = themed.theme.resolveAttribute(R.attr.readerPanelBorder, TypedValue(), true)
            assertEquals(key, key !in legacy, hasPanelBorder)
        }
    }
}
