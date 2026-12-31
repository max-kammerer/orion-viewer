package universe.constellation.orion.viewer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ArrayRes
import androidx.appcompat.content.res.AppCompatResources
import java.util.Random

/** Coordinates are in the chart's 372 by 302 design space, including the leader lines. */
internal class OrionChartView(context: Context, onSelect: (Int) -> Unit) : ViewGroup(context) {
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
        Label(R.array.orion_betelgeuse_card, 22f, 98f, 108f, Rect(10, 73, 208, 142)),
        Label(R.array.orion_bellatrix_card, 269f, 78f, 86f, Rect(215, 50, 365, 150)),
        Label(R.array.orion_belt_card, 56f, 166f, 128f, Rect(44, 150, 254, 214)),
        Label(R.array.orion_saiph_card, 116f, 250f, 66f, Rect(104, 221, 227, 284)),
        Label(R.array.orion_rigel_card, 286f, 239f, 68f, Rect(232, 214, 365, 275))
    )

    private inner class Label(@ArrayRes val card: Int, val x: Float, val y: Float, maxWidth: Float, val target: Rect) {
        val text = resources.getTextArray(card).first().toString()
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
        contentDescription = "$title, $version"
        // One focusable target per label, including its leader line and star(s).
        val feedback = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        val backgroundId = feedback.getResourceId(0, 0)
        feedback.recycle()
        for (label in labels) {
            addView(View(context).apply {
                contentDescription = label.text
                isFocusable = true
                setBackgroundResource(backgroundId)
                setOnClickListener { onSelect(label.card) }
            })
        }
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
        val scale = chartWidth(width) / 372f
        labels.forEachIndexed { index, label ->
            getChildAt(index).measure(
                MeasureSpec.makeMeasureSpec((label.target.width() * scale).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((label.target.height() * scale).toInt(), MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val scale = chartWidth(width) / 372f
        val offset = (width - chartWidth(width)) / 2f
        labels.forEachIndexed { index, label ->
            val child = getChildAt(index)
            val x = (offset + label.target.left * scale).toInt()
            val y = (label.target.top * scale).toInt()
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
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
