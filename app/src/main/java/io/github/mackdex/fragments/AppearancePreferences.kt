package io.github.mackdex.fragments

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView.OnItemClickListener
import android.widget.ArrayAdapter
import android.widget.GridView
import android.widget.ViewSwitcher
import androidx.core.widget.addTextChangedListener
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import kotlinx.coroutines.launch
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import io.github.mackdex.R
import io.github.mackdex.dialogs.DockLayoutDialog
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.ColorUtils
import androidx.core.content.edit
import androidx.core.graphics.toColorInt
import com.google.android.material.slider.LabelFormatter
import io.github.mackdex.preferences.SliderPreference
import io.github.mackdex.utils.DeviceUtils

class AppearancePreferences : ThemedPreferenceFragment() {
    private lateinit var mainColorPref: Preference
    override fun onCreatePreferences(arg0: Bundle?, arg1: String?) {
        setPreferencesFromResource(R.xml.preferences_appearance, arg1)
        mainColorPref = findPreference("theme_main_color")!!
        mainColorPref.setOnPreferenceClickListener {
            showColorPickerDialog(requireContext())
            false
        }
        findPreference<Preference>("theme")!!.setOnPreferenceChangeListener { _, newValue ->
            mainColorPref.isVisible = newValue.toString() == "custom"
            true
        }
        // Moving the size slider means the person wants a custom size: switch the list to Custom for them.
        findPreference<Preference>(io.github.mackdex.utils.ScreenScale.PERCENT_PREF)?.setOnPreferenceChangeListener { _, _ ->
            findPreference<androidx.preference.ListPreference>(io.github.mackdex.utils.ScreenScale.PREF)?.let {
                if (it.value != io.github.mackdex.utils.ScreenScale.CUSTOM) it.value = io.github.mackdex.utils.ScreenScale.CUSTOM
            }
            true
        }
        val dockAlpha = findPreference<SliderPreference>("dock_background_alpha")!!
        dockAlpha.setOnDialogShownListener(object : SliderPreference.OnDialogShownListener {
            override fun onDialogShown() {
                val slider = dockAlpha.slider
                slider.isTickVisible = false
                slider.labelBehavior = LabelFormatter.LABEL_GONE
                slider.stepSize = 1f
                slider.value =
                    dockAlpha.sharedPreferences!!.getInt(dockAlpha.key, 255).toFloat()
                slider.valueFrom = 10f
                slider.valueTo = 255f
                slider.addOnChangeListener { _, value, _
                    ->
                    dockAlpha.sharedPreferences!!.edit {
                        putInt(dockAlpha.key, value.toInt())
                    }
                }
            }
        })
        mainColorPref.isVisible =
            mainColorPref.sharedPreferences!!.getString("theme", "dark") == "custom"
        findPreference<Preference>("tint_indicators")!!.isVisible =
            AppUtils.isSystemApp(requireContext(), requireContext().packageName) || DeviceUtils.hasShizukuPermission()

        // Each Spotlight source needs a permission; turning it on grants it through Shizuku.
        val pkg = requireContext().packageName
        val grants = mapOf(
            "spotlight_contacts" to listOf("pm grant $pkg android.permission.READ_CONTACTS"),
            "spotlight_files" to listOf(
                "pm grant $pkg android.permission.READ_MEDIA_IMAGES",
                "pm grant $pkg android.permission.READ_MEDIA_VIDEO",
                "pm grant $pkg android.permission.READ_MEDIA_AUDIO",
                "appops set $pkg MANAGE_EXTERNAL_STORAGE allow"
            ),
            "spotlight_recents" to listOf("appops set $pkg GET_USAGE_STATS allow")
        )
        for ((key, commands) in grants) findPreference<Preference>(key)!!
            .setOnPreferenceChangeListener { _, newValue ->
                if (newValue == true) viewLifecycleOwner.lifecycleScope.launch {
                    val failed = commands.any { io.github.mackdex.privileged.ShizukuManager.exec(it).exitCode != 0 }
                    if (failed) android.widget.Toast.makeText(
                        requireContext(), R.string.spotlight_grant_failed, android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                true
            }

        findPreference<Preference>("dock_layout")!!.setOnPreferenceClickListener {
            DockLayoutDialog(requireContext())
            false
        }
    }

    private fun showColorPickerDialog(context: Context) {
        val dialog = MaterialAlertDialogBuilder(context)
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_color_picker, null)
        val colorPreview = view.findViewById<View>(R.id.color_preview)
        val colorHexEt = view.findViewById<TextInputEditText>(R.id.color_hex_et)
        val alphaSb = view.findViewById<Slider>(R.id.color_alpha_sb)
        val redSb = view.findViewById<Slider>(R.id.color_red_sb)
        val greenSb = view.findViewById<Slider>(R.id.color_green_sb)
        val blueSb = view.findViewById<Slider>(R.id.color_blue_sb)
        val viewSwitcher = view.findViewById<ViewSwitcher>(R.id.colors_view_switcher)
        val toggleGroup = view.findViewById<MaterialButtonToggleGroup>(R.id.colors_btn_toggle)
        colorHexEt.addTextChangedListener { text ->
            val hexColor = text.toString()
            var color = -1
            if (hexColor.length == 7 && ColorUtils.toColor(hexColor)?.also { color = it } != null) {
                colorPreview.background.setColorFilter(color, PorterDuff.Mode.SRC_ATOP)
                redSb.value = Color.red(color).toFloat()
                greenSb.value = Color.green(color).toFloat()
                blueSb.value = Color.blue(color).toFloat()
            } else colorHexEt.error = getString(R.string.invalid_color)

        }
        alphaSb.addOnChangeListener { _, value, _ -> colorPreview.background.alpha = value.toInt() }
        val onChangeListener = Slider.OnChangeListener { _, _, fromUser ->
            if (fromUser) colorHexEt.setText(
                ColorUtils.toHexColor(
                    Color.rgb(redSb.value.toInt(), greenSb.value.toInt(), blueSb.value.toInt())
                )
            )
        }
        redSb.addOnChangeListener(onChangeListener)
        greenSb.addOnChangeListener(onChangeListener)
        blueSb.addOnChangeListener(onChangeListener)
        dialog.setNegativeButton(R.string.cancel, null)
        dialog.setPositiveButton(R.string.ok) { _, _ ->
            val color = colorHexEt.text.toString()
            if (ColorUtils.toColor(color) != null) {
                mainColorPref.sharedPreferences!!.edit {
                    putString(mainColorPref.key, color)
                    putInt("theme_main_alpha", alphaSb.value.toInt())
                }
            }
        }
        alphaSb.value = mainColorPref.sharedPreferences!!.getInt("theme_main_alpha", 255).toFloat()
        val hexColor = mainColorPref.sharedPreferences!!.getString(mainColorPref.key, "#212121")
        colorHexEt.setText(hexColor)
        val presetsGv = view.findViewById<GridView>(R.id.presets_gv)
        presetsGv.adapter =
            HexColorAdapter(context, context.resources.getStringArray(R.array.default_color_values))
        presetsGv.onItemClickListener = OnItemClickListener { adapterView, _, position, _ ->
            colorHexEt.setText(adapterView.getItemAtPosition(position).toString())
            toggleGroup.check(R.id.custom_button)
            viewSwitcher.showNext()
        }
        view.findViewById<View>(R.id.custom_button)
            .setOnClickListener { viewSwitcher.showPrevious() }
        view.findViewById<View>(R.id.presets_button).setOnClickListener { viewSwitcher.showNext() }
        dialog.setView(view)
        dialog.show()
    }

    internal class HexColorAdapter(private val context: Context, colors: Array<String>) :
        ArrayAdapter<String>(context, R.layout.color_entry, colors) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            var convertView = convertView
            if (convertView == null) convertView =
                LayoutInflater.from(context).inflate(R.layout.color_entry, null)
            convertView!!.findViewById<View>(R.id.color_entry_iv).background
                .setColorFilter(getItem(position)!!.toColorInt(), PorterDuff.Mode.SRC_ATOP)
            return convertView
        }
    }
}
