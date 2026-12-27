package universe.constellation.orion.viewer.test

import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.annotation.UiThreadTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.test.framework.appContext
import universe.constellation.orion.viewer.view.StatusBarLayout
import universe.constellation.orion.viewer.view.CutoutPadding

class StatusBarLayoutTest {
    @Test
    @UiThreadTest
    fun cameraGapFollowsTheIndicatorsAndDisappearsOutsideFullscreen() {
        val bar = LayoutInflater.from(appContext).inflate(R.layout.main_statusbar, null) as StatusBarLayout
        val insets = CutoutPadding(bar)
        val title = bar.findViewById<TextView>(R.id.title)
        val page = bar.findViewById<TextView>(R.id.page)
        val total = bar.findViewById<TextView>(R.id.totalPages)
        title.text = "A book with a long title ".repeat(20)
        page.text = "123"
        total.text = "/456"

        fun layout(camera: Rect?) {
            insets.cutouts = listOfNotNull(camera)
            insets.onPreDraw()
            bar.measure(MeasureSpec.makeMeasureSpec(2400, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            bar.layout(0, 0, bar.measuredWidth, bar.measuredHeight)
        }

        layout(null)
        val height = bar.height
        val titleWidth = title.width
        val pageLeft = page.left
        val pageGap = total.left - page.right

        val side = Rect(0, 0, 120, 120)
        val padding = bar.paddingLeft
        layout(side)
        assertEquals(padding + 120, bar.paddingLeft)
        layout(Rect(0, height, 120, height + 120))
        assertEquals(padding, bar.paddingLeft)
        assertEquals(titleWidth, title.width)

        layout(Rect(1100, 0, 1300, 120))
        assertEquals(height, bar.height)
        assertTrue(title.right <= 1100)
        assertEquals(pageLeft, page.left)

        // If only the total fits on the right, move both page labels to the left.
        val notch = Rect(pageLeft - 100, 0, pageLeft + page.width / 2, 120)
        layout(notch)
        assertTrue(total.right <= notch.left)
        assertEquals(pageGap, total.left - page.right)

        layout(null)
        assertEquals(titleWidth, title.width)
        assertEquals(pageLeft, page.left)
    }
}
