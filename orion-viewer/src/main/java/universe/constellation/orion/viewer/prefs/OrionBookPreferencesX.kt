package universe.constellation.orion.viewer.prefs

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import android.os.Bundle
import android.text.InputType
import android.widget.TextView
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.preference.PreferenceViewHolder
import universe.constellation.orion.viewer.PageNumbering
import universe.constellation.orion.viewer.OrionBaseActivity
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.R.array.*
import universe.constellation.orion.viewer.R.string.*
import universe.constellation.orion.viewer.android.DSLPreferenceFragment
import universe.constellation.orion.viewer.prefs.BookPreferenceKeyX.*
import universe.constellation.orion.viewer.prefs.GlobalOptions.Companion.DEFAULT_DICTIONARY


class OrionBookPreferencesActivityX : OrionBaseActivity() {
    @SuppressLint("MissingSuperCall")
    override fun onCreate(savedInstanceState: Bundle?) {
        onOrionCreate(savedInstanceState, R.layout.activity_with_fragment, true, true)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(R.id.settings_container, OrionBookPreferencesFragment())
                .commit()
        }
    }
}

private class ContrastPreference(context: Context) : ListPreference(context) {
    init {
        widgetLayoutResource = R.layout.contrast_value
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        (holder.findViewById(R.id.contrast_value) as TextView).text = entry
    }
}

class OrionBookPreferencesFragment : DSLPreferenceFragment() {

    private val onSharedPreferenceChangeListener: OnSharedPreferenceChangeListener =
        OnSharedPreferenceChangeListener { preference, key ->
            val context = context ?: return@OnSharedPreferenceChangeListener
            if (preference == null) return@OnSharedPreferenceChangeListener
            // Inherited palettes are resolved when used. Never copy a global change into the book.
            if (ReadingPeriod.entries.any { it.owns(key) }) return@OnSharedPreferenceChangeListener
            if (BookPreferenceKeyX.key2Operation[key] != null) {
                val dataStore = createDataStore(context)
                //seek bars and the page layout store ints, lists strings
                when (val value = preference.all[key]) {
                    is Int -> dataStore.putInt(key, value)
                    else -> dataStore.putString(key, value as String?)
                }
            }
        }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val isGeneral = requireActivity() is OrionPreferenceActivityX

        if (!isGeneral) {
            preferenceManager.preferenceDataStore = createDataStore(requireContext())
        }

