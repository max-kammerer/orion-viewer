/*
 * Orion Viewer - pdf, djvu, xps and cbz file viewer for android devices
 *
 * Copyright (C) 2011-2013  Michael Bogdanov & Co
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package universe.constellation.orion.viewer.prefs

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Build.VERSION.CODENAME
import android.os.Build.VERSION.RELEASE
import android.os.Debug
import android.system.Os
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.multidex.MultiDex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import universe.constellation.orion.viewer.AndroidLogger
import universe.constellation.orion.viewer.AndroidLogger.startLogger
import universe.constellation.orion.viewer.AndroidLogger.stopLogger
import universe.constellation.orion.viewer.BuildConfig
import universe.constellation.orion.viewer.BuildConfig.DEBUG
import universe.constellation.orion.viewer.BuildConfig.VERSION_NAME
import universe.constellation.orion.viewer.FileUtil
import universe.constellation.orion.viewer.pdf.PdfDocument
import universe.constellation.orion.viewer.shrinkMupdfStore
import universe.constellation.orion.viewer.FileUtil.beautifyFileSize
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.analytics.Analytics
import universe.constellation.orion.viewer.analytics.ProcessMemory
import universe.constellation.orion.viewer.android.isAtJellyBean
import universe.constellation.orion.viewer.android.isAtLeastLollipop
import universe.constellation.orion.viewer.bookmarks.BookmarkAccessor
import universe.constellation.orion.viewer.device.AndroidDevice
import universe.constellation.orion.viewer.document.Document
import universe.constellation.orion.viewer.device.MagicBookBoeyeDevice
import universe.constellation.orion.viewer.device.OnyxDevice
import universe.constellation.orion.viewer.device.OnyxUtil
import universe.constellation.orion.viewer.device.calcDjvuCacheSize
import universe.constellation.orion.viewer.device.calcFZCacheSize
import universe.constellation.orion.viewer.formats.setArchivesAsComics
import universe.constellation.orion.viewer.isTraceEnabled
import universe.constellation.orion.viewer.log
import universe.constellation.orion.viewer.logger
import universe.constellation.orion.viewer.prefs.GlobalOptions.Companion.DEFAULT_LANGUAGE
import universe.constellation.orion.viewer.test.IdlingResource
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.properties.Delegates

class OrionApplication : Application(), DefaultLifecycleObserver {

    internal var idlingRes = IdlingResource()

    val options: GlobalOptions by lazy {
        GlobalOptions(this, androidx.preference.PreferenceManager.getDefaultSharedPreferences(this))
    }

    val keyBindingPrefs: KeyBindingPreferences by lazy {
        KeyBindingPreferences(getSharedPreferences("key_binding", MODE_PRIVATE))
    }

    val analytics: Analytics by lazy {
        Analytics.initialize(
            contentResolver,
            BuildConfig.ANALYTICS
        )
    }

    var tempOptions: TemporaryOptions? = null
        private set

    private var bookmarkAccessor: BookmarkAccessor? = null

    var viewActivity: OrionViewerActivity? = null

    var currentBookParameters: LastPageInfo? = null

    val device = createDevice()

    private var currentLanguage: String = DEFAULT_LANGUAGE

    val sdkVersion: Int
        get() = Build.VERSION.SDK_INT

    override fun onCreate() {
        logger = AndroidLogger
        startOrStopDebugLogger(options.getBooleanProperty("DEBUG", false))
        instance = this
        super<Application>.onCreate()
        setLanguage(options.appLanguage)
        options.OPEN_ARCHIVES_AS_COMICS.observeForever { setArchivesAsComics(it) }
        val totalMemory = getTotalMemory(this)
        setMupdfCacheLimit(totalMemory)
        FileUtil.djvuCacheLimit = calcDjvuCacheSize(totalMemory ?: 0)
        logOrionAndDeviceInfo(totalMemory)
        initDjvuResources(this)
    }

    fun setLanguage(langCode: String) {
        currentLanguage = langCode
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val keepPercent = when {
            level >= TRIM_MEMORY_MODERATE -> 0
            level >= TRIM_MEMORY_BACKGROUND -> 25
            level >= TRIM_MEMORY_UI_HIDDEN -> 50
            /* RUNNING_* come while the app is on screen: the visible pages' images would be
               decoded again on the next scroll, so part of the store is always kept. */
            level >= TRIM_MEMORY_RUNNING_CRITICAL -> 35
            else -> 50
        }
        /* Off the main thread: emptying a big mupdf store takes long enough to cause an ANR
           (seen in fz_shrink_store on a phone), and RUNNING_* levels arrive while a book is on
           screen. The document is taken here, on the main thread; trims run one at a time. */
        val document = viewActivity?.controller?.document
        trimScope.launch { trimDocumentCache(level, keepPercent, document) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val trimScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /**
     * The engine caches are the only sizeable memory the app can give back without losing the
     * open pages. The mupdf store is one per process and doesn't follow the current document: a
     * closed pdf keeps its entries until its last page is dropped, which happens in the
     * background after the next book is already open, and a leaked page would keep them for
     * good. So it is trimmed whatever is on screen (a no-op when empty), then the current
     * engine's own cache, which for djvu lives in the document's context.
     */
    private fun trimDocumentCache(level: Int, keepPercent: Int, document: Document?) {
        val before = Debug.getNativeHeapAllocatedSize() shr 20
        /* In the background the system repeats a level about once a minute (seen: COMPLETE every
           minute on a 1 GB KitKat tablet, a 10 MB heap each time). If nothing has been decoded
           since the last trim and this one isn't stricter, there is nothing to give back: skip
           it, snapshot, log and report included. */
        if (lastTrimHeapMb >= 0 && before <= lastTrimHeapMb + TRIM_GROWTH_MB && keepPercent >= lastTrimKeepPercent) {
            skippedTrims++
            return
        }
        val start = System.nanoTime()
        try {
            if (document !is PdfDocument) shrinkMupdfStore(keepPercent, "trim")
            document?.trimCache(keepPercent)
        } catch (e: Exception) {
            log("Cache trim failed for $document", e)
            analytics.error(e)
            return
        }
        val tookMs = (System.nanoTime() - start) / 1_000_000
        val after = ProcessMemory.snapshot()
        lastTrimHeapMb = after.nativeHeapMb
        lastTrimKeepPercent = keepPercent
        log("Memory trim, level $level: ${document ?: "no document"} cache kept at $keepPercent% in ${tookMs}ms, native heap ${before}M -> ${after.nativeHeapMb}M, $after, since last report: skipped $skippedTrims, unreported $unreportedTrims")
        /* Without a book there is next to nothing to trim: such events were about a quarter of all
           and only noise (a 4 MB heap), so they aren't reported. The trim itself still runs. */
        if (document == null) return
        /* A trim that gave back next to nothing isn't reported either, only counted; the counts
           go with the next reported trim. A slow one is reported whatever it freed. */
        if (before - after.nativeHeapMb < TRIM_REPORT_MIN_MB && tookMs < TRIM_REPORT_SLOW_MS) {
            unreportedTrims++
            return
        }
        analytics.memoryTrim(
            level, keepPercent, document.javaClass.simpleName, before, after.nativeHeapMb, after.vmSizeMb,
            tookMs, skippedTrims, unreportedTrims
        )
        skippedTrims = 0
        unreportedTrims = 0
    }

    /* Trim bookkeeping, touched only on the trim thread (trimScope runs one at a time). */
    private var lastTrimHeapMb = -1L
    private var lastTrimKeepPercent = 100
    private var skippedTrims = 0
    private var unreportedTrims = 0

    fun updateLanguage(res: Resources) {
        try {
            val currentLocales = ConfigurationCompat.getLocales(res.configuration)
            val newLocale =
                if (DEFAULT_LANGUAGE == currentLanguage) Locale.getDefault() else Locale(
                    currentLanguage
                )
            if (!currentLocales.isEmpty) {
                if (newLocale.language == currentLocales[0]?.language) return
            }
            log("Updating locale to $currentLanguage from ${currentLocales[0]?.language}")

            if (Build.VERSION.SDK_INT >= 17) {
                val prevLocales = Array(currentLocales.size()) { currentLocales.get(it) }
                ConfigurationCompat.setLocales(
                    res.configuration,
                    LocaleListCompat.create(newLocale, *prevLocales)
                )
            } else {
                res.configuration.locale = newLocale
            }
            res.updateConfiguration(res.configuration, res.displayMetrics)
        } catch (e: Exception) {
            log("Error setting locale: $currentLanguage", e)
            analytics.error(e)
        }

    }

    fun onNewBook() {
        tempOptions = TemporaryOptions()
    }


    fun applyTheme(activity: Activity) {
        val theme = resolveTheme(options.applicationTheme)
        activity.setTheme(applicationThemeId(theme, activity.resources.configuration.uiMode, options.nightReading))
    }

    internal fun resolveTheme(theme: String): String =
        if (theme == GlobalOptions.APPLICATION_THEME_DEFAULT) device.defaultTheme else theme

    fun getBookmarkAccessor(): BookmarkAccessor {
        if (bookmarkAccessor == null) {
            bookmarkAccessor = BookmarkAccessor(this)
        }
        return bookmarkAccessor!!
    }

    fun destroyMainActivity() {
        destroyDb()
        viewActivity = null
        currentBookParameters = null
    }

    private fun destroyDb() {
        if (bookmarkAccessor != null) {
            bookmarkAccessor!!.close()
            bookmarkAccessor = null
        }
    }

    //temporary hack
    fun processBookOptionChange(key: String, value: Any) {
        viewActivity?.controller?.run {
            when (key) {
                "walkOrder" -> changetWalkOrder(value as String)
                "pageLayout" -> changetPageLayout(value as Int)
                "contrast" -> changeContrast(value as Int)
                "threshold" -> changeThreshhold(value as Int)
                "screenOrientation" -> changeOrinatation(value as String)
                "colorMode", "customColors", "nightColorMode", "nightCustomColors" ->
                    currentBookParameters?.let { changeColorMode(it, true) }
                "zoom" -> changeZoom(value as Int)
                "logicalPageOffset" -> changeLogicalPageOffset(value as Int)
                "pagesPerSheet" -> changePagesPerSheet(value as Int)
                "leftMargin" -> changeCropMargins(margins.copy(left = value as Int))
                "rightMargin" -> changeCropMargins(margins.copy(right = value as Int))
                "topMargin" -> changeCropMargins(margins.copy(top = value as Int))
                "bottomMargin" -> changeCropMargins(margins.copy(bottom = value as Int))
            }
        }
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        if (DEBUG) {
            MultiDex.install(this)
        }
    }

    fun debugLogFolder(): File? {
        val external = cacheDir ?: return null
        return File(external, "debug/logs")
    }

    fun oldDebugLogFolder(): File? {
        val external = getExternalFilesDir(null) ?: return null
        return File(external, "debug/logs")
    }

    fun startOrStopDebugLogger(start: Boolean) {
        isTraceEnabled = start
        if (start) {
            try {
                val logFolder = debugLogFolder()
                if (logFolder != null) {
                    logFolder.mkdirs()
                    val filePrefix = SimpleDateFormat("yyyy_MM_dd_HH_mm_ss_").format(Date())
                    val file = File.createTempFile(filePrefix, ".trace.txt", logFolder)
                    startLogger(file)
                    log("Starting Logger in $file")
                } else {
                    log("Can't start logger")
                }
            } catch (e: Throwable) {
                log(e)
            }
        } else {
            log("Stopping logger")
            stopLogger()
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        startOrStopDebugLogger(false)
    }

    companion object {
        var instance: OrionApplication by Delegates.notNull()
            private set

        fun logOrionAndDeviceInfo(totalMemory: Long?) {
            log("Orion Viewer $VERSION_NAME")
            log("Android version :  $CODENAME $RELEASE")
            log("Total:  ${totalMemory?.beautifyFileSize()}")
            log("Mupdf cache:  ${calcFZCacheSize(totalMemory ?: 0).beautifyFileSize()}")
            log("Djvu cache:  ${calcDjvuCacheSize(totalMemory ?: 0).beautifyFileSize()}")
            log("Device: $DEVICE")
            log("Model: $MODEL")
            log("Manufacturer:  $MANUFACTURER")
        }

        fun getTotalMemory(applicationContext: Context): Long? {
            if (isAtJellyBean()) {
                val memInfo = ActivityManager.MemoryInfo()
                (applicationContext.getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(
                    memInfo
                )
                return memInfo.totalMem
            }
            return null
        }

        @JvmStatic
        fun createDevice(): AndroidDevice {
            if (ONYX_DEVICE) {
                log("Using Onyx Device")
                return OnyxDevice()
            }

            if (RK30SDK) {
                log("Using RK30SDK")
                return MagicBookBoeyeDevice()
            }


            log("Using default android device")
            return AndroidDevice()
        }

        @JvmField
        val MANUFACTURER = getField("MANUFACTURER")

        @JvmField
        val MODEL = getField("MODEL")

        @JvmField
        val DEVICE = getField("DEVICE")

        @JvmField
        val HARDWARE = getField("HARDWARE")

        @JvmField
        val ONYX_DEVICE = "ONYX".equals(MANUFACTURER, ignoreCase = true) && OnyxUtil.isEinkDevice

        @JvmField
        val RK30SDK = "rk30sdk".equals(MODEL, ignoreCase = true) && ("T62D".equals(
            DEVICE,
            ignoreCase = true
        ) || DEVICE.lowercase(Locale.getDefault()).contains("onyx"))

        private fun getField(name: String): String =
            try {
                Build::class.java.getField(name).get(null) as String
            } catch (e: Exception) {
                log("Exception on extracting Build property: $name")
                "!ERROR!"
            }


        @JvmField
        val version: String = Build.VERSION.INCREMENTAL

        /* Native heap growth since the last trim below which a trim is skipped, MB. */
        private const val TRIM_GROWTH_MB = 10
        /* A trim is reported if it freed at least this much (MB) or took at least this long (ms). */
        private const val TRIM_REPORT_MIN_MB = 5
        private const val TRIM_REPORT_SLOW_MS = 300

        @Volatile
        private var djvuResources: Job? = null

        @Synchronized
        fun initDjvuResources(orionApplication: Context): Job? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return null
            djvuResources?.let { return it }
            val fileToCopy = File(orionApplication.filesDir, "djvuConf")
            val envPath = File(fileToCopy, "osi").absolutePath
            Os.setenv("DJVU_CONFIG_DIR", envPath, true)
            return CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                copyResIfNotExists(orionApplication.assets, "osi", fileToCopy)
            }.also { djvuResources = it }
        }

        fun setMupdfCacheLimit(memorySize: Long?){
            if (isAtLeastLollipop()) {
                val cacheSize = calcFZCacheSize(memorySize ?: 0)
                Os.setenv("FZ_JAVA_STORE_SIZE", cacheSize.toString(), true)
            }
        }
    }
}

internal fun applicationThemeId(theme: String, uiMode: Int, nightReading: Boolean): Int = when (theme) {
    "SYSTEM" -> readerTheme(uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    GlobalOptions.THEME_READING -> readerTheme(nightReading)
    "GRAPHITE" -> R.style.Theme_Orion_Graphite
    "PAPER" -> R.style.Theme_Orion_Paper
    "E_INK" -> R.style.Theme_Orion_EInk
    "LIGHT" -> R.style.Theme_Orion_Light_NoActionBar
    "ANDROID_LIGHT" -> R.style.Theme_Orion_Android_Light_NoActionBar
    "ANDROID_DARK" -> R.style.Theme_Orion_Android_Dark_NoActionBar
    else -> R.style.Theme_Orion_Dark_NoActionBar
}

private fun readerTheme(night: Boolean) =
    if (night) R.style.Theme_Orion_Graphite else R.style.Theme_Orion_Paper
