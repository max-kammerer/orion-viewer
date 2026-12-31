package universe.constellation.orion.viewer.filemanager

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.SparseArray
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.toBitmap
import universe.constellation.orion.viewer.R

val String.fileExtension
    get() = substringAfterLast('.', "")

val String.fileExtensionLC
    get() = fileExtension.lowercase()

/**
 * Android can copy the mutable native vector tree for thread safety, giving each row its own
 * raster cache even for the same resource. Both tabs use static 32dp icons, so we rasterize
 * once per resource and themed activity. Each ImageView keeps its own drawable around shared pixels.
 */
internal class FileIcons {
    private val bitmaps = SparseArray<Bitmap>()

    fun bind(view: ImageView, name: String, directory: Boolean = false) {
        val id = if (directory) R.drawable.file_folder else getIconByNameExtension(name)
        val bitmap = bitmaps[id] ?: requireNotNull(AppCompatResources.getDrawable(view.context, id))
            .toBitmap().also { bitmaps.put(id, it) }
        if ((view.drawable as? BitmapDrawable)?.bitmap !== bitmap) {
            view.setImageBitmap(bitmap)
        }
    }
}

@DrawableRes
internal fun getIconByNameExtension(name: String): Int = when (name.fileExtensionLC) {
    "pdf" -> R.drawable.file_pdf
    "djvu", "djv" -> R.drawable.file_djvu
    "md", "markdown" -> R.drawable.file_markdown
    "cbz", "cbr", "cb7", "cbt", "zip", "rar" -> R.drawable.file_comic
    "xps", "oxps" -> R.drawable.file_xps
    "xml" -> R.drawable.file_xml
    "tif", "tiff", "jpg", "jpeg", "png", "webp" -> R.drawable.file_image
    else -> R.drawable.folder_document
}
