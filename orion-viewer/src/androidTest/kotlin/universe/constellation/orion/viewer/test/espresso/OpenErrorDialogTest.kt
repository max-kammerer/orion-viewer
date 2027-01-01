package universe.constellation.orion.viewer.test.espresso

import android.net.Uri
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.not
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.test.framework.BaseInstrumentationTest
import universe.constellation.orion.viewer.test.framework.appContext
import universe.constellation.orion.viewer.test.framework.createTestViewerIntent
import universe.constellation.orion.viewer.test.framework.onActivityRes
import java.io.File

class OpenErrorDialogTest : BaseInstrumentationTest() {
    private fun openDjvu(bytes: ByteArray, checkDialog: (ActivityScenario<OrionViewerActivity>) -> Unit) {
        val file = File.createTempFile("unreadable", ".djvu", appContext.cacheDir)
        try {
            file.writeBytes(bytes)
            val intent = createTestViewerIntent { data = Uri.fromFile(file) }
            ActivityScenario.launch<OrionViewerActivity>(intent).use(checkDialog)
        } finally {
            file.delete()
        }
    }

    @Test
    fun technicalDetailsAreVisibleOnThePanelAfterClosingTheDialog() = openDjvu(ByteArray(64)) {
        val diagnostic = withText(containsString("content=zeros"))
        onView(withId(android.R.id.message)).inRoot(isDialog()).check(matches(not(diagnostic)))
        onView(withId(android.R.id.button3)).inRoot(isDialog()).check(matches(not(isDisplayed())))
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())

        onView(withId(R.id.crash_cause_message)).check(matches(diagnostic)).check(matches(isDisplayed()))
    }

    @Test
    fun errorActionsMatchTheReaderAndClearTheStatusBar() = openDjvu(ByteArray(64)) { scenario ->
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
        onView(withId(R.id.crash_top_actions)).check(matches(isDisplayed()))
        scenario.onActivity { activity ->
            val row = activity.findViewById<View>(R.id.crash_top_actions)
            val exit = activity.findViewById<View>(R.id.crash_close)
            val icon = activity.findViewById<View>(R.id.crash_error_icon)
            val open = activity.findViewById<View>(R.id.crash_open_book)
            assertEquals(row.paddingLeft, exit.left)
            assertEquals((row.paddingLeft + row.width - row.paddingRight - icon.width) / 2, icon.left)
            assertEquals(row.width - row.paddingRight, open.right)
            assertEquals(activity.getString(R.string.menu_exit_text), exit.contentDescription)
            assertEquals(activity.getString(R.string.menu_open_text), open.contentDescription)
            val position = IntArray(2)
            row.getLocationOnScreen(position)
            val bars = ViewCompat.getRootWindowInsets(row)?.getInsets(WindowInsetsCompat.Type.statusBars())
            if (bars != null) assertTrue("Error actions overlap the status bar", position[1] >= bars.top)
        }
    }

    @Test
    fun emptyFileDialogShowsTheExplanation() = openDjvu(byteArrayOf()) { scenario ->
        val reason = scenario.onActivityRes { it.getString(R.string.fileopen_file_is_emppty) }
        onView(withId(android.R.id.message)).inRoot(isDialog())
            .check(matches(withText(containsString(reason))))
        onView(withId(android.R.id.button3)).inRoot(isDialog()).check(matches(not(isDisplayed())))
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
        val absent = scenario.onActivityRes { "<${it.getString(R.string.error_value_absent)}>" }
        onView(withId(R.id.crash_cause_message)).check(matches(withText(absent)))
        onView(withId(R.id.crash_exception_message)).check(matches(withText(absent)))
    }
}
