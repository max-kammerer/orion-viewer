
package universe.constellation.orion.viewer.view

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.vectordrawable.graphics.drawable.VectorDrawableCompat
import universe.constellation.orion.viewer.OrionBookListener
import universe.constellation.orion.viewer.OrionViewerActivity
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.prefs.OffPageBackground
import universe.constellation.orion.viewer.util.ColorUtil
import androidx.core.graphics.drawable.toDrawable

@SuppressLint("UseCompatLoadingForDrawables")
class FullScene(private val scene: ViewGroup, val drawView: OrionDrawScene, statusBar: ViewGroup, val context: OrionViewerActivity) : OrionBookListener {

    val statusBarHelper = StatusBar(scene, statusBar, context)

    val colorStuff = ColorStuff()

    init {
        val drawable = VectorDrawableCompat.create(context.resources, R.drawable.loading, context.theme)
            ?: ContextCompat.getColor(context, R.color.orion_orange).toDrawable()
        DrawableCompat.setTint(drawable, ContextCompat.getColor(context, R.color.orion_orange))
        drawView.init(colorStuff, statusBarHelper, drawable)
    }

    override fun onNewBook(title: String?, pageCount: Int) {
        statusBarHelper.onNewBook(title, pageCount)
    }

    fun setColorMatrix(colorMatrix: FloatArray?) {
        colorStuff.setColorMatrix(colorMatrix)
        updateBackground()
    }

    fun updateBackground() {
        val options = context.globalOptions
        val matrix = colorStuff.colorMatrix
        val background = options.offPageBackground(options.nightReading).color(matrix)
        scene.setBackgroundColor(background)
        val ink = ColorUtil.transformColor(Color.BLACK, matrix)
        statusBarHelper.setColor(OffPageBackground.readableInk(ink, background))
    }
}
