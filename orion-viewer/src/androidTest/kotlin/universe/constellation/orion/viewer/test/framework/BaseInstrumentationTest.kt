package universe.constellation.orion.viewer.test.framework

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.assertion.ViewAssertions
import androidx.test.espresso.matcher.ViewMatchers
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert
import org.junit.Before
import org.junit.Rule
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.android.isAtLeastKitkat
import universe.constellation.orion.viewer.log
import universe.constellation.orion.viewer.test.espresso.ScreenshotTakingRule
import java.util.regex.Pattern

private val systemErrorButtons = mapOf(
    "System UI isn't responding" to "Close",
    "stopping" to "Close app",
    "has stopped" to "OK"
)
private val systemErrorText = Pattern.compile(
    systemErrorButtons.keys.joinToString("|", ".*(", ").*", transform = Pattern::quote), Pattern.DOTALL
)

abstract class BaseInstrumentationTest : BaseTest() {

    init {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        Espresso.setFailureHandler(EspressoFailureHandler(instrumentation))
    }


    @JvmField
    @Rule
    val screenshotRule = ScreenshotTakingRule()

    protected val device: UiDevice by lazy {
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    }

    @Before
    fun processEmulatorErrors() {
        if (!isAtLeastKitkat()) return

        device.waitForIdle()

        // Check all messages in one pass. Dismissing a dialog can uncover another one.
        repeat(3) {
            val message = device.findObject(By.text(systemErrorText))?.text ?: return
            val button = systemErrorButtons.entries.first { message.contains(it.key) }.value
            device.findObject(By.textContains(button))?.click()
        }
    }

    /**
     * Runs [body], and once more if Espresso gave up waiting for a window with focus. Right after
     * the previous test's activity is torn down, the window manager of a CI emulator is now and
     * then late handing the focus to the freshly launched activity or its dialog: the window is
     * drawn, only nobody owns the focus for longer than Espresso's 10 seconds. Meant for the first
     * interaction after a launch. The exception class is package-private, hence the name check.
     */
    protected fun <T> retryWithoutWindowFocus(body: () -> T): T {
        return try {
            body()
        } catch (e: RuntimeException) {
            if (e.javaClass.simpleName != "RootViewWithoutFocusException") throw e
            log("No window took focus in time, retrying once")
            device.waitForIdle()
            body()
        }
    }

    fun getStringRes(resId: Int): String {
        return InstrumentationRegistry.getInstrumentation().targetContext.resources.getString(resId)
    }

    protected fun ActivityScenario<OrionViewerActivity>.checkFileWasOpened(fileName: String, pageCount: Int) {
        Espresso.onView(ViewMatchers.withId(R.id.view))
            .check(ViewAssertions.matches(ViewMatchers.isCompletelyDisplayed()))
        onActivity {
            Assert.assertNotNull(it.controller)
            Assert.assertEquals(
                fileName,
                it.controller!!.document.filePath.substringAfterLast("/")
            )
            Assert.assertEquals(
                pageCount,
                it.controller!!.document.pageCount
            )
        }
    }

    /** The check mark applies and closes the dialog. */
    protected fun applyZoom() {
        Espresso.onView(ViewMatchers.withId(R.id.option_dialog_bottom_apply)).perform(ViewActions.click())
    }

    protected fun ActivityScenario<OrionViewerActivity>.applyGoTo() {
        val isNewUI = onActivityRes {
            it.globalOptions.isNewUI
        }
        if (!isNewUI) {
            Espresso.onView(ViewMatchers.withId(R.id.option_dialog_bottom_apply)).perform(ViewActions.click())
        } else {
            Espresso.onView(ViewMatchers.withId(R.id.view)).perform(ViewActions.click())
        }
    }

    fun ActivityScenario<OrionViewerActivity>.openZoom() {
        openMenuAndSelect(R.id.zoom_menu_item, R.string.menu_zoom_text)
    }

    fun ActivityScenario<OrionViewerActivity>.openGoTo() {
        openMenuAndSelect(-1, R.string.menu_goto_text)
    }

    fun ActivityScenario<OrionViewerActivity>.openCropDialog() {
        openMenuAndSelect(R.id.crop_menu_item, R.string.menu_crop_text)
    }

    fun ActivityScenario<OrionViewerActivity>.openBookOptions() {
        openMenuAndSelect(R.id.book_options_menu_item, R.string.menu_book_preferences)
    }

    fun applyCrop() {
        Espresso.onView(ViewMatchers.withId(R.id.option_dialog_bottom_apply)).perform(ViewActions.click())
    }

    /** Closes a dialog keeping what it previewed: the crop and zoom dialogs have no close button. */
    fun closeDialog() {
        Espresso.pressBack()
    }

    /**
     * Overflow menu doesn't always open from the first attempt, so retry before failing.
     */
    fun selectOptionsMenuItem(resId: Int) {
        val title = getStringRes(resId)
        repeat(3) {
            if (device.hasObject(By.text(title))) {
                Espresso.onView(ViewMatchers.withText(resId)).perform(ViewActions.click())
                return
            }
            Espresso.openActionBarOverflowOrOptionsMenu(appContext)
            device.wait(Until.findObject(By.text(title)), SHORT_TIMEOUT)
        }
        doFail("Can't find menu item '$title'")
    }

    fun ActivityScenario<OrionViewerActivity>.openMenuAndSelect(id: Int, resId: Int) {
        val newUI = onActivityRes {
            it.showMenu()
            it.isNewUI
        }
        if (newUI) {
            if (id != -1) {
                Espresso.onView(ViewMatchers.withId(id)).perform(ViewActions.click())
            }
        } else {
            val text = appContext.getString(resId)
            if (isAtLeastKitkat()) {
                device.wait(Until.findObject(By.textContains(text)), 1000)
            }
            Espresso.onView(ViewMatchers.withText(resId)).perform(ViewActions.click())
        }
    }
}
