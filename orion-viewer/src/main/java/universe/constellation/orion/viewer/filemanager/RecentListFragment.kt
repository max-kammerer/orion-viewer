package universe.constellation.orion.viewer.filemanager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.ListView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.cacheContentFolder
import universe.constellation.orion.viewer.prefs.RecentBook
import universe.constellation.orion.viewer.prefs.RecentBooks
import java.io.File

class RecentListFragment : Fragment(R.layout.history_view) {

    private val manager get() = requireActivity() as OrionFileManagerActivityBase
    private val listView get() = requireView() as ListView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        listView.setOnItemClickListener { parent, _, position, _ ->
            val entry = parent.getItemAtPosition(position) as RecentBook
            val file = File(entry.path)
            if (file.exists()) {
                manager.openFile(file)
            } else {
                Toast.makeText(requireContext(), R.string.recent_book_not_found, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        showBooks(manager.globalOptions.recentBooks)
    }

    internal fun showBooks(books: RecentBooks) {
        listView.adapter = RecentListAdapter(requireContext(), books.entries) { anchor, book ->
            showMenu(anchor, book) {
                books.remove(book)
                (listView.adapter as RecentListAdapter).notifyDataSetChanged()
            }
        }
    }

    private fun showMenu(anchor: View, book: RecentBook, remove: () -> Unit) {
        val file = File(book.path)
        val isCopy = file.startsWith(requireContext().cacheContentFolder())
        val popup = PopupMenu(requireContext(), anchor)
        if (!isCopy && file.parentFile != null) {
            popup.menu.add(R.string.recent_show_in_folder).setOnMenuItemClickListener {
                showInFolder(file)
                true
            }
        }
        popup.menu.add(R.string.recent_file_details).setOnMenuItemClickListener {
            showDetails(file, isCopy)
            true
        }
        popup.menu.add(R.string.recent_remove).setOnMenuItemClickListener {
            remove()
            true
        }
        popup.show()
    }

    private fun showInFolder(file: File) {
        val folder = file.parentFile ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            if (withContext(Dispatchers.IO) { folder.isDirectory && folder.canRead() }) {
                manager.showFolder(folder, file)
            } else {
                Toast.makeText(requireContext(), R.string.recent_folder_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showDetails(file: File, isCopy: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch {
            val size = withContext(Dispatchers.IO) {
                if (file.isFile && file.canRead()) file.length() else null
            }
            val location = if (isCopy) "${file.name}\n${getString(R.string.recent_local_copy)}" else file.path
            val status = size?.let { Formatter.formatFileSize(requireContext(), it) }
                ?: getString(R.string.recent_file_unavailable)
            val dialog = AlertDialog.Builder(requireContext())
                .setTitle(R.string.recent_file_details)
                .setMessage("$location\n\n$status")
                .setPositiveButton(R.string.string_close, null)
            if (!isCopy) {
                dialog.setNeutralButton(R.string.recent_copy_path) { _, _ ->
                    val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(file.name, file.path))
                }
            }
            dialog.show()
        }
    }
}
