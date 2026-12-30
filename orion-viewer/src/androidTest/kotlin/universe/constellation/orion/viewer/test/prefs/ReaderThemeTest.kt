package universe.constellation.orion.viewer.test.prefs

import android.content.res.Configuration
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.applicationThemeId

class ReaderThemeTest {
    @Test
    fun onlySystemThemeFollowsTheDevice() {
        val day = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_NO
        val night = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_YES
        assertEquals(R.style.Theme_Orion_Paper, applicationThemeId("SYSTEM", day))
        assertEquals(R.style.Theme_Orion_Graphite, applicationThemeId("SYSTEM", night))
        val themes = InstrumentationRegistry.getInstrumentation().targetContext.resources
            .getStringArray(R.array.application_theme)
        for (theme in themes.filterNot { it == "SYSTEM" }) {
            assertEquals(theme, applicationThemeId(theme, day), applicationThemeId(theme, night))
        }
    }

    @Test
    fun savedThemesKeepTheirReaderLayout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val legacy = setOf("DEFAULT", "DARK", "LIGHT", "ANDROID_DARK", "ANDROID_LIGHT")
        val themes = context.resources.getStringArray(R.array.application_theme)
        assertEquals(legacy + setOf("SYSTEM", "GRAPHITE", "PAPER", "E_INK"), themes.toSet())
        for (key in themes) {
            val themed = ContextThemeWrapper(context, applicationThemeId(key, Configuration.UI_MODE_NIGHT_NO))
            val compact = themed.theme.resolveAttribute(R.attr.readerPanelBorder, TypedValue(), true)
            assertEquals(key, key !in legacy, compact)
        }
    }
}
