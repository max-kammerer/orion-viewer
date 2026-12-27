package universe.constellation.orion.viewer.view

import android.graphics.*
import android.graphics.Paint.FILTER_BITMAP_FLAG
import android.text.TextPaint

class ColorStuff {

    val borderPaint = Paint().apply {
        color = Color.BLACK
        strokeWidth = 0f
        style = Paint.Style.STROKE
    }

    val mainPagePaint = Paint(FILTER_BITMAP_FLAG).apply {
        color = Color.WHITE
    }

    val blankPagePaint = Paint(FILTER_BITMAP_FLAG).apply {
        color = Color.WHITE
    }

    /** The message on a page that can't be shown, see [universe.constellation.orion.viewer.document.Page.loadError]. */
    val errorTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.DKGRAY
        textAlign = Paint.Align.CENTER
    }

    var colorMatrix: FloatArray? = null
        private set

    fun setColorMatrix(colorMatrix: FloatArray?) {
        this.colorMatrix = colorMatrix
        val filter = if (colorMatrix != null) ColorMatrixColorFilter(ColorMatrix(colorMatrix)) else null
        mainPagePaint.colorFilter = filter
        borderPaint.colorFilter = filter
        blankPagePaint.colorFilter = filter
        errorTextPaint.colorFilter = filter
    }
}
