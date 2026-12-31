package universe.constellation.orion.viewer.filemanager

import android.graphics.Typeface
import android.os.Bundle
import android.os.Environment
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.widget.AdapterView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

    private lateinit var listView: ListView

    private lateinit var adapter: FileChooserAdapter

    private lateinit var progressBar: ProgressBar

    private var refreshJob: Job? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        listView = view.findViewById(R.id.folderList)
        progressBar = view.findViewById(R.id.folder_loading_progress)

        val myActivity = requireActivity() as OrionFileManagerActivityBase

        listView.onItemClickListener =
            AdapterView.OnItemClickListener { parent, _, position, _ ->
                val file = parent.getItemAtPosition(position) as File
                if (file.isDirectory) {
                    changeFolder(file)
                } else {
                    if (myActivity.showRecentsAndSavePath) {
                        val absolutePath = file.parentFile?.absolutePath
                        myActivity.prefs!!.edit().putString(OrionFileManagerActivity.LAST_OPENED_DIRECTORY, absolutePath)
                            .apply()
                    }
                    myActivity.openFile(file)
                }
            }
        val storages = requireContext().describeStorages()
        val startFolder = getStartFolder(storages)
        adapter = FileChooserAdapter(myActivity, startFolder, myActivity.fileNameFilter, myActivity.fileIcons)
        listView.adapter = adapter
        view.findViewById<View>(R.id.folder_up).setOnClickListener {
            adapter.currentFolder.parentFile?.let { changeFolder(it) }
        }
        showPath(startFolder)
        changeFolder(startFolder)

        val panel = view.findViewById<LinearLayout>(R.id.file_manager_goto_panel)
        storages.flatMap { it.folders + it }.map {
            setupGotoButtonIfExists(panel, it)
        }

        val grant = requireView().findViewById<Button>(R.id.file_manager_grant)
        grant.setOnClickListener {
            myActivity.requestPermissions(PERMISSION_FROM_FOLDER)
        }
    }

    private fun setupGotoButtonIfExists(panel: LinearLayout, folder: Folder) {
        if (folder.file.exists()) {
            val goto = layoutInflater.inflate(R.layout.folder_shortcut, panel, false) as AppCompatButton
            goto.text = folder.description
            goto.setOnClickListener {
                (requireActivity() as? OrionFileManagerActivityBase)?.analytics?.action("folderNavButton")
                changeFolder(folder.file)
            }
            panel.addView(goto)
        }
    }

    private fun showPath(folder: File) {
        val path = SpannableString(folder.absolutePath)
        if (folder.name.isNotEmpty()) {
            path.setSpan(StyleSpan(Typeface.BOLD), path.length - folder.name.length, path.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        requireView().findViewById<TextView>(R.id.path).text = path
        requireView().findViewById<View>(R.id.folder_up).isEnabled = folder.parentFile != null
    }

    internal fun refreshFolder() {
        changeFolder(adapter.currentFolder)
    }

    internal fun refreshHistory() {
        val manager = activity as? OrionFileManagerActivity ?: return
        if (view != null) adapter.updateHistory(manager.globalOptions.recentBooks.entries)
    }

    internal fun changeFolder(file: File, scrollTo: File? = null) {
        refreshJob?.cancel()
        refreshJob = viewLifecycleOwner.lifecycleScope.launch {
            val enableProgress = launch {
                delay(75)
                progressBar.visibility = View.VISIBLE
            }
            adapter.changeFolderAsync(file)
            showPath(adapter.currentFolder)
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
        refreshHistory()
        if (activity !is OrionFileManagerActivity) {
            view?.findViewById<TextView>(R.id.file_manager_tip)?.visibility = View.GONE
        }
        view?.findViewById<TextView>(R.id.file_manager_grant)?.visibility =
            if (Permissions.hasReadStoragePermission(requireActivity())) View.GONE else View.VISIBLE
    }
}
