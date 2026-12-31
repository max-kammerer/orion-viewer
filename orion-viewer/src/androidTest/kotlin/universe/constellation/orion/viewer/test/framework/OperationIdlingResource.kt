package universe.constellation.orion.viewer.test.framework

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.idling.CountingIdlingResource
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.test.IdlingResource

class OperationIdlingResource : IdlingResource() {
    val res = CountingIdlingResource("Book loading")

    override fun busy() {
        res.increment()
    }

    override fun free() {
        res.decrement()
    }

}

/** Wait for the viewer's tracked work without initializing Espresso's input injection. */
fun ActivityScenario<OrionViewerActivity>.awaitPage() {
    val deadline = SystemClock.uptimeMillis() + LONG_TIMEOUT
    while (true) {
        val ready = onActivityRes { activity ->
            val loading = activity.orionApplication.idlingRes as OperationIdlingResource
            loading.res.isIdleNow && activity.controller?.pageLayoutManager?.currentPageLayout() != null
        }
        if (ready) return
        check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for the page layout and rendering" }
        SystemClock.sleep(16)
    }
}
