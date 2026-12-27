package universe.constellation.orion.viewer.util

import android.graphics.Color
import java.util.Locale

/** The two endpoints of the page filter, stored together even when another mode is active. */
data class CustomColors(val text: Int, val background: Int, val desaturate: Boolean = false) {
    val textHex get() = hex(text)
    val backgroundHex get() = hex(background)
    val hexPair get() = "$textHex $backgroundHex"
    fun encode() = if (desaturate) hexPair + GRAY_SUFFIX else hexPair

    /** Map each RGB channel (or luminance) from black to paper white, preserving alpha. */
    fun matrix(): FloatArray {
        val result = FloatArray(20)
        for (i in 0..2) {
            val shift = 16 - i * 8
            val start = (text shr shift) and 255
            val end = (background shr shift) and 255
            val scale = (end - start) / 255f
            if (desaturate) {
                result[i * 5] = 0.299f * scale
                result[i * 5 + 1] = 0.587f * scale
                result[i * 5 + 2] = 0.114f * scale
            } else {
                result[i * 5 + i] = scale
            }
            result[i * 5 + 4] = start.toFloat()
        }
        result[18] = 1f
        return result
    }

    companion object {
        const val MODE = "CM_CUSTOM"
        private const val GRAY_SUFFIX = " gray"
        val DEFAULT = CustomColors(0xFF382C22.toInt(), 0xFFFFF3D6.toInt())
        private val rgb = Regex("[0-9a-fA-F]{6}")

        fun hex(color: Int) = String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

        fun parseColor(input: String): Int? {
            val digits = input.trim().removePrefix("#")
            return if (rgb.matches(digits)) Color.BLACK or digits.toInt(16) else null
        }

        fun parse(value: String): CustomColors? {
            val parts = value.removeSuffix(GRAY_SUFFIX).split(' ', limit = 2)
            if (parts.size != 2) return null
            val text = parseColor(parts[0]) ?: return null
            val background = parseColor(parts[1]) ?: return null
            return if (text == background) null else CustomColors(text, background, value.endsWith(GRAY_SUFFIX))
        }
    }
}
