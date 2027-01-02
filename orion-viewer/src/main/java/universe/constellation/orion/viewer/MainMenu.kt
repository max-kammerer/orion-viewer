package universe.constellation.orion.viewer

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.View
import android.view.View.INVISIBLE
import android.view.View.VISIBLE
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.descendants
import androidx.core.widget.ImageViewCompat
import com.google.android.material.color.MaterialColors
import universe.constellation.orion.viewer.view.CutoutPadding
import kotlin.math.ceil

internal fun readingModeActionIcon(nightReading: Boolean) =
    if (nightReading) R.drawable.reading_day else R.drawable.reading_night

class MainMenu(private val mainMenu: View, val activity: OrionViewerActivity) {

    internal val cutoutPadding by lazy {
        listOf(R.id.menu_top_actions, R.id.menu_top_extra, R.id.menu_botton_actions_all)
            .map { CutoutPadding(mainMenu.findViewById(it)) }
    }

    private val pageSeeker = mainMenu.findViewById<SeekBar>(R.id.page_picker_seeker)!!
    private val pageCount = mainMenu.findViewById<TextView>(R.id.page_count)!!
    private val curPage = mainMenu.findViewById<TextView>(R.id.cur_page)!!
    private val topExtraPanel = mainMenu.findViewById<ViewGroup>(R.id.menu_top_extra)!!
    private val dayNight = mainMenu.findViewById<ImageView>(R.id.day_night_menu_item)

    init {
        initImageViewActions(mainMenu, R.id.menu_top_actions)
        initImageViewActions(topExtraPanel)
        initImageViewActions(mainMenu, R.id.menu_botton_actions)

        mainMenu.findViewById<LinearLayout>(R.id.menu_middle_part).setOnClickListener {
            hideMenu()
        }

        mainMenu.findViewById<View>(R.id.menu_top_actions).setOnClickListener {}
        mainMenu.findViewById<View>(R.id.menu_botton_actions_all).setOnClickListener {}

        setupPanels()
        mainMenu.findViewById<View>(R.id.page_position).setOnClickListener {
            hideMenu()
            activity.doMenuAction(R.id.goto_menu_item)
        }

        val minus = mainMenu.findViewById<ImageView>(R.id.page_picker_minus)
        val plus = mainMenu.findViewById<ImageView>(R.id.page_picker_plus)
        initPageNavControls(activity, pageSeeker, minus, plus, curPage, PageNumbering::sheetLabel)
    }

