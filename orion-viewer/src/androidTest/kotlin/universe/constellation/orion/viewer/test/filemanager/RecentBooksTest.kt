package universe.constellation.orion.viewer.test.filemanager

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.Permissions
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.cacheContentFolder
import universe.constellation.orion.viewer.filemanager.FileIcons
import universe.constellation.orion.viewer.filemanager.OrionFileManagerActivity
import universe.constellation.orion.viewer.filemanager.RecentListAdapter
import universe.constellation.orion.viewer.filemanager.RecentListFragment
import universe.constellation.orion.viewer.prefs.GlobalOptions
import universe.constellation.orion.viewer.prefs.RecentBooks
import universe.constellation.orion.viewer.prefs.SettingsTransfer
import java.io.File

class RecentBooksTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device by lazy { UiDevice.getInstance(inst) }
    private val prefs = context.getSharedPreferences("recent_books_test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }

    private val history = context.getSharedPreferences("reading_history_test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }

    private fun recentBooks() = RecentBooks(history, prefs)

    @After
    fun cleanUp() {
        prefs.edit().clear().commit()
        history.edit().clear().commit()
    }

    private fun book(path: String, page: Int = 0, count: Int = 100) = LastPageInfo().apply {
        openingFileName = path
        pageNumber = page
        totalPages = count
    }

    @Test
    fun emptyHistoryStaysEmptyAfterRemovingTheLastBookAndReloading() {
        val books = recentBooks()
        assertTrue(books.entries.isEmpty())

        val info = book("only.pdf")
        books.opened(info)
        books.remove(books.entries.single())
        info.pageNumber = 1
        books.updatePosition(info)

        assertTrue(books.entries.isEmpty())
        assertFalse(history.contains("recent_0"))
        assertFalse(history.contains("recent_progress_only.pdf"))
        assertTrue(recentBooks().entries.isEmpty())
    }

    @Test
    fun zeroLimitFallsBackToDefaultWithoutClearingHistory() {
        val books = recentBooks()
        books.opened(book("oldest.pdf"))
        prefs.edit().putString(GlobalOptions.HISTORY_LIMIT, "0").apply()
        books.applyLimit()
        assertEquals("oldest.pdf", books.entries.single().path)

        repeat(GlobalOptions.DEFAULT_HISTORY_LIMIT) { books.opened(book("$it.pdf")) }
        val restored = recentBooks().entries
        assertEquals(GlobalOptions.DEFAULT_HISTORY_LIMIT, restored.size)
        assertEquals("0.pdf", restored.last().path)
    }

    @Test
    fun legacyPathsAndUnreadableDetailsStillOpen() {
        val path = "/books/test.pdf"
        prefs.edit().putString("recent_0", path).apply()
        prefs.edit().putString("recent_details", "{").apply()
        val books = recentBooks()
        assertNull(books.entries.single().progress)
        assertEquals(path, books.entries.single().path)
        books.opened(book(path, 8))
        assertEquals(9, recentBooks().entries.single().progress!!.percent)
        assertEquals(path, history.getString("recent_0", null))
        assertFalse(SettingsTransfer.export(prefs, prefs).contains("recent_"))
    }

    @Test
    fun migratesLegacyProgressAndUpdatesOnlyOneEntry() {
        val path = "/books/test.pdf"
        val details = JSONObject().put(path, JSONObject()
            .put("openedAt", 123L).put("page", 4).put("total", 20)
            .put("offset", -2).put("perSheet", 2))
        prefs.edit().putString("recent_0", path).putString("recent_1", "other.pdf")
            .putString("recent_details", details.toString()).apply()
        val books = recentBooks()
        assertFalse(prefs.all.keys.any { it.startsWith("recent_") })
        assertFalse(history.contains("recent_details"))
        val restored = recentBooks().entries
        assertEquals(books.entries, restored)
        val progress = restored.first().progress!!
        assertEquals(123L, progress.openedAt)
        assertEquals(25, progress.percent)
        assertEquals("7-8", progress.pageLabel)
        assertNull(restored.last().progress)

        val before = history.all
        books.updatePosition(book(path, 9, 20))
        val after = history.all
        assertEquals(setOf("recent_progress_$path"), (before.keys + after.keys).filter { before[it] != after[it] }.toSet())
        assertEquals(50, recentBooks().entries.first().progress!!.percent)
        assertFalse(SettingsTransfer.export(prefs, prefs).contains(path))
    }

    @Test
    fun interruptedMigrationDoesNotRestoreRemovedBooks() {
        prefs.edit().putString("recent_0", "old.pdf").putString("LANGUAGE", "en").apply()
        val books = recentBooks()
        books.remove(books.entries.single())
        prefs.edit().putString("recent_0", "old.pdf").apply()
        assertTrue(recentBooks().entries.isEmpty())
        assertFalse(prefs.contains("recent_0"))
        assertEquals("en", prefs.getString("LANGUAGE", null))
    }

    @Test
    fun progressFollowsThePathAndSurvivesReopening() {
        val books = recentBooks()
        val a = book("/a/book.pdf")
        val b = book("/b/book.pdf", 11)
        books.opened(a)
        val time = books.entries.single().progress!!.openedAt
        books.opened(b)
        a.pageNumber = 24
        a.logicalPageOffset = -4
        a.pagesPerSheet = 2
        books.updatePosition(a)
        val restored = recentBooks()
        val progress = restored.entries.last().progress!!
        assertEquals(time, progress.openedAt)
        assertEquals(25, progress.percent)
        assertEquals("45-46", progress.pageLabel)
        assertEquals("196", progress.lastPageLabel)
        restored.opened(a)
        assertEquals(listOf(a.openingFileName, b.openingFileName), restored.entries.map { it.path })
        assertEquals(12, restored.entries.last().progress!!.percent)
        restored.remove(restored.entries.first())
        restored.updatePosition(a)
        assertEquals(b.openingFileName, recentBooks().entries.single().path)
        assertFalse(history.contains("recent_1"))
        assertFalse(history.contains("recent_progress_${a.openingFileName}"))
        assertTrue(history.contains("recent_progress_${b.openingFileName}"))
    }

    @Test
    fun evictsOldestAndBoundsProgress() {
        val books = recentBooks()
        for (i in 0..50) books.opened(book("file-$i.pdf", 100, 1))
        val entries = recentBooks().entries
        assertEquals(50, entries.size)
        assertEquals(100, entries.first().progress!!.percent)
        assertFalse(history.contains("recent_progress_file-0.pdf"))
        books.opened(book("unknown.pdf", count = 0))
        assertNull(books.entries.first().progress)
    }

    @Test
    fun loweringLimitKeepsNewestBooksAndRemovesOldPathsAndProgress() {
        val books = recentBooks()
        repeat(5) { books.opened(book("$it.pdf", it)) }
        prefs.edit().putString(GlobalOptions.HISTORY_LIMIT, "2").apply()
        books.applyLimit()
        assertEquals(listOf("4.pdf", "3.pdf"), books.entries.map { it.path })
        for (i in 2..4) assertFalse(history.contains("recent_$i"))
        assertEquals(2, history.all.keys.count { it.startsWith("recent_progress_") })
        assertTrue(SettingsTransfer.export(prefs, prefs).contains(GlobalOptions.HISTORY_LIMIT))

        prefs.edit().putString(GlobalOptions.HISTORY_LIMIT, "100").apply()
        books.opened(book("new.pdf"))
        val restored = recentBooks().entries
        assertEquals(listOf("new.pdf", "4.pdf", "3.pdf"), restored.map { it.path })
        assertEquals(3, restored.last().progress!!.page)
    }

    @Test
    fun limitAppliesOnRestartAndWhenOpeningAnotherBook() {
        prefs.edit().putString("recent_0", "a.pdf").putString("recent_1", "b.pdf")
            .putString(GlobalOptions.HISTORY_LIMIT, "1").apply()
        val books = recentBooks()
        assertEquals("a.pdf", books.entries.single().path)
        assertFalse(history.contains("recent_1"))
        books.opened(book("c.pdf"))
        assertEquals("c.pdf", recentBooks().entries.single().path)
    }

    @Test
    fun recycledRowsHideUnknownProgressAndTargetTheRightBook() {
        prefs.edit().putString("recent_0", "older.pdf").apply()
        val books = recentBooks()
        books.opened(book("latest.pdf", 49))
        inst.runOnMainSync {
            val themedContext = ContextThemeWrapper(context, R.style.Theme_Orion_Dark_NoActionBar)
            val parent = FrameLayout(themedContext)
            var selected: String? = null
            val adapter = RecentListAdapter(themedContext, books.entries, FileIcons()) { _, book -> selected = book.path }
            val row = adapter.getView(0, null, parent)
            val icon = row.findViewById<ImageView>(R.id.fileImage)
            val pdf = requireNotNull(icon.drawable)
            assertEquals(50, row.findViewById<ProgressBar>(R.id.reading_progress).progress)
            assertEquals(View.VISIBLE, row.findViewById<View>(R.id.continue_reading).visibility)
            adapter.getView(1, row, parent)
            assertSame(pdf, icon.drawable)
            assertEquals("older.pdf", row.findViewById<TextView>(R.id.fileName).text)
            assertEquals(View.GONE, row.findViewById<View>(R.id.reading_details).visibility)
            assertEquals(View.GONE, row.findViewById<View>(R.id.continue_reading).visibility)
            row.findViewById<View>(R.id.recent_more).performClick()
            assertEquals("older.pdf", selected)
            assertEquals(2, adapter.count)
        }
    }

    private fun withHistory(
        books: RecentBooks,
        check: (ActivityScenario<OrionFileManagerActivity>, Resources) -> Unit
    ) {
        val intent = Intent(context, OrionFileManagerActivity::class.java)
            .putExtra(OrionFileManagerActivity.OPEN_RECENTS_TAB, true)
        ActivityScenario.launch<OrionFileManagerActivity>(intent).use { scenario ->
            lateinit var resources: Resources
            var permissionDialog = false
            scenario.onActivity { activity ->
                resources = activity.resources
                permissionDialog = !Permissions.hasReadStoragePermission(activity)
                activity.supportFragmentManager.fragments.filterIsInstance<RecentListFragment>().single()
                    .showBooks(books)
            }
            if (permissionDialog) {
                val warning = By.text(resources.getString(R.string.permission_directory_warning))
                assertTrue(device.wait(Until.hasObject(warning), 5000))
                device.pressBack()
                assertTrue(device.wait(Until.gone(warning), 5000))
            }
            check(scenario, resources)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.JELLY_BEAN_MR2)
    fun removingLastBookShowsChooserExceptDuringSearch() {
        val books = recentBooks()
        books.opened(book("/books/last.pdf"))
        val settings = PreferenceManager.getDefaultSharedPreferences(context)
        val theme = settings.getString(GlobalOptions.APPLICATION_THEME, null)
        settings.edit().putString(GlobalOptions.APPLICATION_THEME, "GRAPHITE").commit()
        try {
            withHistory(books) { scenario, resources ->
                // A pause during startup must not replace the history bound to this fragment.
                scenario.moveToState(Lifecycle.State.STARTED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                val more = By.res(context.packageName, "recent_more")
                requireNotNull(device.wait(Until.findObject(more), 5000)).click()
                removeLastBook(resources)
                scenario.onActivity { activity ->
                    activity.findViewById<View>(R.id.file_search).performClick()
                    assertFalse(activity.findViewById<View>(R.id.choose_book).isShown)
                    activity.controls.closeSearch()
                    assertTrue(activity.findViewById<View>(R.id.choose_book).isShown)
                }
            }
        } finally {
            settings.edit().putString(GlobalOptions.APPLICATION_THEME, theme).commit()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.JELLY_BEAN_MR2)
    fun longPressOpensMenuForThePressedBook() {
        val books = recentBooks()
        books.opened(book("/books/older.pdf"))
        books.opened(book("/books/latest.pdf"))
        withHistory(books) { _, resources ->
            val older = By.text("older.pdf")
            // UI Automator 2.2 releases longClick() right at the system timeout.
            requireNotNull(device.wait(Until.findObject(older), 5000))
                .click(2L * ViewConfiguration.getLongPressTimeout())
            val remove = resources.getString(R.string.recent_remove)
            tapMenuItem(remove)
            assertTrue(device.wait(Until.gone(By.text(remove)), 5000))
            assertTrue(device.wait(Until.hasObject(By.text("latest.pdf")), 5000))
            assertTrue(device.wait(Until.gone(older), 5000))
            assertEquals(listOf("/books/latest.pdf"), recentBooks().entries.map { it.path })
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.JELLY_BEAN_MR2)
    fun missingBookShowsItsPathAndCanBeRemovedFromItsMenu() {
        checkUnavailableBook(File("/books/missing.pdf"), isCopy = false)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.JELLY_BEAN_MR2)
    fun missingCopySuggestsReopeningTheOriginalAndHidesCachePath() {
        checkUnavailableBook(File(context.cacheContentFolder(), "test.provider/absent/story.djvu"), isCopy = true)
    }

    private fun tapMenuItem(label: String) {
        val item = By.text(label)
        requireNotNull(device.wait(Until.findObject(item), 5000)) { label }.click()
    }

    private fun removeLastBook(resources: Resources) {
        tapMenuItem(resources.getString(R.string.recent_remove))
        // The popup can hide the row from UI Automator before the removal callback runs.
        val choose = By.res(context.packageName, "choose_book")
        assertTrue("Expected empty history after removal", device.wait(Until.hasObject(choose), 5000))
        assertEquals(emptyList<String>(), recentBooks().entries.map { it.path })
    }

    private fun checkUnavailableBook(file: File, isCopy: Boolean) {
        val books = recentBooks()
        books.opened(book(file.path))
        val message = By.res("android", "message")
        fun readDialog(): String {
            val text = requireNotNull(device.wait(Until.findObject(message), 5000)).text
            assertEquals(!isCopy, device.hasObject(By.res("android", "button3")))
            device.pressBack()
            assertTrue(device.wait(Until.gone(message), 5000))
            return text
        }
        withHistory(books) { _, resources ->
            val more = By.res(context.packageName, "recent_more")
            requireNotNull(device.wait(Until.findObject(By.text(file.name)), 5000)).click()
            val text = readDialog()
            if (isCopy) {
                assertTrue(text, text.contains(file.name) && !text.contains(file.parent!!))
                assertTrue(text, text.contains(resources.getString(R.string.recent_copy_unavailable)))
            } else {
                assertTrue(text, text.contains(file.path))
                assertTrue(text, text.contains(resources.getString(R.string.recent_file_unavailable)))
            }
            requireNotNull(device.wait(Until.findObject(more), 5000)).click()
            tapMenuItem(resources.getString(R.string.recent_file_details))
            assertEquals(text, readDialog())
            assertEquals(1, books.entries.size)
            requireNotNull(device.wait(Until.findObject(more), 5000)).click()
            removeLastBook(resources)
        }
    }
}
