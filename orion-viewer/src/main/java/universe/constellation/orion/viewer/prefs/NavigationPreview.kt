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

/** Four successive screen positions on a sample page. */
class NavigationPreview(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val cells = Array(4) { RectF() }
    private val labels = arrayOf("1", "2", "3", "4")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        textSize = 14f
        strokeWidth = 1.4f
    }
    private val ink: Int
    private val accent: Int
    private var numbered = false

    init {
        val colors = intArrayOf(android.R.attr.textColorPrimary, androidx.appcompat.R.attr.colorAccent)
        val palette = context.obtainStyledAttributes(colors)
        ink = palette.getColor(0, Color.GRAY)
        accent = palette.getColor(1, ink)
        palette.recycle()
    }

    fun bind(value: String) {
        // Use the reader's actual steps. Only the layout sample needs partial screens at the edges.
        val layout = value.toIntOrNull()
        numbered = layout == null
        val page = if (numbered) 40 else 32
        val position = LayoutPosition(
            OneDimension(pageDimension = page, screenDimension = 20),
            OneDimension(pageDimension = page, screenDimension = 20)
        )
        val walker = PageWalker(if (numbered) value.walkOrder else PageWalker.WALK_ORDER.ABCD)
        walker.reset(position, true, false, layout ?: 0)
        for (cell in cells) {
            val x = position.x.offset.toFloat()
            val y = position.y.offset.toFloat()
            cell.set(x, y, x + 20, y + 20)
            if (numbered) cell.inset(1f, 1f)
            walker.next(position, layout ?: 0)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width, height) / 44f
        canvas.save()
        canvas.translate((width - 40 * scale) / 2, (height - 40 * scale) / 2)
        canvas.scale(scale, scale)
        if (!numbered) {
            paint.style = Paint.Style.FILL
            paint.color = ink
            paint.alpha = 38
            canvas.drawRect(0f, 0f, 32f, 32f, paint)
            paint.alpha = 130
            for (y in 4..28 step 4) canvas.drawLine(3f, y.toFloat(), 29f, y.toFloat(), paint)
        }
        for ((i, cell) in cells.withIndex()) {
            if (numbered) {
                paint.style = Paint.Style.FILL
                paint.color = if (i == 0) accent else ink
                paint.alpha = if (i == 0) 62 else 24
                canvas.drawRoundRect(cell, 3f, 3f, paint)
                paint.color = ink
                canvas.drawText(labels[i], cell.centerX(), cell.centerY() + 5, paint)
            } else {
                paint.style = Paint.Style.STROKE
                paint.color = if (i == 3) accent else ink
                canvas.drawRect(cell, paint)
            }
        }
        canvas.restore()
    }
}
