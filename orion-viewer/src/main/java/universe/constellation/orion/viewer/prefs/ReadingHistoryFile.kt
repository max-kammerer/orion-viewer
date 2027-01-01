package universe.constellation.orion.viewer.prefs

import android.content.SharedPreferences
import android.util.JsonReader
import android.util.JsonWriter
import androidx.core.content.edit
import androidx.core.util.AtomicFile
import org.json.JSONException
import org.json.JSONObject
import universe.constellation.orion.viewer.PageNumbering
import universe.constellation.orion.viewer.log
import java.io.File
import java.io.FileNotFoundException

/** Called only by the history worker, including the first access to Context.filesDir. */
internal class ReadingHistoryFile(
    private val options: SharedPreferences,
    file: () -> File
) {
    private val history by lazy { AtomicFile(file()) }

    fun load(limit: Int): List<RecentBook> {
        try {
            val existing = read()
            val legacy = options.contains("recent_0") || options.contains("recent_details")
            val books = existing ?: if (legacy) readLegacy() else return emptyList()
            val kept = books.take(limit)
            if ((existing == null || kept.size < books.size) && !save(kept)) return kept

            // A completed file (even []) wins after an interrupted migration. AtomicFile
            // can log a failed rename without throwing, so verify before removing the source.
            if (legacy && (existing != null || read() == kept)) {
                options.edit {
                    options.all.keys.filter { it.startsWith(GlobalOptions.RECENT_PREFIX) }.forEach { remove(it) }
                }
            }
            return kept
        } catch (e: Exception) {
            log("Cannot read reading history", e)
            return emptyList()
        }
    }

    private fun read(): List<RecentBook>? {
        val stream = try {
            history.openRead()
        } catch (_: FileNotFoundException) {
            return null
        }
        return stream.bufferedReader().use { input ->
            val reader = JsonReader(input)
            reader.beginArray()
            val books = ArrayList<RecentBook>()
            while (reader.hasNext()) {
                reader.readBook()?.let { books.add(it) }
            }
            reader.endArray()
            books
        }
    }

    private fun readLegacy(): List<RecentBook> {
        val details = try {
            JSONObject(options.getString("recent_details", null) ?: "{}")
        } catch (_: JSONException) {
            JSONObject()
        }
        return buildList {
            for (i in 0 until GlobalOptions.MAX_RECENT_ENTRIES) {
                val path = options.getString(GlobalOptions.RECENT_PREFIX + i, null) ?: break
                val position = details.optJSONObject(path)?.let {
                    progress(it.optLong("openedAt"), it.optInt("page", -1), it.optInt("total"),
                        it.optInt("offset"), it.optInt("perSheet", 1))
                }
                add(RecentBook(path, position))
            }
        }
    }

    private fun JsonReader.readBook(): RecentBook? {
        var path: String? = null
        var openedAt = 0L
        var page = -1
        var total = 0
        var offset = 0
        var perSheet = 1
        beginObject()
        while (hasNext()) {
            when (nextName()) {
                "path" -> path = nextString()
                "openedAt" -> openedAt = nextLong()
                "page" -> page = nextInt()
                "total" -> total = nextInt()
                "offset" -> offset = nextInt()
                "perSheet" -> perSheet = nextInt()
                else -> skipValue()
            }
        }
        endObject()
        return path?.let { RecentBook(it, progress(openedAt, page, total, offset, perSheet)) }
    }

    private fun progress(openedAt: Long, page: Int, total: Int, offset: Int, perSheet: Int): ReadingProgress? {
        if (page !in 0 until total || openedAt <= 0) return null
        return ReadingProgress(openedAt, page, total, PageNumbering(offset, perSheet))
    }

    fun save(books: List<RecentBook>): Boolean {
        try {
            val stream = history.startWrite()
            try {
                // AtomicFile must finish the stream itself after the writer has flushed.
                with(JsonWriter(stream.bufferedWriter())) {
                    beginArray()
                    for (book in books) {
                        beginObject().name("path").value(book.path)
                        book.progress?.let {
                            name("openedAt").value(it.openedAt)
                            name("page").value(it.page)
                            name("total").value(it.total)
                            name("offset").value(it.numbering.offset)
                            name("perSheet").value(it.numbering.pagesPerSheet)
                        }
                        endObject()
                    }
                    endArray()
                    flush()
                }
                history.finishWrite(stream)
                return true
            } catch (e: Exception) {
                history.failWrite(stream)
                throw e
            }
        } catch (e: Exception) {
            log("Cannot save reading history", e)
            return false
        }
    }
}
