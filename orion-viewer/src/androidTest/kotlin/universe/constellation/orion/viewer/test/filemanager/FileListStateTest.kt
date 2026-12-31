package universe.constellation.orion.viewer.test.filemanager

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import universe.constellation.orion.viewer.PageNumbering
import universe.constellation.orion.viewer.filemanager.FileChooserAdapter
import universe.constellation.orion.viewer.filemanager.FileIcons
import universe.constellation.orion.viewer.filemanager.FileListState
import universe.constellation.orion.viewer.filemanager.FileTab
import universe.constellation.orion.viewer.filemanager.SortField
import universe.constellation.orion.viewer.prefs.ReadingProgress
import universe.constellation.orion.viewer.prefs.RecentBook
import java.io.File

class FileListStateTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun historySortingPreservesLastOpenedBookAndKeepsUnknownProgressLast() {
        val a = RecentBook("/docs/Zebra.pdf", ReadingProgress(100, 1, 10, PageNumbering()))
        val b = RecentBook("/zebra/Alice.djvu")
        val c = RecentBook("/books/Book.PDF", ReadingProgress(100, 7, 10, PageNumbering()))
        val recent = listOf(a, b, c)
        fun display(field: SortField, descending: Boolean, query: String? = null) =
            FileListState(field, descending, query).history(recent)

        assertEquals(listOf(c, b, a), display(SortField.OPENED, false))
        assertEquals(listOf(b, c, a), display(SortField.NAME, false))
        assertEquals(listOf(c, a), display(SortField.NAME, false, ".pdf"))
        assertEquals(listOf(a), display(SortField.OPENED, true, "ZEBRA"))
        assertEquals(listOf(c, a, b), display(SortField.PROGRESS, true))
        assertEquals(listOf(a, c, b), display(SortField.PROGRESS, false))
        assertEquals(listOf(a, b, c), display(SortField.OPENED, true))
    }

    @Test
    fun folderSearchUsesCachedNamesAndKeepsDirectoriesFirstInBothDirections() = runBlocking {
        val root = File.createTempFile("file_search", null, app.cacheDir)
        check(root.delete() && root.mkdir())
        try {
            val folder = File(root, "Archive").apply { mkdir() }
            val a = File(root, "Art.pdf").apply { writeText("abcd"); setLastModified(100000) }
            val b = File(root, "Guide.djvu").apply { writeText("a"); setLastModified(200000) }
            val adapter = FileChooserAdapter(app, root, FileChooserAdapter.DEFAULT_FILTER, FileIcons())
            adapter.changeFolderAsync(root)
            fun display(state: FileListState): List<File> {
                adapter.display(state)
                return List(adapter.count) { adapter.getItem(it) }
            }
            assertEquals(listOf(folder, b, a), display(FileListState(SortField.NAME, true)))
            assertEquals(listOf(folder, a, b), display(FileListState(SortField.SIZE)))
            assertEquals(listOf(folder, b, a), display(FileListState(SortField.SIZE, false)))
            assertEquals(listOf(folder, b, a), display(FileListState(SortField.MODIFIED)))
            assertEquals(listOf(folder, b, a), display(FileListState(SortField.FORMAT)))
            File(root, "Archive.pdf").createNewFile()
            assertEquals(listOf(folder, a), display(FileListState(SortField.NAME, query = "AR")))
            assertEquals(emptyList<File>(), display(FileListState(SortField.NAME, query = "missing")))
            assertEquals(listOf(folder, a, b), display(FileListState(SortField.NAME)))
        } finally {
            root.deleteRecursively()
        }
        Unit
    }

    @Test
    fun tabsRestoreIndependentSortOptionsAndRejectInvalidFields() {
        val prefs = app.getSharedPreferences("file_sort_test", Context.MODE_PRIVATE)
        try {
            prefs.edit().clear().putString("FOLDER_SORT", "SIZE").putBoolean("FOLDER_SORT_DESC", false)
                .putString("HISTORY_SORT", "NAME").putBoolean("HISTORY_SORT_DESC", true).apply()
            assertEquals(FileListState(SortField.SIZE, false), FileTab.FOLDERS.restore(prefs))
            assertEquals(FileListState(SortField.NAME, true), FileTab.HISTORY.restore(prefs))
            prefs.edit().putString("HISTORY_SORT", "SIZE").apply()
            assertEquals(FileListState(SortField.OPENED), FileTab.HISTORY.restore(prefs))
        } finally {
            prefs.edit().clear().apply()
        }
    }
}
