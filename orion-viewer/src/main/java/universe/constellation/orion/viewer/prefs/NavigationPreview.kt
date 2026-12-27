package universe.constellation.orion.viewer.prefs

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import universe.constellation.orion.viewer.PageWalker
import universe.constellation.orion.viewer.layout.LayoutPosition
import universe.constellation.orion.viewer.layout.OneDimension
import universe.constellation.orion.viewer.walkOrder

/** The last screen at the page edge, or four numbered steps for the traversal order. */
class NavigationPreview(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private companion object {
        const val EDGE_PAGE = 30
    }

    private val cells = Array(4) { RectF() }
    private val labels = arrayOf("1", "2", "3", "4")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        textSize = 14f
    }
    private val ink: Int
    private val accent: Int
    private val backgroundColor: Int
    private var numbered = false

    init {
        val colors = intArrayOf(
            android.R.attr.textColorPrimary, androidx.appcompat.R.attr.colorAccent, android.R.attr.colorBackground
        )
        val palette = context.obtainStyledAttributes(colors)
        ink = palette.getColor(0, Color.GRAY)
        accent = palette.getColor(1, ink)
        backgroundColor = palette.getColor(2, Color.BLACK)
        palette.recycle()
    }

    fun bind(value: String) {
        val layout = value.toIntOrNull()
        numbered = layout == null
        val position = LayoutPosition(sampleDimension(), sampleDimension())
        val walker = PageWalker(if (numbered) value.walkOrder else PageWalker.WALK_ORDER.ABCD)
        walker.reset(position, true, false, layout ?: 0)
        for (cell in cells) {
            val x = position.x.offset.toFloat()
            val y = position.y.offset.toFloat()
            cell.set(x, y, x + position.x.screenDimension, y + position.y.screenDimension)
            if (numbered) cell.inset(1f, 1f)
            walker.next(position, layout ?: 0)
        }
        invalidate()
    }

    private fun sampleDimension(): OneDimension {
        if (numbered) return OneDimension(pageDimension = 40, screenDimension = 20)
        // Two overlapping screens span 40 units, leaving 10 beyond the page before alignment.
        return OneDimension(pageDimension = EDGE_PAGE, screenDimension = 23).apply { overlap = 6 }
    }

    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width, height) / 44f
        canvas.save()
        canvas.translate((width - 40 * scale) / 2, (height - 40 * scale) / 2)
        canvas.scale(scale, scale)
        paint.style = Paint.Style.FILL
        if (numbered) drawOrder(canvas) else drawPageEdge(canvas, cells.last())
        canvas.restore()
    }

    private fun drawOrder(canvas: Canvas) {
        for ((i, cell) in cells.withIndex()) {
            paint.color = if (i == 0) accent else ink
            paint.alpha = if (i == 0) 62 else 24
            canvas.drawRoundRect(cell, 3f, 3f, paint)
            paint.color = ink
            canvas.drawText(labels[i], cell.centerX(), cell.centerY() + 5, paint)
        }
    }

    private fun drawPageEdge(canvas: Canvas, screen: RectF) {
        paint.color = Color.LTGRAY
        canvas.drawRect(0f, 0f, EDGE_PAGE.toFloat(), EDGE_PAGE.toFloat(), paint)
        paint.color = Color.GRAY
        paint.strokeWidth = 1.6f
        for (y in 5..25 step 5) {
            val end = if (y == 15 || y == 25) 20f else 26f
            canvas.drawLine(4f, y.toFloat(), end, y.toFloat(), paint)
        }
        paint.color = accent
        paint.alpha = 62
        canvas.drawRect(screen, paint)
        paint.style = Paint.Style.STROKE
        paint.color = backgroundColor
        paint.strokeWidth = 4f
        canvas.drawRect(screen, paint)
        paint.color = accent
        paint.strokeWidth = 2.2f
        canvas.drawRect(screen, paint)
    }
}
