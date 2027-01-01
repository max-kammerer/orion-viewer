package universe.constellation.orion.viewer.test.framework

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import androidx.test.espresso.IdlingRegistry
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.AndroidJUnitRunner
import kotlinx.coroutines.runBlocking
import universe.constellation.orion.viewer.analytics.Analytics
import universe.constellation.orion.viewer.prefs.OrionApplication

class Runner : AndroidJUnitRunner() {

    override fun callApplicationOnCreate(app: Application?) {
        /* Run the build's real analytics with collection off: a broken event or key would
         * otherwise only show up in release. Without google-services.json this is the no-op base. */
        Analytics.dryRun = true
        val idleResource = OperationIdlingResource()
        (app as OrionApplication).idlingRes = idleResource
        IdlingRegistry.getInstance().register(idleResource.res)
        super.callApplicationOnCreate(app)
        /* The application copies the libdjvu message catalog in the background. libdjvu parses
         * it once per process, when the first djvu context is created, and keeps an empty one
         * for good if the files aren't there yet: every later djvu error then reads
         * "** Unrecognized DjVu Message". A test opening a djvu right at start would do exactly
         * that, so the run waits for the copy here; the app itself never does. */
        runBlocking { OrionApplication.initDjvuResources(app)?.join() }
    }

    override fun onStart() {
        // JUnit lists books for parameterized tests before rules run. Grant access
        // before discovery and before ActivityScenarioRule opens the first book.
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> grantManageExternalStorage()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                grantPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                grantPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        super.onStart()
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun grantPermission(permission: String) {
        if (targetContext.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            runShellCommand("pm grant ${targetContext.packageName} $permission")
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun runShellCommand(command: String) {
        val fd = uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun grantManageExternalStorage() {
        if (Environment.isExternalStorageManager()) return
        runShellCommand("appops set ${targetContext.packageName} MANAGE_EXTERNAL_STORAGE allow")
        val deadline = System.currentTimeMillis() + SHORT_TIMEOUT
        while (!Environment.isExternalStorageManager() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
    }

    override fun finish(resultCode: Int, results: Bundle?) {
        val res =
            (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OrionApplication).idlingRes as OperationIdlingResource
        IdlingRegistry.getInstance().unregister(res.res)
        super.finish(resultCode, results)
    }
}
