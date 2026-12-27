package universe.constellation.orion.viewer.prefs

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager

/** Saturation and brightness above a hue strip. The HEX fields provide keyboard input. */
class ColorPickerView(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val hsv = FloatArray(3)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spectrum = intArrayOf(
        Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED
    )
    private var saturation: Shader? = null
    private var brightness: Shader? = null
    private var hue: Shader? = null
    private var draggingHue = false
    private val leftEdge = 10 * dp
    private val span get() = width - 2 * leftEdge
    private val fieldHeight get() = height - 58 * dp
    private val hueY get() = height - 24 * dp
    var onColorPicked: ((Int) -> Unit)? = null

    init {
        setOnFocusChangeListener { _, focused ->
            if (focused) {
                val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                keyboard.hideSoftInputFromWindow(windowToken, 0)
            }
        }
    }

    var color: Int
        get() = Color.HSVToColor(hsv)
        set(value) {
            // A live HEX update can echo the picked color. Keep the precise handle position.
            if (value == color) return
            val oldHue = hsv[0]
            Color.colorToHSV(value, hsv)
            if (hsv[1] == 0f) hsv[0] = oldHue
            updateSaturation()
            invalidate()
        }

    private fun updateSaturation() {
        if (span <= 0) return
        val pure = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        saturation = LinearGradient(0f, 0f, span, 0f, Color.WHITE, pure, Shader.TileMode.CLAMP)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (span <= 0 || fieldHeight <= 0) return
        updateSaturation()
        brightness = LinearGradient(0f, 0f, 0f, fieldHeight, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
        hue = LinearGradient(0f, 0f, span, 0f, spectrum, null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        if (span <= 0 || fieldHeight <= 0) return
        canvas.save()
        canvas.translate(leftEdge, 10 * dp)
        paint.style = Paint.Style.FILL
        paint.shader = saturation
        canvas.drawRect(0f, 0f, span, fieldHeight, paint)
        paint.shader = brightness
        canvas.drawRect(0f, 0f, span, fieldHeight, paint)
        paint.shader = hue
        val center = hueY - 10 * dp
        canvas.drawRect(0f, center - 7 * dp, span, center + 7 * dp, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        marker(canvas, hsv[1] * span, (1 - hsv[2]) * fieldHeight)
        marker(canvas, hsv[0] / 360 * span, center)
        canvas.restore()
    }

    private fun marker(canvas: Canvas, x: Float, y: Float) {
        paint.color = Color.BLACK
        paint.strokeWidth = 4 * dp
        canvas.drawCircle(x, y, 8 * dp, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = 2 * dp
        canvas.drawCircle(x, y, 8 * dp, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (span <= 0 || fieldHeight <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestFocus()
                parent.requestDisallowInterceptTouchEvent(true)
                draggingHue = event.y >= height - 48 * dp
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> Unit
            else -> return true
        }
        val x = ((event.x - leftEdge) / span).coerceIn(0f, 1f)
        if (draggingHue) {
            hsv[0] = x * 360
            updateSaturation()
        } else {
            hsv[1] = x
            hsv[2] = 1 - ((event.y - 10 * dp) / fieldHeight).coerceIn(0f, 1f)
        }
        invalidate()
        onColorPicked?.invoke(color)
        if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
