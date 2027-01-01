package universe.constellation.orion.viewer.test.filemanager

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.util.AtomicFile
import androidx.lifecycle.Lifecycle
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.longClick
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RecentBooksTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val prefs = context.getSharedPreferences("recent_books_test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }

    private val history = File(context.cacheDir, "reading_history_test.json").also { AtomicFile(it).delete() }
    private var active: RecentBooks? = null

    private val RecentBooks.items get() = runBlocking { withTimeout(10000) { snapshot() } }

    private fun recentBooks(): RecentBooks {
        active?.items // Finish pending writes before simulating a fresh process.
        return RecentBooks(prefs) { history }.also { active = it }
    }

    @After
    fun cleanUp() {
        active?.items
        prefs.edit().clear().commit()
        AtomicFile(history).delete()
    }

    private fun book(path: String, page: Int = 0, count: Int = 100) = LastPageInfo().apply {
        openingFileName = path
        pageNumber = page
        totalPages = count
    }

    @Test
    fun openingAndSavingDuringInitialReadPreservesOrderAndCapturedPosition() {
        val path = "/books/Тест, № 1.pdf"
        prefs.edit().putString("recent_0", "previous.pdf").apply()
        val reading = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val books = RecentBooks(prefs) {
            reading.countDown()
            resume.await(10, TimeUnit.SECONDS)
            history
        }.also { active = it }
        try {
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            val info = book(path)
            inst.runOnMainSync {
                books.opened(info)
                info.pageNumber = 20
                books.updatePosition(info)
                info.pageNumber = 42
            }
            assertNull(books.entries.value)
        } finally {
            resume.countDown()
        }
        val restored = recentBooks().items
        assertEquals(listOf(path, "previous.pdf"), restored.map { it.path })
        assertEquals(20, restored.first().progress!!.page)
    }

    @Test
    fun failedMigrationKeepsPathsForRetry() {
        prefs.edit().putString("recent_0", "saved.pdf").apply()
        val blocked = File(context.cacheDir, "history-not-a-directory")
        blocked.writeText("occupied")
        try {
            val books = RecentBooks(prefs) { File(blocked, "history.json") }
            assertEquals("saved.pdf", books.items.single().path)
            assertTrue(prefs.contains("recent_0"))
        } finally {
            blocked.delete()
        }
        assertEquals("saved.pdf", recentBooks().items.single().path)
        assertFalse(prefs.contains("recent_0"))
    }

    @Test
    fun emptyHistoryStaysEmptyAfterRemovingTheLastBookAndReloading() {
        val books = recentBooks()
        assertTrue(books.items.isEmpty())

        val info = book("only.pdf")
        books.opened(info)
        books.remove(books.items.single())
        info.pageNumber = 1
        books.updatePosition(info)

        assertTrue(books.items.isEmpty())
        assertEquals("[]", history.readText())
        assertTrue(recentBooks().items.isEmpty())
    }

    @Test
    fun zeroLimitFallsBackToDefaultWithoutClearingHistory() {
        val books = recentBooks()
        books.opened(book("oldest.pdf"))
        prefs.edit().putString(GlobalOptions.HISTORY_LIMIT, "0").apply()
        books.applyLimit()
        assertEquals("oldest.pdf", books.items.single().path)

        repeat(GlobalOptions.DEFAULT_HISTORY_LIMIT) { books.opened(book("$it.pdf")) }
        val restored = recentBooks().items
        assertEquals(GlobalOptions.DEFAULT_HISTORY_LIMIT, restored.size)
        assertEquals("0.pdf", restored.last().path)
    }

    @Test
    fun legacyPathsAndUnreadableDetailsStillOpen() {
        val path = "/books/test.pdf"
        prefs.edit().putString("recent_0", path).apply()
        prefs.edit().putString("recent_details", "{").apply()
        val books = recentBooks()
        assertNull(books.items.single().progress)
        assertEquals(path, books.items.single().path)
        books.opened(book(path, 8))
        assertEquals(9, recentBooks().items.single().progress!!.percent)
        assertEquals(path, JSONArray(history.readText()).getJSONObject(0).getString("path"))
        assertFalse(SettingsTransfer.export(prefs, prefs).contains("recent_"))
    }

    @Test
    fun migratesLegacyProgressAndPreservesOtherEntries() {
        val path = "/books/test.pdf"
        val details = JSONObject().put(path, JSONObject()
            .put("openedAt", 123L).put("page", 4).put("total", 20)
            .put("offset", -2).put("perSheet", 2))
        prefs.edit().putString("recent_0", path).putString("recent_1", "other.pdf")
            .putString("recent_details", details.toString()).apply()
        val books = recentBooks()
        val restored = books.items
        assertFalse(prefs.all.keys.any { it.startsWith("recent_") })
        assertEquals(path, JSONArray(history.readText()).getJSONObject(0).getString("path"))
        val progress = restored.first().progress!!
        assertEquals(123L, progress.openedAt)
        assertEquals(25, progress.percent)
        assertEquals("7-8", progress.pageLabel)
        assertNull(restored.last().progress)

        books.updatePosition(book(path, 9, 20))
        val after = recentBooks().items
        assertEquals(restored.last(), after.last())
        assertEquals(50, after.first().progress!!.percent)
        assertFalse(SettingsTransfer.export(prefs, prefs).contains(path))
    }

    @Test
    fun interruptedMigrationDoesNotRestoreRemovedBooks() {
        prefs.edit().putString("recent_0", "old.pdf").putString("LANGUAGE", "en").apply()
        val books = recentBooks()
        books.remove(books.items.single())
        assertTrue(books.items.isEmpty())
        prefs.edit().putString("recent_0", "old.pdf").apply()
        assertTrue(recentBooks().items.isEmpty())
        assertFalse(prefs.contains("recent_0"))
        assertEquals("en", prefs.getString("LANGUAGE", null))
    }

    @Test
    fun progressFollowsThePathAndSurvivesReopening() {
        val books = recentBooks()
        val a = book("/a/book.pdf")
        val b = book("/b/book.pdf", 11)
        books.opened(a)
        val time = books.items.single().progress!!.openedAt
        books.opened(b)
        a.pageNumber = 24
        a.logicalPageOffset = -4
        a.pagesPerSheet = 2
        books.updatePosition(a)
        val restored = recentBooks()
        val progress = restored.items.last().progress!!
        assertEquals(time, progress.openedAt)
        assertEquals(25, progress.percent)
        assertEquals("45-46", progress.pageLabel)
        assertEquals("196", progress.lastPageLabel)
        restored.opened(a)
        assertEquals(listOf(a.openingFileName, b.openingFileName), restored.items.map { it.path })
        assertEquals(12, restored.items.last().progress!!.percent)
        restored.remove(restored.items.first())
        restored.updatePosition(a)
        assertEquals(b.openingFileName, recentBooks().items.single().path)
        assertEquals(1, JSONArray(history.readText()).length())
    }

    @Test
    fun evictsOldestAndBoundsProgress() {
        val books = recentBooks()
        for (i in 0..50) books.opened(book("file-$i.pdf", 100, 1))
        val entries = recentBooks().items
        assertEquals(50, entries.size)
        assertEquals(100, entries.first().progress!!.percent)
        assertFalse(entries.any { it.path == "file-0.pdf" })
        books.opened(book("unknown.pdf", count = 0))
        assertNull(books.items.first().progress)
    }

    @Test
    fun loweringLimitKeepsNewestBooksAndRemovesOldPathsAndProgress() {
        val books = recentBooks()
        repeat(5) { books.opened(book("$it.pdf", it)) }
        prefs.edit().putString(GlobalOptions.HISTORY_LIMIT, "2").apply()
        books.applyLimit()
        assertEquals(listOf("4.pdf", "3.pdf"), books.items.map { it.path })
        assertEquals(2, JSONArray(history.readText()).length())
        assertTrue(SettingsTransfer.export(prefs, prefs).contains(GlobalOptions.HISTORY_LIMIT))

        prefs.edit().putString(GlobalOptions.HISTORY_LIMIT, "100").apply()
        books.opened(book("new.pdf"))
        val restored = recentBooks().items
        assertEquals(listOf("new.pdf", "4.pdf", "3.pdf"), restored.map { it.path })
        assertEquals(3, restored.last().progress!!.page)
    }

    @Test
    fun maximumLimitKeepsTheNewestTwoHundredBooks() {
        prefs.edit().putString(GlobalOptions.HISTORY_LIMIT, "200").apply()
        val data = JSONArray()
        repeat(200) { data.put(JSONObject().put("path", "$it.pdf")) }
        history.writeText(data.toString())
        val books = recentBooks()
        books.opened(book("new.pdf"))
        val restored = recentBooks().items
        assertEquals(200, restored.size)
        assertEquals("new.pdf", restored.first().path)
        assertEquals("198.pdf", restored.last().path)
    }

    @Test
    fun limitAppliesOnRestartAndWhenOpeningAnotherBook() {
        prefs.edit().putString("recent_0", "a.pdf").putString("recent_1", "b.pdf")
            .putString(GlobalOptions.HISTORY_LIMIT, "1").apply()
        val books = recentBooks()
        assertEquals("a.pdf", books.items.single().path)
        assertEquals(1, JSONArray(history.readText()).length())
        books.opened(book("c.pdf"))
        assertEquals("c.pdf", recentBooks().items.single().path)
    }

    @Test
    fun recycledRowsHideUnknownProgressAndTargetTheRightBook() {
        prefs.edit().putString("recent_0", "older.pdf").apply()
        val books = recentBooks()
        books.opened(book("latest.pdf", 49))
        val entries = books.items
        inst.runOnMainSync {
            val themedContext = ContextThemeWrapper(context, R.style.Theme_Orion_Dark_NoActionBar)
            val parent = FrameLayout(themedContext)
            var selected: String? = null
            val adapter = RecentListAdapter(themedContext, entries, FileIcons()) { _, book -> selected = book.path }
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
        // Espresso doesn't track the history queue on Dispatchers.IO.
        assertTrue(books.items.isNotEmpty())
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
                onView(withText(R.string.permission_directory_warning)).check(matches(isDisplayed()))
                pressBack()
            }
            check(scenario, resources)
        }
    }

    @Test
    fun removingLastBookShowsChooserExceptDuringSearch() {
        val books = recentBooks()
        books.opened(book("/books/last.pdf"))
        val settings = PreferenceManager.getDefaultSharedPreferences(context)
        val theme = settings.getString(GlobalOptions.APPLICATION_THEME, null)
        settings.edit().putString(GlobalOptions.APPLICATION_THEME, "DARK").commit()
        try {
            withHistory(books) { scenario, _ ->
                // A pause during startup must not replace the history bound to this fragment.
                scenario.moveToState(Lifecycle.State.STARTED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                removeLastBook(books)
                scenario.onActivity { activity ->
                    activity.findViewById<View>(R.id.file_search).performClick()
                    assertFalse(activity.findViewById<View>(R.id.choose_book).isShown)
                    activity.controls.closeSearch()
                    assertTrue(activity.findViewById<View>(R.id.choose_book).isShown)
                }
            }
        } finally {
            val editor = settings.edit()
            if (theme == null) editor.remove(GlobalOptions.APPLICATION_THEME)
            else editor.putString(GlobalOptions.APPLICATION_THEME, theme)
            editor.commit()
        }
    }

    @Test
    fun longPressOpensMenuForThePressedBook() {
        val books = recentBooks()
        books.opened(book("/books/older.pdf"))
        books.opened(book("/books/latest.pdf"))
        withHistory(books) { _, _ ->
            onView(withText("older.pdf")).perform(longClick())
            onView(withText(R.string.recent_remove)).perform(click())
            assertEquals(listOf("/books/latest.pdf"), recentBooks().items.map { it.path })
            onView(withText("latest.pdf")).check(matches(isDisplayed()))
            onView(withText("older.pdf")).check(doesNotExist())
        }
    }

    @Test
    fun missingBookShowsItsPathAndCanBeRemovedFromItsMenu() {
        checkUnavailableBook(File("/books/missing.pdf"), isCopy = false)
    }

    @Test
    fun missingCopySuggestsReopeningTheOriginalAndHidesCachePath() {
        checkUnavailableBook(File(context.cacheContentFolder(), "test.provider/absent/story.djvu"), isCopy = true)
    }

    private fun removeLastBook(books: RecentBooks) {
        onView(withId(R.id.recent_more)).perform(click())
        onView(withText(R.string.recent_remove)).perform(click())
        assertTrue(books.items.isEmpty())
        onView(withId(R.id.choose_book)).check(matches(isDisplayed()))
        assertTrue(recentBooks().items.isEmpty())
    }

    private fun checkUnavailableBook(file: File, isCopy: Boolean) {
        val books = recentBooks()
        books.opened(book(file.path))
        fun readDialog(): String {
            lateinit var text: String
            onView(withId(android.R.id.message)).inRoot(isDialog()).check { view, error ->
                if (error != null) throw error
                text = (view as TextView).text.toString()
                assertEquals(!isCopy, view.rootView.findViewById<View>(android.R.id.button3)?.isShown == true)
            }
            pressBack()
            return text
        }
        withHistory(books) { _, resources ->
            onView(withText(file.name)).perform(click())
            val text = readDialog()
            if (isCopy) {
                assertTrue(text, text.contains(file.name) && !text.contains(file.parent!!))
                assertTrue(text, text.contains(resources.getString(R.string.recent_copy_unavailable)))
            } else {
                assertTrue(text, text.contains(file.path))
                assertTrue(text, text.contains(resources.getString(R.string.recent_file_unavailable)))
            }
            onView(withId(R.id.recent_more)).perform(click())
            onView(withText(R.string.recent_file_details)).perform(click())
            assertEquals(text, readDialog())
            assertEquals(1, books.items.size)
            removeLastBook(books)
        }
    }
}
