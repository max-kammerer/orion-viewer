package universe.constellation.orion.viewer.prefs

import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.preference.Preference
import androidx.preference.PreferenceDataStore
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceViewHolder
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.util.ColorUtil
import universe.constellation.orion.viewer.util.CustomColors

internal enum class ReadingPeriod(val modeKey: String, val colorsKey: String, val defaultMode: String, val title: Int) {
    DAY(GlobalOptions.COLOR_MODE, GlobalOptions.CUSTOM_COLORS, "CM_NORMAL", R.string.reading_day),
    NIGHT(GlobalOptions.NIGHT_COLOR_MODE, GlobalOptions.NIGHT_CUSTOM_COLORS, "CM_INVERTED", R.string.reading_night)
}

private data class Palette(var mode: String, var custom: CustomColors?) {
    fun colors(period: ReadingPeriod): CustomColors {
        if (mode != CustomColors.MODE) return ColorUtil.presetColors(mode)
        return custom ?: if (period == ReadingPeriod.NIGHT) ColorUtil.presetColors("CM_INVERTED") else CustomColors.DEFAULT
    }
}

/** Defaults use the app preferences. Both book settings and a long press edit the book's data store. */
private class Palettes(context: Context, private val store: PreferenceDataStore?) {
    private val options = (context.applicationContext as OrionApplication).options

    fun read(period: ReadingPeriod): Palette {
        val mode = if (store == null) options.getStringProperty(period.modeKey, period.defaultMode)
            else store.getString(period.modeKey, period.defaultMode)
        val pair = if (store == null) options.getStringProperty(period.colorsKey, "")
            else store.getString(period.colorsKey, "")
        return Palette(mode.orEmpty().ifEmpty { period.defaultMode }, CustomColors.parse(pair.orEmpty()))
    }

    fun save(period: ReadingPeriod, palette: Palette) {
        if (read(period) == palette) return
        val pair = palette.custom?.encode()
        if (store == null) {
            val editor = options.prefs.edit().putString(period.modeKey, palette.mode)
            if (pair != null) editor.putString(period.colorsKey, pair)
            editor.apply()
        } else {
            if (pair != null) store.putString(period.colorsKey, pair)
            store.putString(period.modeKey, palette.mode)
        }
    }
}

internal class ColorModePreference(
    context: Context,
    private val dialogs: FragmentManager,
    private val period: ReadingPeriod
) : Preference(context) {
    private val keys = context.resources.getStringArray(R.array.color_mode)
    private val names = context.resources.getStringArray(R.array.color_mode_desc)
    private val palette get() = Palettes(context, preferenceDataStore).read(period)

    init {
        key = period.modeKey
        setTitle(period.title)
        widgetLayoutResource = R.layout.color_mode_preview
        summaryProvider = SummaryProvider<ColorModePreference> {
            val current = palette
            if (current.mode == CustomColors.MODE) current.colors(period).hexPair
            else names[keys.indexOf(current.mode).coerceAtLeast(0)]
        }
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val colors = palette.colors(period)
        val sample = holder.findViewById(R.id.color_sample) as TextView
        sample.setTextColor(colors.text)
        sample.background = GradientDrawable().apply {
            setColor(colors.background)
            cornerRadius = 6 * context.resources.displayMetrics.density
            setStroke(1, 0x80808080.toInt())
        }
    }

    override fun onClick() {
        CustomColorsDialog().show(dialogs, period.modeKey)
    }

    fun refresh() = notifyChanged()
}