        rootScreen(requireContext(), isGeneral) {
            this.isIconSpaceReserved = false
            bookPreferences(this, isGeneral)
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        val isGeneral = requireActivity() is OrionPreferenceActivityX
        if (isGeneral) {
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(onSharedPreferenceChangeListener)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        val isGeneral = requireActivity() is OrionPreferenceActivityX
        if (isGeneral) {
            preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(onSharedPreferenceChangeListener)
        }
    }

    companion object {
        /**
         * The book stores [PageNumbering.offset], but the user is asked for the number printed on
         * the page being read: no arithmetic, and it stays right for scanned spreads.
         */
        private fun DSLPreferenceFragment.pageNumberingPreferences(group: PreferenceGroup) {
            val app = requireContext().applicationContext as OrionApplication
            val store = createDataStore(requireContext())

            fun docPage() = app.viewActivity?.controller?.currentPage ?: app.currentBookParameters?.pageNumber ?: 0
            fun numbering(pagesPerSheet: Int = store.getInt(PAGES_PER_SHEET.prefKey, 1)) =
                PageNumbering(store.getInt(LOGICAL_PAGE_OFFSET.prefKey, 0), pagesPerSheet)
            fun refreshNumberingSummary() {
                //setting the provider is the public way to make the preference re-read it
                findPreference<EditTextPreference>(LOGICAL_PAGE_OFFSET.prefKey)?.let { it.summaryProvider = it.summaryProvider }
            }

            with(group) {
                list {
                    key = PAGES_PER_SHEET.prefKey
                    title = pref_book_pages_per_sheet.stringRes
                    summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
                    dialogTitle = pref_book_pages_per_sheet.stringRes
                    setDefaultValue("1")

                    entries = arrayOf(pref_book_pages_per_sheet_one.stringRes, pref_book_pages_per_sheet_two.stringRes)
                    entryValues = arrayOf("1", "2")

                    setOnPreferenceChangeListener { _, newValue ->
                        val old = numbering()
                        val new = numbering((newValue as String).toInt())
                        if (old.offset != 0 && old.isSpread != new.isSpread) {
                            //the offset counts book pages: keep the numbers the user has set up for the current page
                            store.putInt(LOGICAL_PAGE_OFFSET.prefKey, new.offsetFor(docPage(), old.firstOn(docPage())))
                        }
                        //the new value is stored after the listener
                        view?.post { refreshNumberingSummary() }
                        true
                    }
                }

                preference(EditTextPreference(context)) {
                    key = LOGICAL_PAGE_OFFSET.prefKey
                    //the field takes a printed page number, the offset behind it is stored by the listener
                    isPersistent = false
                    title = pref_book_page_numbering.stringRes
                    dialogTitle = pref_book_page_numbering.stringRes
                    dialogMessage = pref_book_page_numbering_message.stringRes
                    summaryProvider = Preference.SummaryProvider<EditTextPreference> {
                        getString(pref_book_page_numbering_desc, numbering().sheetLabel(docPage()), docPage() + 1)
                    }

                    setOnBindEditTextListener { editText ->
                        editText.inputType = InputType.TYPE_CLASS_NUMBER
                        editText.setText(numbering().firstOn(docPage()).takeIf { it >= 1 }?.toString() ?: "")
                        editText.selectAll()
                    }

                    setOnPreferenceChangeListener { _, newValue ->
                        val text = (newValue as String).trim()
                        val printedNumber = text.toIntOrNull()
                        if (text.isEmpty() || printedNumber != null) {
                            store.putInt(
                                LOGICAL_PAGE_OFFSET.prefKey,
                                if (printedNumber == null) 0 else numbering().offsetFor(docPage(), printedNumber)
                            )
                            refreshNumberingSummary()
                        }
                        false
                    }
                }
            }
        }

        fun DSLPreferenceFragment.bookPreferences(preferenceScreen: PreferenceScreen, isGeneral: Boolean) {

            val selectedEntry = ListPreference.SimpleSummaryProvider.getInstance()

            preferenceScreen.category {
                title = pref_category_page.stringRes

                list {
                    key = SCREEN_ORIENTATION.prefKey
                    title = pref_screen_orientation.stringRes
                    if (isGeneral) summary = pref_screen_orientation_desc.stringRes
                    else summaryProvider = selectedEntry
                    dialogTitle = title
                    setDefaultValue("DEFAULT")

                    entries = screen_orientation_full_desc.stringArray.apply {
                        if (!isGeneral) this[0] = orientation_default_rotation.stringRes
                    }
                    entryValues = screen_orientation_full.stringArray
                }

                if (isGeneral) {
                    list {
                        key = ZOOM.prefKey
                        title = pref_bookDefaultZoom.stringRes
                        summaryProvider = selectedEntry
                        dialogTitle = title
                        setDefaultValue("0")

                        entries = default_zoom_option_desc.stringArray
                        entryValues = default_zoom_option.stringArray
                    }
                }
            }

            preferenceScreen.category {
                title = pref_category_tap_navigation.stringRes

                intListWithIcons {
                    key = PAGE_LAYOUT.prefKey
                    title = menu_navigation_text.stringRes
                    isSingleLineTitle = false
                    dialogTitle = title
                    setDefaultValue("0")
                    entries = page_layout_desc.stringArray
                    entryValues = page_layout_values.stringArray
                }

                listWithIcons {
                    key = WALK_ORDER.prefKey
                    title = pref_walk_order.stringRes
                    dialogTitle = title
                    setDefaultValue(ABCD.stringRes)
                    entries = walk_orders_desc.stringArray
                    entryValues = walk_orders.stringArray
                }
            }

            preferenceScreen.category {
                title = pref_category_colors.stringRes

                for (period in ReadingPeriod.entries) {
                    preference(ColorModePreference(context, childFragmentManager, period)) {}
                }

                preference(ContrastPreference(context)) {
                    key = CONTRAST.prefKey
                    title = pref_book_contrast.stringRes
                    dialogTitle = title

                    val values = Array(17) { index ->
                        when {
                            index <= 5 -> 10 + index * 15
                            index <= 12 -> 100 + (index - 6) * 50
                            else -> 500 + (index - 12) * 100
                        }.toString()
                    }

                    entries = values
                    entryValues = values
                    setDefaultValue("100")
                }
            }

            if (isGeneral) {
                preferenceScreen.category {
                    title = pref_default_crop.stringRes

                    listOf(
                        GlobalOptions.DEFAULT_CROP_LEFT to crop_left,
                        GlobalOptions.DEFAULT_CROP_RIGHT to crop_right,
                        GlobalOptions.DEFAULT_CROP_TOP to crop_top,
                        GlobalOptions.DEFAULT_CROP_BOTTOM to crop_bottom,
                    ).forEach { (cropKey, name) ->
                        seekBar {
                            key = cropKey
                            title = name.stringRes
                            showSeekBarValue = true
                            min = 0
                            max = GlobalOptions.DEFAULT_CROP_MAX
                            setDefaultValue(0)
                        }
                    }
                }
            } else {
                preferenceScreen.category {
                    title = pref_book_logical_pages.stringRes
                    pageNumberingPreferences(this)
                }
            }

            preferenceScreen.category {
                title = pref_category_add_parameters.stringRes

                list {
                    key = DICTIONARY.prefKey
                    title = pref_dictionary.stringRes
                    summaryProvider = selectedEntry
                    dialogTitle = title
                    if (isGeneral) {
                        setDefaultValue(DEFAULT_DICTIONARY)
                        entries = dictionaries_desc.stringArray
                        entryValues = dictionaries.stringArray
                    } else {
                        setDefaultValue("DEFAULT")
                        entries = arrayOf(orientation_default.stringRes, *dictionaries_desc.stringArray)
                        entryValues = arrayOf("DEFAULT", *dictionaries.stringArray)
                    }
                }

                if (!isGeneral) {
                    seekBar {
                        key = THRESHOLD.prefKey
                        title = pref_book_threshold.stringRes
                        showSeekBarValue = true
                        min = 1
                        max = 255
                        setDefaultValue(255)
                    }
                }
            }
        }
    }
}
