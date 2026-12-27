package universe.constellation.orion.viewer.prefs

import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.util.ColorUtil
import universe.constellation.orion.viewer.util.CustomColors

internal enum class ReadingPeriod(val modeKey: String, val colorsKey: String, val defaultMode: String, val title: Int) {
    DAY(GlobalOptions.COLOR_MODE, GlobalOptions.CUSTOM_COLORS, "CM_NORMAL", R.string.reading_day),
    NIGHT(GlobalOptions.NIGHT_COLOR_MODE, GlobalOptions.NIGHT_CUSTOM_COLORS, "CM_INVERTED", R.string.reading_night);

    fun owns(key: String?) = key == modeKey || key == colorsKey

    fun global(options: GlobalOptions): Palette {
        val mode = if (this == NIGHT) options.nightColorMode else options.colorMode
        val colors = if (this == NIGHT) options.nightCustomColors else options.customColors
        return Palette(mode.ifEmpty { defaultMode }, CustomColors.parse(colors))
    }
}

internal data class Palette(var mode: String, var custom: CustomColors?) {
    val inherited get() = mode.isEmpty()

    fun resolve(period: ReadingPeriod, options: GlobalOptions) = if (inherited) period.global(options) else this

    fun colors(period: ReadingPeriod): CustomColors {
        if (mode != CustomColors.MODE) return ColorUtil.presetColors(mode)
        return custom ?: if (period == ReadingPeriod.NIGHT) ColorUtil.presetColors("CM_INVERTED") else CustomColors.DEFAULT
    }

    fun matrix(period: ReadingPeriod): FloatArray? {
        if (mode != CustomColors.MODE) return ColorUtil.presetMatrix(mode)
        return custom?.matrix() ?: ColorUtil.presetMatrix(period.defaultMode)
    }
}

internal fun GlobalOptions.readingMatrix(book: LastPageInfo? = null, night: Boolean = nightReading): FloatArray? {
    val period = if (night) ReadingPeriod.NIGHT else ReadingPeriod.DAY
    if (book == null) return period.global(this).matrix(period)
    val palette = if (night) Palette(book.nightColorMode, CustomColors.parse(book.nightCustomColors))
        else Palette(book.colorMode, CustomColors.parse(book.customColors))
    return palette.resolve(period, this).matrix(period)
}