class CustomColorsDialog : DialogFragment() {
    private lateinit var draft: Palette

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("mode", draft.mode)
        outState.putString("colors", draft.custom?.encode())
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): AlertDialog {
        // The preference key doubles as the fragment tag and survives recreation.
        val period = ReadingPeriod.entries.first { it.modeKey == tag }
        val preference = (parentFragment as? PreferenceFragmentCompat)
            ?.findPreference<ColorModePreference>(period.modeKey)
        val store = if (preference == null) createDataStore(requireContext()) else preference.preferenceDataStore
        val palettes = Palettes(requireContext(), store)
        draft = savedInstanceState?.getString("mode")?.let {
            Palette(it, CustomColors.parse(savedInstanceState.getString("colors").orEmpty()))
        } ?: palettes.read(period)
        val keys = resources.getStringArray(R.array.color_mode)
        val builder = AlertDialog.Builder(requireContext())
        val view = layoutInflater.inflate(R.layout.custom_colors_dialog, null)
        val modes = view.findViewById<Spinner>(R.id.color_mode_picker)
        val text = view.findViewById<EditText>(R.id.text_color)
        val background = view.findViewById<EditText>(R.id.background_color)
        val preview = view.findViewById<TextView>(R.id.color_preview)
        val strip = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA)
        )
        view.findViewById<View>(R.id.color_preview_strip).background = strip
        val desaturate = view.findViewById<CheckBox>(R.id.desaturate)
        val hint = view.findViewById<TextView>(R.id.color_hint)
        val target = view.findViewById<RadioGroup>(R.id.color_target)
        val picker = view.findViewById<ColorPickerView>(R.id.color_picker)
        fun pickingText() = target.checkedRadioButtonId == R.id.pick_text_color
        val textSwatch = text.addSwatch()
        val paperSwatch = background.addSwatch()
        modes.setSelection(keys.indexOf(draft.mode).coerceAtLeast(0))
        val initial = draft.colors(period)
        text.setText(initial.textHex)
        background.setText(initial.backgroundHex)
        desaturate.isChecked = initial.desaturate

        val dialog = builder.setTitle(period.title)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.custom_colors_swap, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                palettes.save(period, draft)
                preference?.refresh()
            }
            .create()
        dialog.setOnShowListener {
            val ok = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            fun update() {
                val ink = CustomColors.parseColor(text.text.toString())
                val paper = CustomColors.parseColor(background.text.toString())
                textSwatch.setColor(ink ?: 0)
                paperSwatch.setColor(paper ?: 0)
                (if (pickingText()) ink else paper)?.let { picker.color = it }
                ok.isEnabled = ink != null && paper != null && ink != paper
                when {
                    ink == null || paper == null -> hint.setText(R.string.custom_colors_invalid)
                    ink == paper -> hint.setText(R.string.custom_colors_same)
                    else -> {
                        val matrix = if (draft.mode == CustomColors.MODE) {
                            val custom = CustomColors(ink, paper, desaturate.isChecked)
                            draft.custom = custom
                            hint.setText(if (custom.desaturate) R.string.custom_colors_gray_hint else R.string.custom_colors_hint)
                            custom.matrix()
                        } else {
                            hint.setText(R.string.custom_colors_preset)
                            ColorUtil.presetMatrix(draft.mode)
                        }
                        strip.colorFilter = matrix?.let { ColorMatrixColorFilter(it) }
                        preview.setTextColor(ink)
                        preview.setBackgroundColor(paper)
                    }
                }
            }
            // Only explicit edits turn the endpoints of a preset into a two-color filter.
            var loading = false
            fun edited() {
                if (loading) return
                if (draft.mode != CustomColors.MODE) {
                    draft.mode = CustomColors.MODE
                    modes.setSelection(keys.indexOf(draft.mode))
                }
                update()
            }
            text.doAfterTextChanged { edited() }
            background.doAfterTextChanged { edited() }
            desaturate.setOnCheckedChangeListener { _, _ -> edited() }
            modes.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>) = Unit
                override fun onItemSelected(parent: AdapterView<*>, item: View?, position: Int, id: Long) {
                    if (draft.mode == keys[position]) return
                    draft.mode = keys[position]
                    val colors = draft.colors(period)
                    loading = true
                    text.setText(colors.textHex)
                    background.setText(colors.backgroundHex)
                    desaturate.isChecked = colors.desaturate
                    loading = false
                    update()
                }
            }
            text.setOnFocusChangeListener { _, focused -> if (focused) target.check(R.id.pick_text_color) }
            background.setOnFocusChangeListener { _, focused -> if (focused) target.check(R.id.pick_background_color) }
            target.setOnCheckedChangeListener { _, _ -> update() }
            picker.setOnFocusChangeListener { v, focused ->
                if (focused) {
                    val keyboard = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    keyboard.hideSoftInputFromWindow(v.windowToken, 0)
                }
            }
            for (i in 0 until target.childCount) {
                target.getChildAt(i).setOnClickListener { picker.requestFocus() }
            }
            picker.onColorPicked = { color ->
                val field = if (pickingText()) text else background
                val hex = CustomColors.hex(color)
                if (field.text.toString() != hex) field.setText(hex)
            }
            dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
                val oldText = text.text.toString()
                text.setText(background.text.toString())
                background.setText(oldText)
            }
            update()
        }
        return dialog
    }

    private fun EditText.addSwatch() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        val size = (16 * resources.displayMetrics.density).toInt()
        setBounds(0, 0, size, size)
        setStroke(1, currentTextColor)
        setCompoundDrawables(null, null, this, null)
    }
}
