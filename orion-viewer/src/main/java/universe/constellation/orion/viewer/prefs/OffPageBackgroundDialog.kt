package universe.constellation.orion.viewer.prefs

import android.content.DialogInterface
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import universe.constellation.orion.viewer.LastPageInfo
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.util.ColorUtil
import universe.constellation.orion.viewer.util.CustomColors

class OffPageBackgroundDialog : DialogFragment() {
    private lateinit var day: Section
    private lateinit var night: Section

    override fun onCreateDialog(savedInstanceState: Bundle?): AlertDialog {
        val app = requireContext().applicationContext as OrionApplication
        val options = app.options
        val book = app.currentBookParameters ?: LastPageInfo().apply { initColors(options) }
        val view = layoutInflater.inflate(R.layout.off_page_background_dialog, null)
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(R.string.off_page_background)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                options.prefs.edit()
                    .putString(GlobalOptions.DAY_BACKGROUND, day.value().encode())
                    .putString(GlobalOptions.NIGHT_BACKGROUND, night.value().encode())
                    .apply()
            }
            .create()

        fun validate() {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = day.valid && night.valid
        }
        day = Section(view.findViewById(R.id.day_background), R.string.reading_day,
            options.offPageBackground(false), ColorUtil.getColorMode(book, false),
            savedInstanceState?.getBundle(GlobalOptions.DAY_BACKGROUND), ::validate)
        night = Section(view.findViewById(R.id.night_background), R.string.reading_night,
            options.offPageBackground(true), ColorUtil.getColorMode(book, true),
            savedInstanceState?.getBundle(GlobalOptions.NIGHT_BACKGROUND), ::validate)
        dialog.setOnShowListener { validate() }
        return dialog
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(GlobalOptions.DAY_BACKGROUND, day.save())
        outState.putBundle(GlobalOptions.NIGHT_BACKGROUND, night.save())
    }

    private class Section(
        root: View, title: Int, initial: OffPageBackground, private val matrix: FloatArray?,
        state: Bundle?, validate: () -> Unit
    ) {
        private val auto = root.findViewById<CheckBox>(R.id.background_auto)
        private val slider = root.findViewById<SeekBar>(R.id.background_amount)
        private val input = root.findViewById<EditText>(R.id.background_color)
        private val picker = root.findViewById<ColorPickerView>(R.id.color_picker)
        private val swatch = root.findViewById<TextView>(R.id.background_swatch)
        private val percent = root.findViewById<TextView>(R.id.background_percent)
        private val sample = GradientDrawable().apply {
            cornerRadius = 6 * root.resources.displayMetrics.density
            setStroke(1, 0x80808080.toInt())
        }

        val valid get() = auto.isChecked || CustomColors.parseColor(input.text.toString()) != null

        fun value() = OffPageBackground(slider.progress,
            if (auto.isChecked) null else CustomColors.parseColor(input.text.toString()))

        fun save() = Bundle().apply {
            putBoolean("auto", auto.isChecked)
            putInt("percent", slider.progress)
            putString("hex", input.text.toString())
        }

        init {
            // The two copies of the section share view IDs, so save their drafts separately.
            root.isSaveFromParentEnabled = false
            root.findViewById<TextView>(R.id.background_title).setText(title)
            slider.contentDescription = root.resources.getString(title)
            input.contentDescription = root.resources.getString(title)
            swatch.background = sample
            slider.progress = state?.getInt("percent") ?: initial.percent
            auto.isChecked = state?.getBoolean("auto") ?: (initial.custom == null)
            input.setText(state?.getString("hex") ?: initial.custom?.let(CustomColors::hex))
            val controls = root.findViewById<View>(R.id.background_automatic_controls)

            fun update() {
                val automatic = auto.isChecked
                controls.isVisible = automatic
                picker.isVisible = !automatic
                input.isVisible = !automatic
                percent.text = root.resources.getString(R.string.off_page_percent, slider.progress)
                val value = value()
                if (!automatic && value.custom == null) {
                    input.error = root.resources.getString(R.string.custom_colors_invalid)
                    return
                }
                input.error = null
                val color = value.color(matrix)
                sample.setColor(color)
                swatch.text = CustomColors.hex(color)
                swatch.setTextColor(OffPageBackground.readableInk(Color.BLACK, color))
                if (!automatic) picker.color = color
            }
            update()
            auto.setOnCheckedChangeListener { _, checked ->
                if (!checked && input.text.isEmpty()) input.setText(swatch.text)
                update()
                validate()
            }
            swatch.setOnClickListener {
                if (auto.isChecked) {
                    input.setText(swatch.text)
                    auto.isChecked = false
                }
                input.requestFocus()
                input.selectAll()
            }
            input.doAfterTextChanged {
                update()
                validate()
            }
            picker.onColorPicked = { color ->
                val hex = CustomColors.hex(color)
                if (input.text.toString() != hex) input.setText(hex)
            }
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) = update()
                override fun onStartTrackingTouch(view: SeekBar) = Unit
                override fun onStopTrackingTouch(view: SeekBar) = Unit
            })
        }
    }
}
