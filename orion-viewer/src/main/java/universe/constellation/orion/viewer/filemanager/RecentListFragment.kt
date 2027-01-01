package universe.constellation.orion.viewer.filemanager

import android.os.Bundle
import android.view.View
import android.view.ViewStub
import android.widget.ListView
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import universe.constellation.orion.viewer.Permissions.hasReadStoragePermission
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.cacheContentFolder
import universe.constellation.orion.viewer.prefs.RecentBook
import universe.constellation.orion.viewer.prefs.RecentBooks
import java.io.File

class RecentListFragment : Fragment(R.layout.history_view) {

    private val manager get() = requireActivity() as OrionFileManagerActivity
    private val listView get() = requireView().findViewById<ListView>(R.id.list)
    private lateinit var source: RecentBooks
    private var historyJob: Job? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<ViewStub>(R.id.history_empty).setOnInflateListener { _, empty ->
            empty.findViewById<View>(R.id.choose_book).setOnClickListener {
                manager.chooseDocument(useSystemPicker = !hasReadStoragePermission(manager))
            }
        }
        showBooks(manager.globalOptions.recentBooks)
        manager.controls.history.observe(viewLifecycleOwner) { render() }
        listView.setOnItemClickListener { parent, _, position, _ ->
            val entry = parent.getItemAtPosition(position) as RecentBook
            manager.openFile(File(entry.path))
        }
        listView.setOnItemLongClickListener { _, row, _, _ ->
            row.findViewById<View>(R.id.recent_more).performClick()
        }
    }

    internal fun showBooks(books: RecentBooks) {
        historyJob?.cancel()
        source = books
        historyJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                books.entries.filterNotNull().collect { render() }
            }
        }
    }

    private fun render() {
        val books = source.entries.value ?: return
        val state = manager.controls.history.value!!
        val entries = state.history(books)
        state.showCount(requireView(), getString(R.string.file_manager_history), entries.size)
        val showEmpty = state.query == null && entries.isEmpty()
        requireView().findViewById<View>(R.id.history_empty).isVisible = showEmpty
        listView.isVisible = !showEmpty
        listView.adapter = RecentListAdapter(requireContext(), entries, manager.fileIcons) { anchor, book ->
            showMenu(anchor, book) { source.remove(book) }
        }.apply {
            showContinue = state.query == null && state.field == SortField.OPENED && state.descending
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
            manager.showFileDetails(file)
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
}
