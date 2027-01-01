package universe.constellation.orion.viewer.filemanager

import android.content.SharedPreferences
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.RecentBook

internal enum class SortField(val label: Int, val ascending: Int, val descending: Int, val defaultDescending: Boolean = false) {
    NAME(R.string.file_sort_name, R.string.file_sort_az, R.string.file_sort_za),
    MODIFIED(R.string.file_sort_modified, R.string.file_sort_oldest, R.string.file_sort_newest, true),
    SIZE(R.string.file_sort_size, R.string.file_sort_small, R.string.file_sort_large, true),
    FORMAT(R.string.file_sort_format, R.string.file_sort_az, R.string.file_sort_za),
    OPENED(R.string.file_sort_opened, R.string.file_sort_oldest, R.string.file_sort_newest, true),
    PROGRESS(R.string.file_sort_progress, R.string.file_sort_less, R.string.file_sort_more, true)
}

internal enum class FileTab(val key: String, val hint: Int, vararg val fields: SortField) {
    FOLDERS("FOLDER_SORT", R.string.file_search_folder, SortField.NAME, SortField.MODIFIED, SortField.SIZE, SortField.FORMAT),
    HISTORY("HISTORY_SORT", R.string.file_search_history, SortField.OPENED, SortField.NAME, SortField.PROGRESS);

    fun restore(prefs: SharedPreferences): FileListState {
        val saved = prefs.getString(key, null)
        val field = fields.firstOrNull { it.name == saved } ?: return FileListState(fields.first())
        return FileListState(field, prefs.getBoolean(key + "_DESC", field.defaultDescending))
    }
}

internal data class FileListState(
    val field: SortField,
    val descending: Boolean = field.defaultDescending,
    val query: String? = null
) {
    fun showCount(view: View, location: String, count: Int) {
        view.findViewById<TextView>(R.id.file_search_status).apply {
            isVisible = query != null
            if (isVisible) text = context.getString(R.string.file_search_count, location, count)
        }
    }

    fun history(books: List<RecentBook>): List<RecentBook> {
        val matches = if (query.isNullOrEmpty()) books else books.filter { it.name.contains(query, ignoreCase = true) }
        // The stored order also handles legacy books without a timestamp and ties in openedAt.
        return when (field) {
            SortField.OPENED -> if (descending) matches else matches.asReversed()
            SortField.NAME -> matches.sortedWith(
                if (descending) compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.name }
                else compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            )
            SortField.PROGRESS -> matches.sortedBy {
                val percent = it.progress?.percent
                if (percent == null) Int.MAX_VALUE else if (descending) -percent else percent
            }
            else -> error("Invalid history sort: $field")
        }
    }
}
