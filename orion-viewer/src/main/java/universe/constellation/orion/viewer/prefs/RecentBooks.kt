package universe.constellation.orion.viewer.prefs

import android.content.SharedPreferences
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

/** Keep the original recent_0… paths. The optional snapshot avoids opening books or their XML from the list. */
internal class RecentBooks(private val prefs: SharedPreferences) {
    private val books = mutableListOf<RecentBook>()
    val entries: List<RecentBook> get() = books

    init {
        val details = try {
            JSONObject(prefs.getString(DETAILS, null) ?: "{}")
        } catch (_: JSONException) {
            JSONObject()
        }
        for (i in 0 until GlobalOptions.MAX_RECENT_ENTRIES) {
            val path = prefs.getString(GlobalOptions.RECENT_PREFIX + i, null) ?: break
            val progress = details.optJSONObject(path)?.let {
                val page = it.optInt("page", -1)
                val total = it.optInt("total")
                val openedAt = it.optLong("openedAt")
                if (page !in 0 until total || openedAt <= 0) null
                else ReadingProgress(openedAt, page, total, PageNumbering(it.optInt("offset"), it.optInt("perSheet", 1)))
            }
            books.add(RecentBook(path, progress))
        }
    }

    fun opened(info: LastPageInfo) {
        val path = info.openingFileName ?: return
        books.removeAll { it.path == path }
        books.add(0, RecentBook(path, info.progress(System.currentTimeMillis())))
        if (books.size > GlobalOptions.MAX_RECENT_ENTRIES) books.removeAt(books.lastIndex)
        save()
    }

    fun updatePosition(info: LastPageInfo) {
        val index = books.indexOfFirst { it.path == info.openingFileName }
        if (index < 0) return
        val book = books[index]
        val previous = book.progress ?: return
        val progress = info.progress(previous.openedAt) ?: return
        if (progress == previous) return
        books[index] = book.copy(progress = progress)
        save()
    }

    private fun LastPageInfo.progress(openedAt: Long): ReadingProgress? {
        if (totalPages <= 0) return null
        val page = pageNumber.coerceIn(0, totalPages - 1)
        return ReadingProgress(openedAt, page, totalPages, PageNumbering(logicalPageOffset, pagesPerSheet))
    }

    fun remove(book: RecentBook) {
        books.remove(book)
        save()
    }

    private fun save() {
        val editor = prefs.edit()
        val details = JSONObject()
        books.forEachIndexed { index, book ->
            editor.putString(GlobalOptions.RECENT_PREFIX + index, book.path)
            book.progress?.let {
                details.put(book.path, JSONObject()
                    .put("openedAt", it.openedAt)
                    .put("page", it.page)
                    .put("total", it.total)
                    .put("offset", it.numbering.offset)
                    .put("perSheet", it.numbering.pagesPerSheet))
            }
        }
        editor.remove(GlobalOptions.RECENT_PREFIX + books.size)
        editor.putString(DETAILS, details.toString()).apply()
    }

    private companion object {
        const val DETAILS = GlobalOptions.RECENT_PREFIX + "details"
    }
}
