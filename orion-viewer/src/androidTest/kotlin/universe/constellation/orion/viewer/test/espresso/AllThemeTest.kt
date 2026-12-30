package universe.constellation.orion.viewer.test.espresso

import androidx.test.core.app.launchActivity
import androidx.test.espresso.Espresso
import org.junit.Assert
import org.junit.Test
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.GlobalOptions
import universe.constellation.orion.viewer.test.framework.BaseInstrumentationTest
import universe.constellation.orion.viewer.test.framework.BookDescription
import universe.constellation.orion.viewer.test.framework.appContext

class AllThemeTest : BaseInstrumentationTest() {

    @Test
    fun testThemes() {
        val themes = appContext.resources.getStringArray(R.array.application_theme)

        Assert.assertEquals(appContext.resources.getStringArray(R.array.application_theme_desc).size, themes.size)
        Assert.assertEquals(themes.size, themes.toSet().size)

        themes.forEach { theme ->
            val activity = launchActivity<OrionViewerActivity>(BookDescription.SICP.toOpenIntent {
                this.putExtra(GlobalOptions.APPLICATION_THEME, theme)
            })
            Espresso.onIdle()

            try {
                with(this) {
                    activity.openCropDialog()
                    closeDialog()
                    //TODO check colors
                }
            } finally {
                activity.close()
            }
        }
    }

}
