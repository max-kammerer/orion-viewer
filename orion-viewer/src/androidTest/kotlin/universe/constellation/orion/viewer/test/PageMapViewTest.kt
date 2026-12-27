package universe.constellation.orion.viewer.test

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.test.annotation.UiThreadTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import universe.constellation.orion.viewer.test.framework.appContext
import universe.constellation.orion.viewer.view.PageMapView

class PageMapViewTest {
    @Test
    @UiThreadTest
    fun redrawOnlyForVisibleChanges() {
        val map = PageMapView(appContext)
        val row = FrameLayout(appContext)
        row.addView(map, FrameLayout.LayoutParams.WRAP_CONTENT, 100)
        val canvas = Canvas(Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888))
        fun drawRow() {
            row.measure(MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY))
            row.layout(0, 0, 200, 100)
            row.draw(canvas)
        }

        map.update(null, 100, 200)
        drawRow()
        map.update(Rect(0, 0, 100, 200), 100, 200)
        assertFalse(map.isDirty)
        assertFalse(map.isLayoutRequested)

        val visible = Rect(0, 0, 100, 100)
        map.update(visible, 100, 200)
        assertTrue(map.isDirty)
        assertFalse(map.isLayoutRequested)
        drawRow()
        map.update(visible, 100, 200)
        assertFalse(map.isDirty)

        map.visibility = View.GONE
        drawRow()
        map.update(null, 200, 200)
        assertTrue(map.showsWholePage)
        map.update(visible, 200, 200)
        assertFalse(map.showsWholePage)
        assertFalse(row.isLayoutRequested)
        map.visibility = View.VISIBLE
        drawRow()
        assertEquals(100, map.width)
    }
}
