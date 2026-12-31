package universe.constellation.orion.viewer.filemanager

import android.view.MenuItem
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.drawerlayout.widget.DrawerLayout
import universe.constellation.orion.viewer.Action
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.analytics.PERMISSION_FROM_MENU
import universe.constellation.orion.viewer.android.isAtLeastKitkat

class ActionBarDrawerToggle(
    private val activity: OrionFileManagerActivityBase,
    drawerLayout: DrawerLayout,
    toolbar: androidx.appcompat.widget.Toolbar
) : ActionBarDrawerToggle(
    activity,
    drawerLayout,
    toolbar,
    R.string.fileopen_open_in_temporary_file,
    R.string.fileopen_open_in_temporary_file,
) {

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when(val itemId = item.itemId) {
            R.id.nav_system_select ->  {
                if (!isAtLeastKitkat()) return true
                activity.selectDocumentInSystem?.launch(activity.systemSelectMimeTypes)
                return true
            }
            R.id.nav_permissions ->  {
                activity.requestPermissions(PERMISSION_FROM_MENU)
                return true
            }
            R.id.help_menu_item, R.id.about_menu_item, R.id.nav_contribution -> {
                activity.openHelpActivity(itemId)
                return true
            }
            R.id.nav_settings -> {
                Action.OPTIONS.doAction(activity)
                return true
            }
            R.id.nav_export_settings -> {
                activity.settingsTransfer.export()
                return true
            }
            R.id.nav_import_settings -> {
                activity.settingsTransfer.import()
                return true
            }
            R.id.nav_exit -> {
                Action.CLOSE_ACTION.doAction(activity)
                return true
            }
        }

        return super.onOptionsItemSelected(item)
    }
}