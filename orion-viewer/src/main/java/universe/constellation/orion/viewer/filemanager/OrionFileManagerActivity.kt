package universe.constellation.orion.viewer.filemanager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.viewpager.widget.ViewPager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.cacheContentFolder
import universe.constellation.orion.viewer.log
import java.io.File

open class OrionFileManagerActivity : OrionFileManagerActivityBase(
    true,
    FileChooserAdapter.DEFAULT_FILTER,
    true
) {
    companion object {
        const val OPEN_RECENTS_TAB = "OPEN_RECENTS_FILE"
        const val LAST_OPENED_DIRECTORY = "LAST_OPENED_DIR"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.title = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        log("OrionFileManager: On new intent $intent")

        if (intent.getBooleanExtra(OPEN_RECENTS_TAB, false)) {
            findViewById<ViewPager>(R.id.viewpager).setCurrentItem(1, false)
            return
        }

        val dontStartRecent = intent.getBooleanExtra(DONT_OPEN_RECENT_FILE, false)
        if (!dontStartRecent && globalOptions.isOpenRecentBook) {
            globalOptions.recentBooks.entries.firstOrNull()?.let { entry ->
                val book = File(entry.path)
                if (book.exists()) {
                    log("Opening recent book $book")
                    super.openFile(book)
                }
            }
        }
    }

    override fun openFile(file: File) {
        lifecycleScope.launch {
            // The viewer handles permissions and read failures for files that are still present.
            if (withContext(Dispatchers.IO) { file.isFile }) {
                super.openFile(file)
            } else {
                showDetailsDialog(file, FileStatus.Unavailable)
            }
        }
    }

    internal fun showFileDetails(file: File) {
        lifecycleScope.launch {
            showDetailsDialog(file, file.status())
        }
    }

    private sealed interface FileStatus {
        data class Readable(val size: Long) : FileStatus
        data object Unavailable : FileStatus
        data object AccessDenied : FileStatus
    }

    private suspend fun File.status(): FileStatus = withContext(Dispatchers.IO) {
        when {
            !isFile -> FileStatus.Unavailable
            !canRead() -> FileStatus.AccessDenied
            else -> FileStatus.Readable(length())
        }
    }

    private fun showDetailsDialog(file: File, status: FileStatus) {
        val isCopy = file.startsWith(cacheContentFolder())
        val location = when {
            !isCopy -> file.path
            status !is FileStatus.Readable -> file.name
            else -> "${file.name}\n${getString(R.string.recent_local_copy)}"
        }
        val description = when {
            status is FileStatus.Readable -> Formatter.formatFileSize(this, status.size)
            isCopy -> getString(R.string.recent_copy_unavailable)
            status == FileStatus.AccessDenied -> getString(R.string.recent_file_access_denied)
            else -> getString(R.string.recent_file_unavailable)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.recent_file_details)
            .setMessage("$location\n\n$description")
            .setPositiveButton(R.string.string_close, null)
        if (!isCopy) {
            dialog.setNeutralButton(R.string.recent_copy_path) { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(file.name, file.path))
            }
        }
        dialog.show()
    }
}
