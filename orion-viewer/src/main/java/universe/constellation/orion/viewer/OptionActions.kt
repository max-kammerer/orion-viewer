package universe.constellation.orion.viewer

import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import androidx.core.internal.view.SupportMenuItem
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import universe.constellation.orion.viewer.prefs.GlobalOptions

enum class OptionActions(@JvmField val key: String) {
    NONE("NONE"),

    FULL_SCREEN("FULL_SCREEN") {
        override fun doAction(activity: OrionViewerActivity, newValue: Boolean) {
            val window = activity.window
            window.setFlags(
                if (newValue) WindowManager.LayoutParams.FLAG_FULLSCREEN else 0,
                WindowManager.LayoutParams.FLAG_FULLSCREEN
            )
            /* The navigation bar too, shown for a while by a swipe from the edge (issue #204). Only
               since Android 4.4: before the immersive mode any touch brought the navigation bar back
               and resized the window. */
            WindowInsetsControllerCompat(window, window.decorView).apply {
                if (newValue) {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) WindowInsetsCompat.Type.systemBars()
                        else WindowInsetsCompat.Type.statusBars()
                    )
                } else {
                    show(WindowInsetsCompat.Type.systemBars())
                }
            }
            /* The page also under the camera cutout: otherwise the system leaves a black band there. */
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = if (newValue) {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                    }
                }
            }
            //the padding for the cutout changes with the mode, see OrionViewerActivity.fitToInsets
            ViewCompat.requestApplyInsets(window.decorView)
            activity.device!!.fullScreen(newValue, activity)
        }
    },

    SHOW_ACTION_BAR("SHOW_ACTION_BAR") {
        override fun doAction(activity: OrionViewerActivity, newValue: Boolean) {
            if (activity.isNewUI) return
            val toolbar = activity.toolbar
            val layoutParams = toolbar.layoutParams
            if (newValue) {
                layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
            } else {
                layoutParams.height = 0
            }
            toolbar.layoutParams = layoutParams
            activity.invalidateMenu()
        }
    },

    SCREEN_OVERLAPPING_HORIZONTAL("SCREEN_OVERLAPPING_HORIZONTAL") {
        override fun doAction(activity: OrionViewerActivity, hor: Int, ver: Int) {
            val controller = activity.controller
            controller?.changeOverlap(hor, ver)
        }
    },

    SCREEN_OVERLAPPING_VERTICAL("SCREEN_OVERLAPPING_VERTICAL") {
        override fun doAction(activity: OrionViewerActivity, hor: Int, ver: Int) {
            val controller = activity.controller
            controller?.changeOverlap(hor, ver)
        }
    },

    SET_CONTRAST("contrast") {
        override fun doAction(activity: OrionViewerActivity, oldValue: Int, newValue: Int) {
            val controller = activity.controller
            controller?.changeContrast(newValue)
        }
    },

    SET_THRESHOLD("threshold") {
        override fun doAction(activity: OrionViewerActivity, oldValue: Int, newValue: Int) {
            val controller = activity.controller
            controller?.changeThreshhold(newValue)
        }
    };

    open fun doAction(activity: OrionViewerActivity, oldValue: Int, newValue: Int) {
    }

    open fun doAction(activity: OrionViewerActivity,  newValue: Boolean) {

    }

}
