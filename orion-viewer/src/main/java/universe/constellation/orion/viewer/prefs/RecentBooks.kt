package universe.constellation.orion.viewer.prefs

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONException
import org.json.JSONObject
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.PageNumbering

internal data class RecentBook(val path: String, val progress: ReadingProgress? = null) {
    val name get() = path.substringAfterLast('/')
    override fun toString() = name
}

internal data class ReadingProgress(
    val openedAt: Long,
    val page: Int,
    val total: Int,
    val numbering: PageNumbering
) {
    val percent get() = ((page + 1L) * 100 / total).toInt()
    val pageLabel get() = numbering.sheetLabel(page)
    val lastPageLabel get() = numbering.label(numbering.lastOn(total - 1))
}

/**
 * Keep the original recent_0… paths in opening order. Progress is stored separately by path
 * so pausing the reader only encodes the current book, even with a long history.
 */
internal class RecentBooks(
    private val history: SharedPreferences,
    private val options: SharedPreferences
) {
    private val books = mutableListOf<RecentBook>()
    val entries: List<RecentBook> get() = books
    private val limit: Int
        get() = options.getString(GlobalOptions.HISTORY_LIMIT, null)?.toIntOrNull()
            ?.takeIf { it in 1..GlobalOptions.MAX_RECENT_ENTRIES } ?: GlobalOptions.DEFAULT_HISTORY_LIMIT

    init {
        if (options.contains(GlobalOptions.RECENT_PREFIX + 0) || options.contains(DETAILS)) {
            migrateLegacyHistory()
        }
        for (i in 0 until GlobalOptions.MAX_RECENT_ENTRIES) {
            val path = history.getString(GlobalOptions.RECENT_PREFIX + i, null) ?: break
            books.add(RecentBook(path, history.getString(PROGRESS + path, null)?.let(::decode)))
        }
        applyLimit()
    }

    private fun migrateLegacyHistory() {
        // If the process stopped between the two writes, never restore stale or removed books.
        if (!history.contains(MIGRATED)) {
            val details = try {
                JSONObject(options.getString(DETAILS, null) ?: "{}")
            } catch (_: JSONException) {
                JSONObject()
            }
            val editor = history.edit()
            for (i in 0 until GlobalOptions.MAX_RECENT_ENTRIES) {
                val key = GlobalOptions.RECENT_PREFIX + i
                val path = options.getString(key, null) ?: break
                editor.putString(key, path)
                details.optJSONObject(path)?.let {
                    val snapshot = progress(it.optLong("openedAt"), it.optInt("page", -1),
                        it.optInt("total"), it.optInt("offset"), it.optInt("perSheet", 1))
                    editor.putProgress(RecentBook(path, snapshot))
                }
            }
            if (!editor.putBoolean(MIGRATED, true).commit()) return
        }
        options.edit {
            options.all.keys.filter { it.startsWith(GlobalOptions.RECENT_PREFIX) }.forEach { remove(it) }
        }
    }

    private fun progress(openedAt: Long, page: Int, total: Int, offset: Int, perSheet: Int): ReadingProgress? {
        if (page !in 0 until total || openedAt <= 0) return null
        return ReadingProgress(openedAt, page, total, PageNumbering(offset, perSheet))
    }

    private fun decode(value: String): ReadingProgress? {
        val fields = value.split(',')
        if (fields.size != 5) return null
        return progress(fields[0].toLongOrNull() ?: return null, fields[1].toIntOrNull() ?: return null,
            fields[2].toIntOrNull() ?: return null, fields[3].toIntOrNull() ?: return null,
            fields[4].toIntOrNull() ?: return null)
    }

    private fun SharedPreferences.Editor.putProgress(book: RecentBook) {
        val value = book.progress?.run { "$openedAt,$page,$total,${numbering.offset},${numbering.pagesPerSheet}" }
        putString(PROGRESS + book.path, value)
    }

    fun applyLimit() {
        val keep = limit
        if (books.size > keep) history.edit { trim(keep) }
    }

    private fun SharedPreferences.Editor.trim(keep: Int) {
        while (books.size > keep) {
            remove(GlobalOptions.RECENT_PREFIX + books.lastIndex)
            remove(PROGRESS + books.removeAt(books.lastIndex).path)
        }
    }

    fun opened(info: LastPageInfo) {
        val path = info.openingFileName ?: return
        val index = books.indexOfFirst { it.path == path }
        if (index >= 0) books.removeAt(index)
        books.add(0, RecentBook(path, info.progress(System.currentTimeMillis())))
        history.edit {
            trim(limit)
            val lastChanged = if (index < 0) books.lastIndex else minOf(index, books.lastIndex)
            for (i in 0..lastChanged) putString(GlobalOptions.RECENT_PREFIX + i, books[i].path)
            putProgress(books.first())
        }
    }

    fun updatePosition(info: LastPageInfo) {
        val index = books.indexOfFirst { it.path == info.openingFileName }
        if (index < 0) return
        val book = books[index]
        val previous = book.progress ?: return
        val progress = info.progress(previous.openedAt) ?: return
        if (progress == previous) return
        books[index] = book.copy(progress = progress)
        history.edit { putProgress(books[index]) }
    }

    private fun LastPageInfo.progress(openedAt: Long): ReadingProgress? {
        if (totalPages <= 0) return null
        val page = pageNumber.coerceIn(0, totalPages - 1)
        return ReadingProgress(openedAt, page, totalPages, PageNumbering(logicalPageOffset, pagesPerSheet))
    }

    fun remove(book: RecentBook) {
        val index = books.indexOf(book)
        if (index < 0) return
        books.removeAt(index)
        history.edit {
            remove(PROGRESS + book.path)
            for (i in index..books.lastIndex) putString(GlobalOptions.RECENT_PREFIX + i, books[i].path)
            remove(GlobalOptions.RECENT_PREFIX + books.size)
        }
    }

    private companion object {
        const val PROGRESS = GlobalOptions.RECENT_PREFIX + "progress_"
        const val MIGRATED = "migrated"
        const val DETAILS = GlobalOptions.RECENT_PREFIX + "details"
    }
}
