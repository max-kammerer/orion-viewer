package universe.constellation.orion.viewer.test.filemanager

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.filemanager.RecentListAdapter
import universe.constellation.orion.viewer.prefs.GlobalOptions
import universe.constellation.orion.viewer.prefs.RecentBooks
import universe.constellation.orion.viewer.prefs.SettingsTransfer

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
    fun recycledRowsHideUnknownProgressAndDeleteOnlyTheSelectedEntry() {
        prefs.edit().putString("recent_0", "older.pdf").apply()
        val books = RecentBooks(prefs)
        books.opened(book("latest.pdf", 49))
        inst.runOnMainSync {
            val themedContext = ContextThemeWrapper(context, R.style.Theme_Orion_Dark_NoActionBar)
            val parent = FrameLayout(themedContext)
            val adapter = RecentListAdapter(themedContext, books)
            val row = adapter.getView(0, null, parent)
            assertEquals(50, row.findViewById<ProgressBar>(R.id.reading_progress).progress)
            assertEquals(View.VISIBLE, row.findViewById<View>(R.id.continue_reading).visibility)
            adapter.showTrashButton = true
            adapter.getView(1, row, parent)
            assertEquals("older.pdf", row.findViewById<TextView>(R.id.fileName).text)
            assertEquals(View.GONE, row.findViewById<View>(R.id.reading_details).visibility)
            assertEquals(View.GONE, row.findViewById<View>(R.id.continue_reading).visibility)
            row.findViewById<View>(R.id.trash).performClick()
            assertEquals("latest.pdf", adapter.getItem(0)!!.path)
            assertEquals(1, adapter.count)
        }
    }
}
