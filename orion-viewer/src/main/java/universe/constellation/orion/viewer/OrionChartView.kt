package universe.constellation.orion.viewer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import java.util.Random

/** Coordinates are in the chart's 372 by 302 design space, including the leader lines. */
internal class OrionChartView(context: Context) : View(context) {
    private val orion = requireNotNull(AppCompatResources.getDrawable(context, R.drawable.orion_constellation))
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Path()
    private val stars = Path()
    private val leaders = Path().apply {
        moveTo(22f, 104f)
        lineTo(118f, 104f)
        lineTo(130f, 115f)
        lineTo(166f, 115f)
        moveTo(348f, 84f)
        lineTo(269f, 84f)
        lineTo(250f, 114f)
        moveTo(56f, 172f)
        lineTo(189f, 172f)
        lineTo(202f, 185f)
        moveTo(116f, 257f)
        lineTo(185f, 257f)
        moveTo(277f, 246f)
        lineTo(347f, 246f)
    }
    private val title = context.getString(R.string.app_name)
    private val titleSplit = title.indexOf(' ').takeIf { it > 0 } ?: title.length
    private val version = context.getString(R.string.versionName).replace("Beta", " Beta")
    private val labels = listOf(
        Label(R.string.orion_betelgeuse, 22f, 98f, 108f),
        Label(R.string.orion_bellatrix, 269f, 78f, 86f),
        Label(R.string.orion_belt, 56f, 166f, 128f),
        Label(R.string.orion_saiph, 116f, 250f, 66f),
        Label(R.string.orion_rigel, 286f, 239f, 68f)
    )

    private inner class Label(id: Int, val x: Float, val y: Float, maxWidth: Float) {
        val text = context.getString(id)
        val size: Float

        init {
            ink.textSize = 12.5f
            size = ink.textSize * (maxWidth / ink.measureText(text)).coerceAtMost(1f)
        }
    }

    init {
        val colors = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary, R.attr.orionSkyBackground))
        ink.color = colors.getColor(0, 0)
        setBackgroundResource(colors.getResourceId(1, 0))
        colors.recycle()
        contentDescription = listOf(title, version, labels.joinToString { it.text }).joinToString(", ")
        orion.setBounds(134, 40, 330, 271)
        for (i in -1..7) {
            grid.moveTo(i * 59f + 22, -18f)
            grid.quadTo(i * 48f + 31, 170f, i * 71f - 92, 325f)
            grid.moveTo(-5f, i * 58f - 16)
            grid.quadTo(184f, i * 46f + 61, 380f, i * 54f + 6)
        }
        val random = Random(43121)
        repeat(240) {
            val x = random.nextFloat() * 372
            val y = random.nextFloat() * 302
            if (x > 173 || y > 88) {
                val r = random.nextFloat()
                stars.addCircle(x, y, 0.3f + r * r * 0.65f, Path.Direction.CW)
            }
        }
    }

    private val maxWidth = context.dpToPixels(480f)
    private fun chartWidth(width: Int) = width.coerceAtMost(maxWidth)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, resolveSize(chartWidth(width) * 302 / 372, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val scale = chartWidth(width) / 372f
        canvas.save()
        canvas.translate((width - chartWidth(width)) / 2f, 0f)
        canvas.scale(scale, scale)
        canvas.clipRect(0f, 0f, 372f, 302f)
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 0.65f
        if (background !is ColorDrawable) {
            ink.alpha = 32
            canvas.drawPath(grid, ink)
        }
        ink.alpha = 160
        canvas.drawPath(leaders, ink)
        ink.style = Paint.Style.FILL
        ink.alpha = 100
        canvas.drawPath(stars, ink)
        orion.draw(canvas)
        ink.alpha = 255
        ink.textSize = 24f
        ink.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(title, 0, titleSplit, 20f, 43f, ink)
        val offset = ink.measureText(title, 0, titleSplit)
        ink.typeface = Typeface.DEFAULT
        canvas.drawText(title, titleSplit, title.length, 20f + offset, 43f, ink)
        ink.textSize = 14f
        canvas.drawText(version, 20f, 67f, ink)
        for (label in labels) {
            ink.textSize = label.size
            canvas.drawText(label.text, label.x, label.y, ink)
        }
        canvas.restore()
    }
}
