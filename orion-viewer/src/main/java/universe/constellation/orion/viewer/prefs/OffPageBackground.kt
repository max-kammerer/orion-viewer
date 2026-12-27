package universe.constellation.orion.viewer.prefs

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import universe.constellation.orion.viewer.util.ColorUtil
import universe.constellation.orion.viewer.util.CustomColors

/** Automatic backgrounds move from paper to ink. A custom RGB color bypasses the page filter. */
internal data class OffPageBackground(val percent: Int, val custom: Int? = null) {
    fun color(matrix: FloatArray?): Int {
        if (custom != null) return custom
        // At 10% keep the original RGB(230, 230, 230) before applying the book palette.
        val gray = 255 - 255 * percent / 100
        return ColorUtil.transformColor(Color.rgb(gray, gray, gray), matrix)
    }

    fun encode() = if (custom == null) percent.toString() else "$percent ${CustomColors.hex(custom)}"

    companion object {
        fun parse(value: String, drawOffPage: Boolean): OffPageBackground {
            val percent = value.substringBefore(' ').toIntOrNull()?.takeIf { it in 0..100 }
                ?: if (drawOffPage) 10 else 0
            return OffPageBackground(percent, CustomColors.parseColor(value.substringAfter(' ', "")))
        }

        fun readableInk(ink: Int, background: Int): Int {
            if (ColorUtils.calculateContrast(ink, background) >= 4.5) return ink
            return if (ColorUtils.calculateContrast(Color.BLACK, background) >= 4.5) Color.BLACK else Color.WHITE
        }
    }
}
