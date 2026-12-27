package universe.constellation.orion.viewer.test.espresso

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Ignore
import org.junit.Test
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.test.framework.*
import java.io.File

@Ignore("Manual screenshot capture with emulated display cutouts")
class CutoutProbe : BaseTestWithActivity(BookFile(BaseTest.SICP).toOpenIntent()) {
    private val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val dir = File(appContext.getExternalFilesDir(null), "probe204d/" + InstrumentationRegistry.getArguments().getString("variant")).apply { mkdirs() }
    private val data = File(dir,"info.tsv")
    private val changes = mutableListOf<String>()
    private fun rect(v:View):Rect {
        val pt=IntArray(2)
        v.getLocationOnScreen(pt)
        return Rect(pt[0],pt[1],pt[0]+v.width,pt[1]+v.height)
    }
    private fun Rect.str() = "$left,$top,$right,$bottom"
    private fun settle() {
        Thread.sleep(375)
        for(i in 0..200) {
            if(onActivity { a ->
                a.controller != null && a.hasWindowFocus() &&
                (a.orionApplication.idlingRes as OperationIdlingResource).res.isIdleNow
            }) {
                Thread.sleep(90)
                return
            }
            Thread.sleep(40)
        }
        error("Activity not ready")
    }
    private fun snap(name:String, wait:Boolean = true) {
        if(wait) settle()
        val row=onActivity { a ->
            val w=a.window
            val root=w.decorView
            val f=a.findViewById<View>(R.id.main_frame)
            val s=a.findViewById<ViewGroup>(R.id.orion_status_bar)
            val page=a.findViewById<View>(R.id.view)
            val menu=a.findViewById<View>(R.id.main_menu)
            val i=root.rootWindowInsets
            val bars=i.getInsets(WindowInsets.Type.systemBars())
            val cut=i.displayCutout
            val bounds=cut?.boundingRects.orEmpty()
            val collisions=mutableListOf<String>()
            fun scan(v:View) {
                if(!v.isShown) return
                if(v is ViewGroup) {
                    for(n in 0 until v.childCount) scan(v.getChildAt(n))
                } else if(bounds.any { Rect.intersects(rect(v),it) }) {
                    collisions.add(if(v.id>0) a.resources.getResourceEntryName(v.id) else "view")
                }
            }
            scan(s)
            scan(menu)
            listOf(name,rect(root).str(),bounds.joinToString(";"){it.str()},rect(f).str(),
                "${f.paddingLeft},${f.paddingTop},${f.paddingRight},${f.paddingBottom}",rect(page).str(),
                if(s.isShown) rect(s).str() else "-","${s.paddingLeft},${s.paddingTop},${s.paddingRight},${s.paddingBottom}",
                "${bars.left},${bars.top},${bars.right},${bars.bottom}",
                i.isVisible(WindowInsets.Type.statusBars()),i.isVisible(WindowInsets.Type.navigationBars()),
                collisions.joinToString(","),w.insetsController?.systemBarsBehavior,changes.joinToString(";"),
                a.controller!!.pageLayoutManager.sceneRect.toString(),a.controller!!.currentPage,
                android.provider.Settings.Secure.getInt(a.contentResolver,"navigation_mode",-1)
            ).joinToString("\t")
        }
        val shot=checkNotNull(ui.takeScreenshot())
        File(dir,"$name.png").outputStream().use { check(shot.compress(Bitmap.CompressFormat.PNG,100,it)) }
        shot.recycle()
        data.appendText(row+"\n")
        changes.clear()
    }
    private fun prefs(full:Boolean,pos:String) {
        onActivity { it.globalOptions.prefs.edit().putString("STATUS_BAR_POSITION",pos).putBoolean("FULL_SCREEN",full).commit() }
    }
    @Test fun matrix() {
        val orig=globalOptions.prefs.all
        data.writeText("")
        try {
            settle()
            onActivity { a ->
                a.controller!!.goToPage(49)
                a.findViewById<View>(R.id.view).addOnLayoutChangeListener { v,_,_,_,_,_,_,_,_ -> changes.add(rect(v).str()) }
            }
            for ((rot,mode) in listOf(0 to "portrait",1 to "landscape", 3 to "reverse")) {
                check(ui.setRotation(rot))
                Thread.sleep(870)
                settle()
                for (pos in listOf("TOP","BOTTOM")) {
                    prefs(true,pos)
                    snap("$mode-full-$pos")
                }
                prefs(true,"HIDE")
                onActivity { it.showMenu() }
                snap("$mode-full-menu")
                onActivity { it.findViewById<View>(R.id.more_menu_item).performClick() }
                snap("$mode-full-expanded")
                onActivity { it.hideMenu() }
                prefs(false,"TOP")
                snap("$mode-normal-TOP")
                prefs(false,"BOTTOM")
                snap("$mode-normal-BOTTOM")
            }
        } finally {
            ui.setRotation(0)
            ui.setRotation(-2)
            val edit=globalOptions.prefs.edit()
            for(key in listOf("FULL_SCREEN","STATUS_BAR_POSITION")) when(val value=orig[key]) {
                is Boolean -> edit.putBoolean(key,value)
                is String -> edit.putString(key,value)
                else -> edit.remove(key)
            }
            edit.commit()
        }
    }
}
