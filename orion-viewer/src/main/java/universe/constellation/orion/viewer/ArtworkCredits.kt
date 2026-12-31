package universe.constellation.orion.viewer

import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import universe.constellation.orion.viewer.android.openLinkOrCopy

internal fun LinearLayout.addArtworkCredits(hidden: MutableSet<String>) {
    val inflater = LayoutInflater.from(context)

    fun credit(author: String, url: String, vararg images: Int) {
        val row = inflater.inflate(R.layout.about_artwork, this, false)
        val source = row.findViewById<TextView>(R.id.artwork_source)
        source.text = "$author ↗"
        source.setOnClickListener { context.openLinkOrCopy(url) }

        val strip = row.findViewById<LinearLayout>(R.id.artwork_images)
        val size = context.dpToPixels(if (images.size == 1) 52f else 36f)
        for (image in images) {
            val icon = ImageView(context)
            icon.setImageResource(image)
            strip.addView(icon, LinearLayout.LayoutParams(size, size).apply {
                rightMargin = context.dpToPixels(12f)
            })
        }

        val preview = row.findViewById<View>(R.id.artwork_preview)
        val toggle = row.findViewById<View>(R.id.artwork_toggle)
        fun update() {
            val expanded = url !in hidden
            preview.isVisible = expanded
            toggle.rotation = if (expanded) 180f else 0f
            val action = if (expanded) R.string.about_hide_artwork else R.string.about_show_artwork
            toggle.contentDescription = context.getString(action, author)
        }
        toggle.setOnClickListener {
            if (preview.isVisible) hidden.add(url) else hidden.remove(url)
            update()
        }
        update()
        addView(row)
    }

    credit("David Tolliday", "https://www.davidtolliday.co.uk/p374533124/hb8f85e70#hb8f85e70", R.mipmap.ic_launcher_background)
    credit("ESO / Igor Chekalin", "http://www.eso.org/public/images/eso1103a", R.drawable.orion)
    credit("Anna Shlyapnikova", "https://shlyapnikova.deviantart.com", R.drawable.cbz)
    credit("DjVuLibre", "http://djvu.sourceforge.net/", R.drawable.djvu)
    credit(
        "KDE Oxygen Icons", "https://github.com/KDE/oxygen-icons",
        R.drawable.pdf, R.drawable.xps, R.drawable.xml, R.drawable.copy, R.drawable.folder
    )
}
