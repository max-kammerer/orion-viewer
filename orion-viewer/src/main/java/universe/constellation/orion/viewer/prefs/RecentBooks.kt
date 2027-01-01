package universe.constellation.orion.viewer.prefs

import android.content.SharedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.PageNumbering
import java.io.File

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

/** One consumer owns the file and applies edits in the order they were submitted. */
internal class RecentBooks(
    private val options: SharedPreferences,
    file: () -> File
) {
    private val storage = ReadingHistoryFile(options, file)
    // null means that the initial read is pending. An empty list shows the book chooser.
    private val state = MutableStateFlow<List<RecentBook>?>(null)
    val entries = state.asStateFlow()

    private val changes = Channel<(List<RecentBook>) -> List<RecentBook>>(Channel.UNLIMITED)
    private val limit: Int
        get() = options.getString(GlobalOptions.HISTORY_LIMIT, null)?.toIntOrNull()
            ?.takeIf { it in 1..GlobalOptions.MAX_RECENT_ENTRIES } ?: GlobalOptions.DEFAULT_HISTORY_LIMIT

    init {
        CoroutineScope(Dispatchers.IO).launch {
            var current = storage.load(limit)
            state.value = current
            for (change in changes) {
                val next = change(current)
                if (next != current) {
                    current = next
                    state.value = next
                    storage.save(next)
                }
            }
        }
    }

    /** Include any pending changes, e.g. when deciding which book to reopen at startup. */
    suspend fun snapshot(): List<RecentBook> {
        val result = CompletableDeferred<List<RecentBook>>()
        changes.trySend {
            result.complete(it)
            it
        }
        return result.await()
    }

    fun applyLimit() {
        val keep = limit
        changes.trySend { it.take(keep) }
    }

    // LastPageInfo is mutable. Capture its values before handing work to the IO dispatcher.
    fun opened(info: LastPageInfo) {
        val path = info.openingFileName ?: return
        val book = RecentBook(path, info.progress(System.currentTimeMillis()))
        val keep = limit
        changes.trySend { list ->
            buildList {
                add(book)
                for (other in list) {
                    if (size >= keep) break
                    if (other.path != path) add(other)
                }
            }
        }
    }

    fun updatePosition(info: LastPageInfo) {
        val path = info.openingFileName ?: return
        val position = info.progress(0) ?: return
        changes.trySend { list ->
            val index = list.indexOfFirst { it.path == path }
            if (index < 0) return@trySend list
            val previous = list[index].progress ?: return@trySend list
            val updated = position.copy(openedAt = previous.openedAt)
            if (previous == updated) list else list.toMutableList().apply {
                set(index, RecentBook(path, updated))
            }
        }
    }

    private fun LastPageInfo.progress(openedAt: Long): ReadingProgress? {
        if (totalPages <= 0) return null
        val page = pageNumber.coerceIn(0, totalPages - 1)
        return ReadingProgress(openedAt, page, totalPages, PageNumbering(logicalPageOffset, pagesPerSheet))
    }

    fun remove(book: RecentBook) {
        changes.trySend { list -> list.filterNot { it.path == book.path } }
    }
}
