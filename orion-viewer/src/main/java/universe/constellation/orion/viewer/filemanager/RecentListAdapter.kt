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
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.RecentBook
import universe.constellation.orion.viewer.prefs.RecentBooks
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

internal class RecentListAdapter(context: Context, private val books: RecentBooks) :
    ArrayAdapter<RecentBook>(context, R.layout.recent_entry, R.id.fileName, books.entries) {

    private val dateFormat = DateFormat.getDateFormat(context)
    private val percentFormat = NumberFormat.getPercentInstance()
    var showTrashButton = false

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = super.getView(position, convertView, parent)
        val book = getItem(position)!!
        row.findViewById<ImageView>(R.id.fileImage).setImageResource(getIconByNameExtension(book.name))
        row.findViewById<View>(R.id.continue_reading).isVisible = position == 0 && !showTrashButton
        row.findViewById<View>(R.id.reading_details).isVisible = book.progress != null
        book.progress?.let { progress ->
            row.findViewById<TextView>(R.id.reading_position).text = context.getString(
                R.string.recent_page_position, progress.pageLabel, progress.lastPageLabel,
                dateFormat.format(Date(progress.openedAt))
            )
            row.findViewById<TextView>(R.id.reading_percent).text = percentFormat.format(progress.percent / 100.0)
            row.findViewById<ProgressBar>(R.id.reading_progress).progress = progress.percent
        }
        val delete = row.findViewById<ImageView>(R.id.trash)
        delete.isVisible = showTrashButton
        delete.setOnClickListener {
            books.remove(book)
            notifyDataSetChanged()
        }
        return row
    }
}

fun getIconByNameExtension(name: String): Int {
    return when (name.fileExtensionLC) {
        "pdf" -> R.drawable.pdf
        "djvu", "djv" -> R.drawable.djvu
        "xps", "oxps" -> R.drawable.xps
        "xml" -> R.drawable.xml
        "cbz", "tif", "tiff" -> R.drawable.cbz
        else -> R.drawable.cbz
    }
}

val String.fileExtension
    get() = substringAfterLast('.', "")

val String.fileExtensionLC
    get() = fileExtension.lowercase(Locale.getDefault())
