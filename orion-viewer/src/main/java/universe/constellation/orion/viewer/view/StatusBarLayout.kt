package universe.constellation.orion.viewer.view

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.widget.LinearLayout
import universe.constellation.orion.viewer.R

/** Keep the row at the screen edge. Only the title (the first, weighted child) gives up space. */
class StatusBarLayout(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    internal var cutout: Rect? = null
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private var spacedChild: LayoutParams? = null
    private var gap = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        spacedChild?.let { it.rightMargin -= gap }
        spacedChild = null
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val camera = cutout ?: return

        // Pack the indicators from the right. Move the first one that won't fit, and
        // everything before it, to the left of the camera. Keep the two page labels together.
        var right = measuredWidth - paddingRight
        for (i in childCount - 1 downTo 0) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            if (child.id == R.id.totalPages) continue
            val last = if (child.id == R.id.page) getChildAt(i + 1) else child
            val params = last.layoutParams as LayoutParams
            val first = child.layoutParams as LayoutParams
            var left = right - child.measuredWidth - first.leftMargin - first.rightMargin
            if (last !== child) left -= last.measuredWidth + params.leftMargin + params.rightMargin
            if (left < camera.right + paddingRight) {
                gap = right - camera.left + paddingLeft
                spacedChild = params
                params.rightMargin += gap
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                return
            }
            right = left
        }
    }
}
