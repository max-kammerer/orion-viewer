package universe.constellation.orion.viewer.test.espresso

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.test.framework.BookDescription
import universe.constellation.orion.viewer.test.framework.onActivity
import universe.constellation.orion.viewer.test.framework.toOpenIntentWithNewUI
import universe.constellation.orion.viewer.view.PageSeekBar

class PageSeekBarTest : BaseViewerActivityTest(BookDescription.SICP, BookDescription.SICP.toOpenIntentWithNewUI()) {
    @Test
    fun keyboardOpensTheCurrentBookPageOnASpread() {
        onActivity {
            val controller = it.controller!!
            controller.changePagesPerSheet(2)
            controller.changeLogicalPageOffset(-12)
            controller.goToPage(6)
            it.showMenu()
        }
        onView(withId(R.id.cur_page)).check(matches(withText("1-2")))
        onView(withId(R.id.page_position)).perform(click())
        onView(withId(R.id.page_picker_message)).check(matches(withText("1")))
    }

    @Test
    fun frontMatterEndsAtTheSheetContainingPageOneWithoutASeparator() {
        onActivity {
            val controller = it.controller!!
            controller.changePagesPerSheet(2)
            val boundary = (controller.pageCount - 1) / 4
            controller.changeLogicalPageOffset(-2 * boundary - 1)
            controller.goToPage(controller.pageCount / 2)
            it.showMenu()
        }
        onView(withId(R.id.page_picker_seeker)).check { view, _ ->
            val slider = view as PageSeekBar
            val bitmap = Bitmap.createBitmap(slider.width, slider.height, Bitmap.Config.ARGB_8888)
            slider.draw(Canvas(bitmap))
            val y = slider.height / 2
            val amber = bitmap.getPixel(slider.width / 8, y)
            val read = bitmap.getPixel(slider.width * 3 / 8, y)
            assertTrue(amber != read)
            val boundary = slider.width * (slider.max / 4) / slider.max
            assertEquals(amber, bitmap.getPixel(boundary - 2, y))
            assertEquals(read, bitmap.getPixel(boundary + 1, y))
        }
    }
}
