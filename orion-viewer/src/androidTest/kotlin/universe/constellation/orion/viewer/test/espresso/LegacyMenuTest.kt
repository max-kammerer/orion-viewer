package universe.constellation.orion.viewer.test.espresso

import android.view.Menu
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.GlobalOptions
import universe.constellation.orion.viewer.test.framework.BookDescription
import universe.constellation.orion.viewer.test.framework.onActivity

class LegacyMenuTest : BaseViewerActivityTest(
    BookDescription.SICP,
    BookDescription.SICP.toOpenIntent { putExtra(GlobalOptions.OLD_UI, true) }
) {
    @Test
    fun readerCommandsAreAvailableWithAnOpenBook() {
        onActivity { activity ->
            assertFalse(activity.isNewUI)

            fun Menu.assertAvailable(vararg ids: Int) {
                for (id in ids) {
                    val item = findItem(id)
                    assertTrue(
                        activity.resources.getResourceEntryName(id),
                        item != null && item.isVisible && item.isEnabled
                    )
                }
            }

            val menu = activity.toolbar.menu
            menu.assertAvailable(
                R.id.search_menu_item,
                R.id.add_bookmark_menu_item,
                R.id.select_text_menu_item,
                R.id.goto_menu_item,
                R.id.bookmarks_menu_item,
                R.id.zoom_menu_item,
                R.id.crop_menu_item,
                R.id.day_night_menu_item,
                R.id.book_options_menu_item,
                R.id.outline_menu_item,
                R.id.open_dictionary_menu_item,
                R.id.options_menu_item,
                R.id.options_other
            )
            requireNotNull(menu.findItem(R.id.options_other).subMenu).assertAvailable(
                R.id.share_menu_item,
                R.id.open_menu_item,
                R.id.help_menu_item,
                R.id.about_menu_item,
                R.id.exit_menu_item
            )
        }
    }
}
