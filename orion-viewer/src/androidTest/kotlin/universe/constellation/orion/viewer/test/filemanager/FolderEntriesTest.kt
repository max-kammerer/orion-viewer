package universe.constellation.orion.viewer.test.filemanager

import android.view.ContextThemeWrapper
import android.view.View
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import universe.constellation.orion.viewer.PageNumbering
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.filemanager.FileChooserAdapter
import universe.constellation.orion.viewer.prefs.ReadingProgress
import universe.constellation.orion.viewer.prefs.RecentBook
import java.io.File

class FolderEntriesTest {
    @Test
    fun recycledRowsKeepProgressOnlyForTheMatchingPath() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File.createTempFile("folders", null, app.cacheDir)
        check(root.delete() && root.mkdir())
        try {
            val folder = File(root, "Books").apply { mkdir() }
            val book = File(root, "Alice.djvu").apply { writeText("test") }
            File(root, "Notes.txt").createNewFile()
            val other = File(root, "Guide.pdf").apply { createNewFile() }
            val reading = ReadingProgress(1000L, 4, 10, PageNumbering())
            withContext(Dispatchers.Main) {
                val context = ContextThemeWrapper(app, R.style.Theme_Orion_Paper)
                val list = ListView(context)
                val adapter = FileChooserAdapter(context, root, FileChooserAdapter.DEFAULT_FILTER)
                adapter.changeFolderAsync(root)
                assertEquals(3, adapter.count)
                assertEquals(folder, adapter.getItem(0))
                assertEquals(1, adapter.getPosition(book))
                assertEquals(other, adapter.getItem(2))
                adapter.updateHistory(listOf(RecentBook(book.path, reading), RecentBook(File(folder, other.name).path, reading)))
                val row = adapter.getView(1, null, list)
                val details = row.findViewById<TextView>(R.id.file_details)
                val progress = row.findViewById<View>(R.id.reading_details)
                assertTrue(details.text.startsWith("DJVU"))
                assertEquals(View.VISIBLE, progress.visibility)
                assertEquals(50, row.findViewById<ProgressBar>(R.id.reading_progress).progress)
                adapter.getView(2, row, list)
                assertTrue(details.text.startsWith("PDF"))
                assertEquals(View.GONE, progress.visibility)
                adapter.getView(0, row, list)
                assertEquals(View.GONE, details.visibility)
                assertEquals(View.VISIBLE, row.findViewById<View>(R.id.folder_chevron).visibility)
                adapter.updateHistory(emptyList())
                adapter.getView(1, row, list)
                assertEquals(View.GONE, progress.visibility)
                assertEquals(View.VISIBLE, details.visibility)
                assertEquals(View.GONE, row.findViewById<View>(R.id.folder_chevron).visibility)
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
