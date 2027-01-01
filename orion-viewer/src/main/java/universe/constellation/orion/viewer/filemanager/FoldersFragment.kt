package universe.constellation.orion.viewer.filemanager

import android.graphics.Typeface
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.MenuCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import universe.constellation.orion.viewer.getVectorDrawable
import universe.constellation.orion.viewer.Permissions
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.analytics.PERMISSION_FROM_FOLDER
import java.io.File

class FoldersFragment : Fragment(R.layout.folder_view) {

    private fun getStartFolder(storages: List<Storage>): File {
        val lastOpenedDir =
            (activity as OrionFileManagerActivityBase).globalOptions.lastOpenedDirectory

        if (!lastOpenedDir.isNullOrEmpty() && File(lastOpenedDir).exists()) {
            return File(lastOpenedDir)
        }

        val startFolder = (storages.flatMap { it.folders + it }
            .map { it.file } + File("/system/media/sdcard/")).firstOrNull { it.exists() }

        if (startFolder != null) {
            return startFolder
        }

        return Environment.getRootDirectory()
    }

    private val manager get() = requireActivity() as OrionFileManagerActivityBase
    private lateinit var storages: List<Storage>
    private lateinit var listView: ListView

    private lateinit var adapter: FileChooserAdapter

    private lateinit var progressBar: ProgressBar

    private var refreshJob: Job? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        listView = view.findViewById(R.id.folderList)
        progressBar = view.findViewById(R.id.folder_loading_progress)

        val scroll = view.findViewById<HorizontalScrollView>(R.id.path_scroll)
        scroll.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) scroll.scrollTo(scroll.getChildAt(0).width, 0)
        }

        listView.onItemClickListener =
            AdapterView.OnItemClickListener { parent, _, position, _ ->
                val file = parent.getItemAtPosition(position) as File
                if (file.isDirectory) {
                    changeFolder(file)
                } else {
                    if (manager.showRecentsAndSavePath) {
                        val absolutePath = file.parentFile?.absolutePath
                        manager.prefs!!.edit().putString(OrionFileManagerActivity.LAST_OPENED_DIRECTORY, absolutePath)
                            .apply()
                    }
                    manager.openFile(file)
                }
            }
        storages = requireContext().describeStorages()
        val startFolder = savedInstanceState?.getString(FOLDER)?.let(::File) ?: getStartFolder(storages)
        adapter = FileChooserAdapter(manager, startFolder, manager.fileNameFilter, manager.fileIcons)
        listView.adapter = adapter
        if (manager.showRecentsAndSavePath) {
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    manager.globalOptions.recentBooks.entries.filterNotNull().collect { adapter.updateHistory(it) }
                }
            }
        }
        view.findViewById<View>(R.id.folder_up).setOnClickListener {
            adapter.currentFolder.parentFile?.let { changeFolder(it) }
        }
        view.findViewById<View>(R.id.folder_places).setOnClickListener { showPlaces(it) }
        manager.controls.folders.observe(viewLifecycleOwner) { state ->
            adapter.display(state)
            view.findViewById<View>(R.id.folder_navigation).isVisible = state.query == null
            showCount()
            listView.setSelection(0)
        }
        showPath(startFolder)
        loadFolder(startFolder)

        val grant = requireView().findViewById<Button>(R.id.file_manager_grant)
        grant.setOnClickListener {
            manager.requestPermissions(PERMISSION_FROM_FOLDER)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::adapter.isInitialized) outState.putString(FOLDER, adapter.currentFolder.path)
    }

    private fun showPlaces(anchor: View) {
        val popup = PopupMenu(requireContext(), anchor, Gravity.END, 0, R.style.FileManagerPopup)
        popup.setForceShowIcon(true)
        MenuCompat.setGroupDividerEnabled(popup.menu, true)
        val locations = requireContext().describeStorages()
        val shortcuts = locations.flatMap { it.folders }.filter { it.file.isDirectory }
        for (place in shortcuts + locations) {
            val storage = place is Storage
            popup.menu.add(if (storage) 2 else 1, 0, 0, place.description).apply {
                setIcon(manager.getVectorDrawable(place.icon))
                if (place.file == adapter.currentFolder) {
                    isCheckable = true
                    isChecked = true
                }
                setOnMenuItemClickListener {
                    manager.analytics.action("folderNavButton")
                    changeFolder(place.file)
                    true
                }
            }
        }
        popup.show()
    }

    private fun showPath(folder: File) {
        val path = requireView().findViewById<LinearLayout>(R.id.path)
        path.removeAllViews()
        val storage = storages.firstOrNull { folder.startsWith(it.file) }
        val parents = generateSequence(folder) { if (it == storage?.file) null else it.parentFile }
        for (dir in parents.toList().asReversed()) {
            val crumb = layoutInflater.inflate(R.layout.folder_shortcut, path, false) as TextView
            val label = if (dir == storage?.file) storage.description else dir.name.ifEmpty { "/" }
            if (dir == folder) {
                crumb.text = label
                crumb.setTypeface(crumb.typeface, Typeface.BOLD)
                crumb.isClickable = false
                crumb.isFocusable = false
                ViewCompat.setBackground(crumb, null)
            } else {
                crumb.text = "$label  ›"
                crumb.setOnClickListener { changeFolder(dir) }
            }
            path.addView(crumb)
        }
        val scroll = requireView().findViewById<HorizontalScrollView>(R.id.path_scroll)
        scroll.post { scroll.scrollTo(path.width, 0) }
        requireView().findViewById<View>(R.id.folder_up).isEnabled = folder.parentFile != null
    }

    private fun showCount() {
        val folder = adapter.currentFolder
        manager.controls.folders.value!!.showCount(requireView(), folder.name.ifEmpty { "/" }, adapter.count)
    }

    internal fun refreshFolder() {
        loadFolder(adapter.currentFolder)
    }

    internal fun changeFolder(file: File, scrollTo: File? = null) {
        manager.controls.closeSearch()
        loadFolder(file, scrollTo)
    }

    private fun loadFolder(file: File, scrollTo: File? = null) {
        refreshJob?.cancel()
        refreshJob = viewLifecycleOwner.lifecycleScope.launch {
            val enableProgress = launch {
                delay(75)
                progressBar.visibility = View.VISIBLE
            }
            adapter.changeFolderAsync(file)
            showPath(adapter.currentFolder)
            showCount()
            if (scrollTo != null) {
                val position = adapter.getPosition(scrollTo)
                if (position >= 0) listView.setSelection(position)
            }
            enableProgress.cancel()
            progressBar.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        view?.findViewById<TextView>(R.id.file_manager_grant)?.visibility =
            if (Permissions.hasReadStoragePermission(requireActivity())) View.GONE else View.VISIBLE
    }

    private companion object {
        const val FOLDER = "current_folder"
    }
}
