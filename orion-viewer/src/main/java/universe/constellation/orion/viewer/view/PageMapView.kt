package universe.constellation.orion.viewer.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/**
 * The page in the status bar as a frame of its proportions with the part on the screen filled:
 * where on a zoomed page one is reads at a glance, unlike pixel offsets. A part too small to see
 * at high zoom is drawn at a minimal size.
 */
class PageMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, density)
    }

    private val partPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val solidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /* the page's width to its height, the frame follows it */
    private var aspect = 0.7f

    /* the visible part, in fractions of the page */
    private val part = RectF(0f, 0f, 1f, 1f)

    private val frame = RectF()

    private val drawnPart = RectF()

    init {
        setColor(Color.BLACK)
    }

    fun setColor(color: Int) {
        framePaint.color = color
        partPaint.color = (color and 0x00ffffff) or 0x99000000.toInt()
        solidPaint.color = color
        invalidate()
    }

    /** Whether the whole page is on the screen: the map tells nothing then. */
    val showsWholePage: Boolean
        get() = part.left <= 0f && part.top <= 0f && part.right >= 1f && part.bottom >= 1f

    /** [visible] is the part of the page on the screen, in page pixels; the page is [width] x [height]. */
    fun update(visible: Rect?, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val newAspect = width.toFloat() / height
        val left = (visible?.left ?: 0).toFloat() / width
        val top = (visible?.top ?: 0).toFloat() / height
        val right = (visible?.right ?: width).toFloat() / width
        val bottom = (visible?.bottom ?: height).toFloat() / height
        val aspectChanged = newAspect != aspect
        if (!aspectChanged && part.left == left && part.top == top &&
            part.right == right && part.bottom == bottom) return

        // The status bar uses showsWholePage to decide when to show the map again.
        part.set(left, top, right, bottom)
        aspect = newAspect
        if (visibility == GONE) return
        if (aspectChanged) requestLayout()
        if (visibility == VISIBLE) invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            (12 * density).toInt()
        } else {
            MeasureSpec.getSize(heightMeasureSpec)
        }
        val frameHeight = height - paddingTop - paddingBottom
        //very wide or very tall pages stay a readable shape
        val frameWidth = (frameHeight * aspect.coerceIn(0.4f, 2.5f)).toInt()
        setMeasuredDimension(frameWidth + paddingLeft + paddingRight, height)
    }

    override fun onDraw(canvas: Canvas) {
        val inset = framePaint.strokeWidth / 2
        frame.set(
            paddingLeft + inset, paddingTop + inset,
            width - paddingRight - inset, height - paddingBottom - inset
        )
        if (frame.width() <= 0 || frame.height() <= 0) return

        drawnPart.set(
            frame.left + part.left.coerceIn(0f, 1f) * frame.width(),
            frame.top + part.top.coerceIn(0f, 1f) * frame.height(),
            frame.left + part.right.coerceIn(0f, 1f) * frame.width(),
            frame.top + part.bottom.coerceIn(0f, 1f) * frame.height()
        )
        //at high zoom the part is smaller than a pixel: grown around its center, within the frame
        val minSide = MIN_PART_DP * density
        val isTiny = drawnPart.width() < minSide || drawnPart.height() < minSide
        // A narrow or short frame may itself be smaller than the minimum marker size.
        if (frame.width() <= minSide) {
            drawnPart.left = frame.left
            drawnPart.right = frame.right
        } else if (drawnPart.width() < minSide) {
            val left = (drawnPart.centerX() - minSide / 2).coerceIn(frame.left, frame.right - minSide)
            drawnPart.left = left
            drawnPart.right = left + minSide
        }
        if (frame.height() <= minSide) {
            drawnPart.top = frame.top
            drawnPart.bottom = frame.bottom
        } else if (drawnPart.height() < minSide) {
            val top = (drawnPart.centerY() - minSide / 2).coerceIn(frame.top, frame.bottom - minSide)
            drawnPart.top = top
            drawnPart.bottom = top + minSide
        }
        //a tiny part is solid: a half-transparent dot disappears
        canvas.drawRect(drawnPart, if (isTiny) solidPaint else partPaint)
        canvas.drawRect(frame, framePaint)
    }

    private companion object {
        const val MIN_PART_DP = 3f
    }
}
