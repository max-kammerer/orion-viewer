package universe.constellation.orion.viewer.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import androidx.appcompat.widget.AppCompatSeekBar
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import universe.constellation.orion.viewer.PageNumbering
import universe.constellation.orion.viewer.R

/** Keep SeekBar's touch, key and accessibility handling, but draw the track behind the page labels. */
class PageSeekBar(context: Context, attrs: AttributeSet) : AppCompatSeekBar(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val panel = MaterialColors.getColor(this, R.attr.newMenuBackground)
    private val text = MaterialColors.getColor(this, R.attr.newMenuTint)
    private val accent = MaterialColors.getColor(this, R.attr.colorAccent, text)
    private val dark = ColorUtils.calculateLuminance(panel) < ColorUtils.calculateLuminance(text)
    internal val ink = TypedValue().let {
        context.theme.resolveAttribute(R.attr.readerMonochrome, it, true) && it.data != 0
    }
    private val amber = if (dark) 0xfff4bd64.toInt() else 0xffbd720c.toInt()
    private val intro = MaterialColors.layer(panel, amber, 0.13f)
    private val introRead = MaterialColors.layer(panel, amber, 0.41f)
    private val read = MaterialColors.layer(panel, if (ink) text else accent, if (ink) 0.16f else 0.28f)
    private val outline = if (ink) text else MaterialColors.layer(panel, text, 0.48f)
    private val radius = if (ink) 0f else 9 * dp
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = dp }
    private val frame = Path()
    private val rect = RectF()
    private var firstPage = 0

    internal val pageLabelColor: Int
        get() = when {
            ink || progress >= firstPage -> text
            dark -> 0xffffda8b.toInt()
            else -> 0xff753a03.toInt()
        }

    init {
        // Hardware-accelerated clipPath is available from API 18.
        if (Build.VERSION.SDK_INT < 18) setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    internal fun setNumbering(numbering: PageNumbering) {
        // Page 1 may be the second page of a scanned spread. Use the same sheet as Go To.
        firstPage = if (numbering.lastOn(max) < 1) max + 1 else numbering.docPageOf(1, max + 1)
        invalidate()
    }

    private fun position(sheet: Int): Float =
        if (sheet >= max) width.toFloat() else width.toFloat() * sheet / max

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val inset = dp / 2
        rect.set(inset, 7 * dp + inset, w - inset, h - 7 * dp - inset)
        frame.rewind()
        frame.addRoundRect(rect, radius, radius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        val page = position(progress)
        val boundary = if (firstPage == 0) 0f else position(firstPage)
        canvas.save()
        canvas.clipPath(frame)
        paint.style = Paint.Style.FILL
        if (ink) {
            fill(canvas, page, read)
            if (boundary > 0) hatch(canvas, boundary)
        } else if (page < boundary) {
            fill(canvas, boundary, intro)
            fill(canvas, page, introRead)
        } else {
            fill(canvas, page, read)
            fill(canvas, boundary, introRead)
        }
        canvas.restore()
        paint.style = Paint.Style.STROKE
        paint.color = if (isPressed || isFocused) accent else outline
        canvas.drawPath(frame, paint)
    }

    private fun hatch(canvas: Canvas, boundary: Float) {
        canvas.save()
        canvas.clipRect(0f, 0f, boundary, height.toFloat())
        paint.color = Color.GRAY
        var x = 0f
        while (x < boundary + height) {
            canvas.drawLine(x, 0f, x - height, height.toFloat(), paint)
            x += 6 * dp
        }
        canvas.restore()
    }

    private fun fill(canvas: Canvas, end: Float, color: Int) {
        if (end <= 0f) return
        val r = if (ink) 0f else minOf(5 * dp, end / 2)
        rect.set(-r, 7 * dp, end, height - 7 * dp)
        paint.color = color
        canvas.drawRoundRect(rect, r, r, paint)
    }
}
