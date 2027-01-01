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
import androidx.lifecycle.Lifecycle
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
    private val prefs = context.getSharedPreferences("recent_books_test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }

    @After
    fun cleanUp() {
        prefs.edit().clear().commit()
    }

    private fun book(path: String, page: Int = 0, count: Int = 100) = LastPageInfo().apply {
        openingFileName = path
        pageNumber = page
        totalPages = count
    }

    @Test
    fun legacyPathsAndUnreadableDetailsStillOpen() {
        val path = "/books/test.pdf"
        prefs.edit().putString("recent_0", path).apply()
        assertNull(RecentBooks(prefs).entries.single().progress)
        prefs.edit().putString("recent_details", "{").apply()
        val books = RecentBooks(prefs)
        assertEquals(path, books.entries.single().path)
        books.opened(book(path, 8))
        assertEquals(9, RecentBooks(prefs).entries.single().progress!!.percent)
        assertEquals(path, prefs.getString("recent_0", null))
        assertFalse(SettingsTransfer.export(prefs, prefs).contains("recent_"))
    }

    @Test
    fun progressFollowsThePathAndSurvivesReopening() {
        val books = RecentBooks(prefs)
        val a = book("/a/book.pdf")
        val b = book("/b/book.pdf", 11)
        books.opened(a)
        val time = books.entries.single().progress!!.openedAt
        books.opened(b)
        a.pageNumber = 24
        a.logicalPageOffset = -4
        a.pagesPerSheet = 2
        books.updatePosition(a)
        val restored = RecentBooks(prefs)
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
        assertEquals(b.openingFileName, RecentBooks(prefs).entries.single().path)
        assertFalse(prefs.contains("recent_1"))
        val details = JSONObject(prefs.getString("recent_details", null)!!)
        assertFalse(details.has(a.openingFileName!!))
        assertTrue(details.has(b.openingFileName!!))
    }

    @Test
    fun evictsOldestAndBoundsProgress() {
        val books = RecentBooks(prefs)
        for (i in 0..GlobalOptions.MAX_RECENT_ENTRIES) books.opened(book("file-$i.pdf", 100, 1))
        val entries = RecentBooks(prefs).entries
        assertEquals(GlobalOptions.MAX_RECENT_ENTRIES, entries.size)
        assertEquals(100, entries.first().progress!!.percent)
        assertFalse(prefs.getString("recent_details", "")!!.contains("file-0.pdf"))
        books.opened(book("unknown.pdf", count = 0))
        assertNull(books.entries.first().progress)
    }

    @Test
    fun recycledRowsHideUnknownProgressAndTargetTheRightBook() {
        prefs.edit().putString("recent_0", "older.pdf").apply()
        val books = RecentBooks(prefs)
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
                onView(withText(R.string.permission_directory_warning)).check(matches(isDisplayed()))
                pressBack()
            }
            check(scenario, resources)
        }
    }

    @Test
    fun longPressOpensMenuForThePressedBook() {
        val books = RecentBooks(prefs)
        books.opened(book("/books/older.pdf"))
        books.opened(book("/books/latest.pdf"))
        withHistory(books) { _, _ ->
            onView(withText("older.pdf")).perform(longClick())
            onView(withText(R.string.recent_remove)).perform(click())
            assertEquals(listOf("/books/latest.pdf"), RecentBooks(prefs).entries.map { it.path })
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

    private fun checkUnavailableBook(file: File, isCopy: Boolean) {
        val books = RecentBooks(prefs)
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
        withHistory(books) { scenario, resources ->
            // A pause during startup must not replace the history bound to this fragment.
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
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
            assertEquals(1, books.entries.size)
            onView(withId(R.id.recent_more)).perform(click())
            onView(withText(R.string.recent_remove)).perform(click())
            onView(withId(R.id.recent_more)).check(doesNotExist())
            assertTrue(RecentBooks(prefs).entries.isEmpty())
        }
    }
}
