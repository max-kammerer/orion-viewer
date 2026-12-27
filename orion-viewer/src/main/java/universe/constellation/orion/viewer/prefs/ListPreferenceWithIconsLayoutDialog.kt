package universe.constellation.orion.viewer.prefs

import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.appcompat.app.AlertDialog
import androidx.preference.PreferenceDialogFragmentCompat
import universe.constellation.orion.viewer.R

//copied from ListPreferenceDialogFragmentCompat
class ListPreferenceWithIconsLayoutDialog : PreferenceDialogFragmentCompat() {
    private var mClickedDialogEntryIndex = 0

    private var mEntries: Array<CharSequence>? = null
    private var mEntryValues: Array<CharSequence>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val preference = listPreference
            check(!(preference.entries == null || preference.entryValues == null)) { "ListPreference requires an entries array and an entryValues array." }
            mClickedDialogEntryIndex = preference.findIndexOfValue(preference.value)
            mEntries = preference.entries
            mEntryValues = preference.entryValues
        } else {
            mClickedDialogEntryIndex = savedInstanceState.getInt(
                SAVE_STATE_INDEX,
                0
            )
            mEntries =
                savedInstanceState.getCharSequenceArray(SAVE_STATE_ENTRIES)
            mEntryValues = savedInstanceState.getCharSequenceArray(
                SAVE_STATE_ENTRY_VALUES
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(
            SAVE_STATE_INDEX,
            mClickedDialogEntryIndex
        )
        outState.putCharSequenceArray(
            SAVE_STATE_ENTRIES,
            mEntries
        )
        outState.putCharSequenceArray(
            SAVE_STATE_ENTRY_VALUES,
            mEntryValues
        )
    }

    private val listPreference: ListPreferenceWithIcons
        get() = getPreference() as ListPreferenceWithIcons

    override fun onPrepareDialogBuilder(builder: AlertDialog.Builder) {
        super.onPrepareDialogBuilder(builder)
        builder.setSingleChoiceItems(
            LayoutAdapter(
                requireContext(),
                R.layout.page_layout_pref,
                android.R.id.text1,
                mEntries!!,
                mEntryValues!!
            ), mClickedDialogEntryIndex
        ) { dialog, which ->
            mClickedDialogEntryIndex = which

            // Clicking on an item simulates the positive button click, and dismisses
            // the dialog.
            onClick(
                dialog,
                DialogInterface.BUTTON_POSITIVE
            )
            dialog.dismiss()
        }

        // The typical interaction for list-based dialogs is to have click-on-an-item dismiss the
        // dialog instead of the user having to press 'Ok'.
        builder.setPositiveButton(null, null)
    }

    override fun onDialogClosed(positiveResult: Boolean) {
        if (positiveResult && mClickedDialogEntryIndex >= 0) {
            val value = mEntryValues!![mClickedDialogEntryIndex].toString()
            val preference = listPreference
            if (preference.callChangeListener(value)) {
                preference.setValue(value)
            }
        }
    }

    companion object {
        private const val SAVE_STATE_INDEX = "ListPreferenceWithIconsLayoutDialog.index"

        private const val SAVE_STATE_ENTRIES = "ListPreferenceWithIconsLayoutDialog.entries"

        private const val SAVE_STATE_ENTRY_VALUES =
            "ListPreferenceWithIconsLayoutDialog.entryValues"

        fun newInstance(key: String): ListPreferenceWithIconsLayoutDialog {
            val fragment = ListPreferenceWithIconsLayoutDialog()
            val b = Bundle(1)
            b.putString(ARG_KEY, key)
            fragment.setArguments(b)
            return fragment
        }
    }


    class LayoutAdapter(
        context: Context,
        res: Int,
        textViewResourceId: Int,
        entriesText: Array<CharSequence>,
        private val entryValues: Array<CharSequence>
    ) :
        ArrayAdapter<CharSequence>(context, res, textViewResourceId, entriesText) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            super.getView(position, convertView, parent).apply {
                findViewById<NavigationPreview>(R.id.navigation_preview).bind(entryValues[position].toString())
            }

        override fun hasStableIds(): Boolean {
            return true
        }
    }
}
