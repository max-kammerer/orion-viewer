package universe.constellation.orion.viewer.view

import android.graphics.Rect
import android.view.View
import android.view.ViewTreeObserver

/** Keep the background edge to edge. Only inset a row whose contents could hit the camera. */
internal class CutoutPadding(private val view: View) : ViewTreeObserver.OnPreDrawListener {
    private val original = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
    private val location = IntArray(2)
    private var pending = false

    var cutouts: List<Rect> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            schedule()
        }

    init {
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (cutouts.isNotEmpty()) schedule()
        }
    }

    // Wait for final window coordinates, including a rotation or a move to the bottom.
    // Requesting a second layout inside the first layout can leave children at the old padding.
    private fun schedule() {
        if (pending) return
        pending = true
        view.viewTreeObserver.addOnPreDrawListener(this)
    }

    override fun onPreDraw(): Boolean {
        view.viewTreeObserver.removeOnPreDrawListener(this)
        pending = false
        view.getLocationInWindow(location)
        val x = location[0]
        val y = location[1]
        var left = original.left
        var right = original.right
        var top = original.top
        var bottom = original.bottom
        var middle: Rect? = null
        for (bounds in cutouts) {
            if (bounds.bottom <= y || bounds.top >= y + view.height ||
                bounds.right <= x || bounds.left >= x + view.width) continue
            when {
                bounds.left <= x + original.left -> left = original.left + bounds.right - x
                bounds.right >= x + view.width - original.right -> right = original.right + x + view.width - bounds.left
                view is StatusBarLayout -> middle = Rect(bounds).apply { offset(-x, -y) }
                bounds.top <= y -> top = original.top + bounds.bottom - y
                else -> bottom = original.bottom + y + view.height - bounds.top
            }
        }
        if (view is StatusBarLayout) view.cutout = middle
        if (view.paddingLeft != left || view.paddingTop != top ||
            view.paddingRight != right || view.paddingBottom != bottom) {
            view.setPadding(left, top, right, bottom)
        }
        return !view.isLayoutRequested
    }
}
