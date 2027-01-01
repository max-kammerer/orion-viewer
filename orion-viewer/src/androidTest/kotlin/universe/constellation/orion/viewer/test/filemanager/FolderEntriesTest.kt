package universe.constellation.orion.viewer.test.filemanager

import android.graphics.drawable.BitmapDrawable
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.ImageView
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
import universe.constellation.orion.viewer.filemanager.FileIcons
import universe.constellation.orion.viewer.filemanager.RecentListAdapter
import universe.constellation.orion.viewer.filemanager.getIconByNameExtension
import universe.constellation.orion.viewer.prefs.ReadingProgress
import universe.constellation.orion.viewer.prefs.RecentBook
import java.io.File

class FolderEntriesTest {
    @Test
    fun fileIconsDistinguishBooksComicsAndImages() {
        assertEquals(R.drawable.file_djvu, getIconByNameExtension("Alice.DJV"))
        assertEquals(R.drawable.file_xml, getIconByNameExtension("Bookmarks.XML"))
        assertEquals(R.drawable.file_pdf, getIconByNameExtension("book.v2.PDF"))
        assertEquals(R.drawable.file_markdown, getIconByNameExtension("notes.markdown"))
        assertEquals(R.drawable.file_xps, getIconByNameExtension("book.oxps"))
        assertEquals(R.drawable.file_image, getIconByNameExtension("scan.TIFF"))
        for (ext in listOf("cbz", "cbr", "cb7", "cbt", "zip", "rar")) {
            assertEquals(R.drawable.file_comic, getIconByNameExtension("comic.$ext"))
        }
        assertEquals(R.drawable.folder_document, getIconByNameExtension("unknown"))
    }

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
                val icons = FileIcons()
                val adapter = FileChooserAdapter(context, root, FileChooserAdapter.DEFAULT_FILTER, icons)
                adapter.changeFolderAsync(root)
                assertEquals(3, adapter.count)
                assertEquals(folder, adapter.getItem(0))
                assertEquals(1, adapter.getPosition(book))
                assertEquals(other, adapter.getItem(2))
                adapter.updateHistory(listOf(RecentBook(book.path, reading), RecentBook(File(folder, other.name).path, reading)))
                val row = adapter.getView(1, null, list)
                val icon = row.findViewById<ImageView>(R.id.fileImage)
                fun bitmap() = (icon.drawable as BitmapDrawable).bitmap
                val djvu = bitmap()
                val history = RecentListAdapter(context, listOf(RecentBook(book.path)), icons) { _, _ -> }
                val recentIcon = history.getView(0, null, list).findViewById<ImageView>(R.id.fileImage)
                assertNotSame(icon.drawable, recentIcon.drawable)
                assertSame(djvu, (recentIcon.drawable as BitmapDrawable).bitmap)
                val details = row.findViewById<TextView>(R.id.file_details)
                val progress = row.findViewById<View>(R.id.reading_details)
                assertTrue(details.text.startsWith("DJVU"))
                assertEquals(View.VISIBLE, progress.visibility)
                assertEquals(50, row.findViewById<ProgressBar>(R.id.reading_progress).progress)
                adapter.getView(2, row, list)
                val pdf = bitmap()
                assertNotSame(djvu, pdf)
                assertTrue(details.text.startsWith("PDF"))
                assertEquals(View.GONE, progress.visibility)
                adapter.getView(0, row, list)
                assertNotSame(pdf, bitmap())
                assertEquals(View.GONE, details.visibility)
                assertEquals(View.VISIBLE, row.findViewById<View>(R.id.folder_chevron).visibility)
                adapter.updateHistory(emptyList())
                adapter.getView(1, row, list)
                assertSame(djvu, bitmap())
                assertEquals(View.GONE, progress.visibility)
                assertEquals(View.VISIBLE, details.visibility)
                assertEquals(View.GONE, row.findViewById<View>(R.id.folder_chevron).visibility)
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
