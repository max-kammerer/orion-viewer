package universe.constellation.orion.viewer.util

import android.graphics.Color
import androidx.annotation.ColorInt
import universe.constellation.orion.viewer.LastPageInfo
import kotlin.math.roundToInt

object ColorUtil {

    private val COLOR_MATRICES: Map<String, FloatArray?> = linkedMapOf(
            "CM_NORMAL" to null,

            "CM_INVERTED" to floatArrayOf(
                    -1.0f, 0.0f, 0.0f, 0.0f, 255.0f,
                    0.0f, -1.0f, 0.0f, 0.0f, 255.0f,
                    0.0f, 0.0f, -1.0f, 0.0f, 255.0f,
                    0.0f, 0.0f, 0.0f, 1.0f, 0.0f
            ),

            "CM_BLACK_ON_YELLOWISH" to floatArrayOf(
                    0.94f, 0.02f, 0.02f, 0.0f, 0.0f,
                    0.02f, 0.86f, 0.02f, 0.0f, 0.0f,
                    0.02f, 0.02f, 0.74f, 0.0f, 0.0f,
                    0.00f, 0.00f, 0.00f, 1.0f, 0.0f
            ),

            "CM_GRAYSCALE_LIGHT" to floatArrayOf(
                    0.27f, 0.54f, 0.09f, 0.0f, 0.0f,
                    0.27f, 0.54f, 0.09f, 0.0f, 0.0f,
                    0.27f, 0.54f, 0.09f, 0.0f, 0.0f,
                    0.00f, 0.00f, 0.00f, 1.0f, 0.0f
            ),


            "CM_GRAYSCALE" to floatArrayOf(
                    0.215f, 0.45f, 0.08f, 0.0f, 0.0f,
                    0.215f, 0.45f, 0.08f, 0.0f, 0.0f,
                    0.215f, 0.45f, 0.08f, 0.0f, 0.0f,
                    0.000f, 0.00f, 0.00f, 1.0f, 0.0f
            ),

            "CM_GRAYSCALE_DARK" to floatArrayOf(
                    0.15f, 0.30f, 0.05f, 0.0f, 0.0f,
                    0.15f, 0.30f, 0.05f, 0.0f, 0.0f,
                    0.15f, 0.30f, 0.05f, 0.0f, 0.0f,
                    0.00f, 0.00f, 0.00f, 1.0f, 0.0f
            ),

            "CM_WHITE_ON_BLUE" to floatArrayOf(
                    -0.94f, -0.02f, -0.02f, 0.0f, 255.0f,
                    -0.02f, -0.86f, -0.02f, 0.0f, 255.0f,
                    -0.02f, -0.02f, -0.74f, 0.0f, 255.0f,
                    0.00f, 0.00f, 0.00f, 1.0f, 0.0f
            )
    )

    fun getColorMode(info: LastPageInfo, night: Boolean = false): FloatArray? {
        val mode = if (night) info.nightColorMode.ifEmpty { "CM_INVERTED" } else info.colorMode
        if (mode != CustomColors.MODE) return presetMatrix(mode)
        val colors = if (night) info.nightCustomColors else info.customColors
        return CustomColors.parse(colors)?.matrix() ?: if (night) presetMatrix("CM_INVERTED") else null
    }

    fun presetMatrix(mode: String): FloatArray? = COLOR_MATRICES[mode]

    fun presetColors(mode: String): CustomColors {
        val matrix = presetMatrix(mode)
        return CustomColors(
            transformColor(Color.BLACK, matrix),
            transformColor(Color.WHITE, matrix),
            desaturate = mode.startsWith("CM_GRAYSCALE")
        )
    }

    @ColorInt
    @JvmStatic
    fun transformColor(@ColorInt color: Int, transformation: FloatArray?): Int {
        if (transformation == null) return color

        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val a = Color.alpha(color)

        val array = IntArray(4)
        for (i in array.indices) {
            val shift = i * 5
            array[i] = (
                            r * transformation[shift + 0] +
                            g * transformation[shift + 1] +
                            b * transformation[shift + 2] +
                            a * transformation[shift + 3] +
                                transformation[shift + 4]
                    ).roundToInt().coerceIn(0, 255)
        }
        return Color.argb(array[3], array[0], array[1], array[2])
    }
}
