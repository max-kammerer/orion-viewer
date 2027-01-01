/*
 * Orion Viewer - pdf, djvu, xps and cbz file viewer for android devices
 *
 * Copyright (C) 2011-2017 Michael Bogdanov & Co
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package universe.constellation.orion.viewer.filemanager

import android.content.Context
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.formats.FileFormats.Companion.isArchiveFileExt
import universe.constellation.orion.viewer.formats.FileFormats.Companion.isSupportedFileExt
import universe.constellation.orion.viewer.prefs.OrionApplication
import universe.constellation.orion.viewer.log
import universe.constellation.orion.viewer.prefs.RecentBook
import java.io.File
import java.io.FilenameFilter
import java.text.NumberFormat
import java.util.Collections
import java.util.Date
import java.util.Locale

internal class FileChooserAdapter(
    private val context: Context,
    startFolder: File,
    private val filter: FilenameFilter,
    private val icons: FileIcons
) : BaseAdapter() {

    private class Entry(val file: File, val size: Long? = null, val modified: Long = 0) {
        val name = file.name
        val format = name.fileExtensionLC
    }

    private val dateFormat = DateFormat.getDateFormat(context)
    private val percentFormat = NumberFormat.getPercentInstance()
    private var state = FileListState(SortField.NAME)
    private var sorted = emptyList<Entry>()
    private var entries = emptyList<Entry>()
    private var history = emptyMap<String, RecentBook>()

    var currentFolder: File = startFolder
        private set

    internal fun updateHistory(books: List<RecentBook>) {
        history = books.associateBy { it.path }
        notifyDataSetChanged()
    }

    private fun FileListState.comparator(): Comparator<Entry> {
        val byName = compareBy<Entry, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        val byField = when (field) {
            SortField.NAME -> byName
            SortField.MODIFIED -> compareBy { entry: Entry -> entry.modified }
            SortField.SIZE -> compareBy { entry: Entry -> entry.size }
            SortField.FORMAT -> compareBy { entry: Entry -> entry.format }
            else -> error("Invalid folder sort: $field")
        }
        val byDirection = if (descending) Collections.reverseOrder(byField) else byField
        return compareBy<Entry> { it.size != null }.then(byDirection).then(byName)
    }

    fun display(options: FileListState) {
        if (state.field != options.field || state.descending != options.descending) {
            sorted = sorted.sortedWith(options.comparator())
        }
        state = options
        val query = options.query
        entries = if (query.isNullOrEmpty()) sorted else sorted.filter { it.name.contains(query, ignoreCase = true) }
        notifyDataSetChanged()
    }

    suspend fun changeFolderAsync(file: File) {
        try {
            // Read file attributes once per listing, never while binding or sorting rows.
            val initial = state
            sorted = withContext(Dispatchers.IO) {
                file.listFiles(filter).orEmpty().map {
                    if (it.isDirectory) Entry(it) else Entry(it, it.length(), it.lastModified())
                }.sortedWith(initial.comparator())
            }
            currentFolder = file
            // The user can change the sort order or search while the folder is loading.
            val latest = state
            state = initial
            display(latest)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log(e)
        }
    }

    override fun getCount() = entries.size
    override fun getItem(position: Int) = entries[position].file
    override fun getItemId(position: Int) = position.toLong()
    fun getPosition(item: File) = entries.indexOfFirst { it.file == item }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView ?: LayoutInflater.from(context).inflate(R.layout.file_entry, parent, false)
        val entry = entries[position]
        val name = entry.file.name
        val directory = entry.size == null
        val progress = if (directory) null else history[entry.file.absolutePath]?.progress
        icons.bind(row.findViewById(R.id.fileImage), name, directory)
        row.findViewById<View>(R.id.folder_chevron).isVisible = directory
        row.findViewById<TextView>(R.id.fileName).apply {
            maxLines = if (directory) 1 else 2
            text = name
        }
        row.findViewById<TextView>(R.id.file_details).apply {
            isVisible = !directory
            if (entry.size != null) {
                val date = when {
                    progress != null && state.field != SortField.MODIFIED -> context.getString(R.string.file_manager_opened, dateFormat.format(Date(progress.openedAt)))
                    entry.modified > 0 -> context.getString(R.string.file_manager_modified, dateFormat.format(Date(entry.modified)))
                    else -> null
                }
                val format = name.fileExtension.uppercase(Locale.ROOT).ifEmpty { null }
                text = listOfNotNull(format, Formatter.formatFileSize(context, entry.size), date).joinToString(" · ")
            }
        }
        row.findViewById<View>(R.id.reading_details).isVisible = progress != null
        if (progress != null) {
            row.findViewById<TextView>(R.id.reading_position).text = context.getString(
                R.string.recent_page_position, progress.pageLabel, progress.lastPageLabel,
                percentFormat.format(progress.percent / 100.0)
            )
            row.findViewById<ProgressBar>(R.id.reading_progress).progress = progress.percent
        }
        return row
    }

    companion object {

        @JvmField
        var DEFAULT_FILTER: FilenameFilter = FilenameFilter { dir, filename ->
            if (File(dir, filename).isDirectory) {
                return@FilenameFilter true
            }
            if (filename.startsWith("._") || filename == ".DS_Store") {
                return@FilenameFilter false
            }

            val extension = filename.fileExtensionLC
            extension.isSupportedFileExt ||
                    extension.isArchiveFileExt && OrionApplication.instance.options.OPEN_ARCHIVES_AS_COMICS.value
        }
    }
}