    private fun setupPanels() {
        val iconColor = MaterialColors.getColor(mainMenu, R.attr.newMenuTint)
        val ink = activity.globalOptions.applicationTheme == "E_INK"
        val panelColor = MaterialColors.getColor(mainMenu, R.attr.newMenuBackground)
        val border = TypedValue()
        val themed = activity.theme.resolveAttribute(R.attr.readerPanelBorder, border, true)
        val lineColor = if (themed) border.data else MaterialColors.layer(panelColor, iconColor, 0.22f)
        val stroke = activity.dpToPixels(1f)
        ViewCompat.setBackground(topExtraPanel, GradientDrawable().apply {
            setColor(panelColor)
            setStroke(stroke, lineColor)
            if (!ink) cornerRadius = activity.dpToPixels(12f).toFloat()
        })
        if (!ink) ViewCompat.setElevation(topExtraPanel, activity.dpToPixels(4f).toFloat())

        val more = mainMenu.findViewById<ImageView>(R.id.more_menu_item)
        val selected = intArrayOf(android.R.attr.state_selected)
        val normal = intArrayOf()
        val accent = if (themed) MaterialColors.getColor(mainMenu, R.attr.colorAccent) else iconColor
        val highlight = GradientDrawable().apply {
            if (!ink) cornerRadius = activity.dpToPixels(24f).toFloat()
            setColor(if (ink) iconColor else MaterialColors.layer(panelColor, accent, 0.12f))
        }
        ViewCompat.setBackground(more, StateListDrawable().apply {
            addState(selected, highlight)
            addState(normal, more.background)
        })
        ImageViewCompat.setImageTintList(more, ColorStateList(
            arrayOf(selected, normal), intArrayOf(if (ink) panelColor else accent, iconColor)
        ))

        // The frame extends into the gaps, so its overhang counts toward the 8dp spacing.
        val side = activity.dpToPixels(3f)
        val padding = activity.dpToPixels(8f) - side
        val vertical = activity.dpToPixels(8f)
        val outline = if (ink) iconColor else MaterialColors.layer(panelColor, iconColor, 0.48f)
        fun pageFrame(active: Boolean) = GradientDrawable().apply {
            setStroke(stroke, outline)
            if (!ink) cornerRadius = activity.dpToPixels(9f).toFloat()
            if (active) setColor(MaterialColors.layer(panelColor, iconColor, 0.16f))
        }
        val frame = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pageFrame(true))
            addState(intArrayOf(android.R.attr.state_focused), pageFrame(true))
            addState(normal, pageFrame(false))
        }
        val position = mainMenu.findViewById<View>(R.id.page_position)
        ViewCompat.setBackground(position, InsetDrawable(frame, -side, vertical, -side, vertical))
        position.setPadding(padding, 0, padding, 0)

        val bottom = mainMenu.findViewById<LinearLayout>(R.id.menu_botton_actions_all)
        bottom.dividerDrawable = GradientDrawable().apply {
            setColor(lineColor)
            setSize(-1, stroke)
        }
        bottom.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    }

    private fun initImageViewActions(view: View, id: Int) {
        val panel = view.findViewById<ViewGroup>(id)
        initImageViewActions(panel)
    }

    private fun initImageViewActions(panel: ViewGroup) {
        for (child in panel.descendants.filterIsInstance<ImageView>()) {
            child.setOnClickListener { processClick(it.id) }
        }
    }

    private fun processClick(viewId: Int) {
        if (viewId == R.id.more_menu_item) {
            val newVisibility =
                when(topExtraPanel.visibility) {
                    VISIBLE -> INVISIBLE
                    else -> VISIBLE
                }
            topExtraPanel.visibility = newVisibility
            mainMenu.findViewById<View>(viewId).isSelected = newVisibility == VISIBLE
        } else {
            hideMenu()
            activity.doMenuAction(viewId)
        }
    }

    fun hideMenu() {
        mainMenu.visibility = View.INVISIBLE
    }

    fun updateReadingMode() {
        val night = activity.globalOptions.nightReading
        dayNight.setImageResource(readingModeActionIcon(night))
        dayNight.contentDescription = activity.getString(if (night) R.string.switch_to_day else R.string.switch_to_night)
    }

    fun showMenu() {
        val controller = activity.controller
        dayNight.isEnabled = controller != null
        updateReadingMode()
        initPageNavigationValues(controller, pageSeeker, pageCount)
        if (controller != null) {
            val numbering = controller.pageNumbering
            curPage.text = numbering.sheetLabel(controller.currentPage)
            // Reserve the last sheet's digits so dragging past 9 or 99 keeps the slider steady.
            curPage.minWidth = ceil(curPage.paint.measureText(numbering.sheetLabel(pageSeeker.max))).toInt()
        }
        mainMenu.visibility = VISIBLE
    }
}

fun initPageNavigationValues(
    controller: Controller?,
    pageSeeker: SeekBar,
    pageCount: TextView,
    setTextAction: TextView.(lastPageLabel: String) -> Unit = { text = it }
) {
    if (controller != null) {
        pageSeeker.max = controller.pageCount - 1
        pageSeeker.progress = controller.currentPage
        val numbering = controller.pageNumbering
        pageCount.setTextAction(numbering.label(numbering.lastOn(controller.pageCount - 1)))
    } else {
        pageSeeker.max = 1
        pageSeeker.progress = 1
        pageCount.text = "1"
    }
}

fun initPageNavControls(
    activity: OrionViewerActivity,
    pageSeeker: SeekBar,
    minus: View,
    plus: View,
    curPage: TextView,
    /** The text for the 0-based document page under the seeker; an editable field takes a single number. */
    pageLabel: PageNumbering.(docPage: Int) -> String = { label(firstOn(it)) },
    setTextAction: TextView.(pageLabel: String) -> Unit = {
        text = it
    },
    /* A series of steps by default: only the place it started from goes into the history. */
    openPage: (pageNum: Int) -> Unit = { activity.controller?.goToPage(it, NavKind.STEP) }
) {
    pageSeeker.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) {
                openPage(progress)
            }
            val numbering = activity.controller?.pageNumbering ?: PageNumbering()
            curPage.setTextAction(numbering.pageLabel(progress))
        }

        override fun onStartTrackingTouch(seekBar: SeekBar?) {}

        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    })


    minus.setOnClickListener {
        if (pageSeeker.progress - 1 >= 0) {
            pageSeeker.progress -= 1
            openPage(pageSeeker.progress)
        }
    }

    plus.setOnClickListener {
        if (pageSeeker.progress + 1 <= pageSeeker.max) {
            pageSeeker.progress += 1
            openPage(pageSeeker.progress)
        }
    }
}
