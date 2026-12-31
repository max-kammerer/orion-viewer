package universe.constellation.orion.viewer.filemanager

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.edit
import androidx.core.view.MenuCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.MutableLiveData
import androidx.viewpager.widget.ViewPager
import com.google.android.material.tabs.TabLayout
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.dpToPixels
import universe.constellation.orion.viewer.getVectorDrawable

internal class FileListControls(
    private val activity: OrionFileManagerActivityBase,
    private val drawer: ActionBarDrawerToggle,
    savedState: Bundle?
) {
    private val pager = activity.findViewById<ViewPager>(R.id.viewpager)
    private val tabs = activity.findViewById<TabLayout>(R.id.sliding_tabs)
    private val search = activity.findViewById<ImageButton>(R.id.file_search)
    private val input = activity.findViewById<EditText>(R.id.file_search_query)
    private val keyboard = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private val prefs = requireNotNull(activity.prefs)
    val folders = MutableLiveData(FileTab.FOLDERS.restore(prefs))
    val history = MutableLiveData(FileTab.HISTORY.restore(prefs))
    private fun state(tab: FileTab) = if (tab == FileTab.HISTORY) history else folders
    private val current get() = FileTab.entries[pager.currentItem]
    private var searching: FileTab? = null
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeSearch()
    }

    init {
        activity.onBackPressedDispatcher.addCallback(activity, back)
        drawer.setToolbarNavigationClickListener { closeSearch() }
        tabs.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) {
                val show = right - left >= activity.dpToPixels(112f) * tabs.tabCount
                tabs.getTabAt(0)?.icon = if (show) activity.getVectorDrawable(R.drawable.new_folder) else null
                tabs.getTabAt(1)?.icon = if (show) activity.getVectorDrawable(R.drawable.new_history) else null
            }
        }
        pager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
            override fun onPageSelected(position: Int) {
                if (searching?.ordinal != position) closeSearch()
            }
        })
        search.setOnClickListener {
            if (searching == null) startSearch(current, "") else input.text.clear()
            input.requestFocus()
            input.post { if (input.hasFocus()) keyboard.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
        }
        input.doAfterTextChanged { text ->
            val tab = searching ?: return@doAfterTextChanged
            val data = state(tab)
            data.value = data.value!!.copy(query = text.toString().trim())
        }
        input.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            keyboard.hideSoftInputFromWindow(input.windowToken, 0)
            true
        }
        activity.findViewById<View>(R.id.file_sort).setOnClickListener { showSort(it, current) }
        savedState?.getString(QUERY)?.let {
            startSearch(FileTab.entries[savedState.getInt(SEARCH_TAB)], it)
        }
    }

    fun save(out: Bundle) {
        searching?.let {
            out.putInt(SEARCH_TAB, it.ordinal)
            out.putString(QUERY, input.text.toString())
        }
    }

    private fun startSearch(tab: FileTab, query: String) {
        searching = tab
        back.isEnabled = true
        drawer.isDrawerIndicatorEnabled = false
        drawer.setHomeAsUpIndicator(activity.getVectorDrawable(R.drawable.new_back))
        activity.toolbar.setNavigationContentDescription(R.string.string_close)
        tabs.isVisible = false
        input.isVisible = true
        input.setHint(tab.hint)
        input.setText(query)
        input.setSelection(query.length)
        search.setImageResource(R.drawable.new_close)
        search.contentDescription = activity.getString(R.string.file_search_clear)
    }

    fun closeSearch() {
        val tab = searching ?: return
        searching = null
        back.isEnabled = false
        keyboard.hideSoftInputFromWindow(input.windowToken, 0)
        input.isVisible = false
        tabs.isVisible = true
        drawer.isDrawerIndicatorEnabled = true
        search.setImageResource(R.drawable.new_search)
        search.contentDescription = activity.getString(R.string.menu_search_item)
        val data = state(tab)
        data.value = data.value!!.copy(query = null)
    }

    private fun showSort(anchor: View, tab: FileTab) {
        val data = state(tab)
        val active = data.value!!
        val popup = PopupMenu(activity, anchor, Gravity.END, 0, R.style.FileManagerPopup)
        MenuCompat.setGroupDividerEnabled(popup.menu, true)
        fun select(option: FileListState) {
            prefs.edit {
                putString(tab.key, option.field.name)
                putBoolean(tab.key + "_DESC", option.descending)
            }
            data.value = option
        }
        fun item(group: Int, label: Int, checked: Boolean, option: FileListState) {
            popup.menu.add(group, label, 0, label).apply {
                isCheckable = true
                isChecked = checked
                setOnMenuItemClickListener { select(option); true }
            }
        }
        for (field in tab.fields) {
            val chosen = active.field == field
            item(1, field.label, chosen, if (chosen) active else FileListState(field, query = active.query))
        }
        item(2, active.field.ascending, !active.descending, active.copy(descending = false))
        item(2, active.field.descending, active.descending, active.copy(descending = true))
        popup.menu.setGroupCheckable(1, true, true)
        popup.menu.setGroupCheckable(2, true, true)
        popup.show()
    }

    private companion object {
        const val QUERY = "file_search_query"
        const val SEARCH_TAB = "file_search_tab"
    }
}
