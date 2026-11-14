package universe.constellation.orion.viewer.android

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Spannable
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.log
import universe.constellation.orion.viewer.prefs.OrionApplication

/**
 * Links that survive a device without a browser, as some e-ink readers are: [URLSpan] starts the
 * activity itself and the missing handler crashed the app. The link is copied instead.
 */
object SafeLinkMovementMethod : LinkMovementMethod() {

    override fun onTouchEvent(widget: TextView, buffer: Spannable, event: MotionEvent): Boolean {
        return try {
            super.onTouchEvent(widget, buffer, event)
        } catch (e: ActivityNotFoundException) {
            widget.context.onNoLinkHandler(linkAt(widget, buffer, event), e)
            true
        }
    }

    private fun linkAt(widget: TextView, buffer: Spannable, event: MotionEvent): String? {
        val layout = widget.layout ?: return null
        val x = event.x.toInt() - widget.totalPaddingLeft + widget.scrollX
        val y = event.y.toInt() - widget.totalPaddingTop + widget.scrollY
        val offset = layout.getOffsetForHorizontal(layout.getLineForVertical(y), x.toFloat())
        return buffer.getSpans(offset, offset, URLSpan::class.java).firstOrNull()?.url
    }
}

/** Opens [url] in another app, or copies it when there is none. */
fun Context.openLinkOrCopy(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        onNoLinkHandler(url, e)
    }
}

private fun Context.onNoLinkHandler(url: String?, e: Exception) {
    log("No handler for $url", e)
    (applicationContext as? OrionApplication)?.analytics?.error(e, "help screen link: $url")
    val message = if (url != null) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", url))
        getString(R.string.link_no_handler) + "\n" + getString(R.string.link_copied)
    } else {
        getString(R.string.link_no_handler)
    }
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

/** Puts [SafeLinkMovementMethod] in place of the plain one under [this], also where autoLink set it. */
fun View.useSafeLinks() {
    if (this is TextView && movementMethod is LinkMovementMethod) {
        movementMethod = SafeLinkMovementMethod
    } else if (this is ViewGroup) {
        for (i in 0 until childCount) getChildAt(i).useSafeLinks()
    }
}
