package io.github.mackdex.preferences

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout

/** Shows every [ShellLayout] as a thumbnail; tapping one switches the desktop to it. */
class LayoutPickerPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    init {
        layoutResource = R.layout.preference_layout_picker
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val row = holder.findViewById(R.id.layout_picker_row) as LinearLayout
        row.removeAllViews()
        val current = getPersistedString(ShellLayout.BAR_DOCK.id)
        val accent = TypedValue().also {
            context.theme.resolveAttribute(androidx.appcompat.R.attr.colorPrimary, it, true)
        }.data
        val inflater = LayoutInflater.from(context)
        for (layout in ShellLayout.values()) {
            val card = inflater.inflate(R.layout.layout_picker_card, row, false) as LinearLayout
            val thumbnail = LayoutThumbnailView(context, layout).apply {
                accentColor = accent
                chosen = layout.id == current
            }
            card.addView(
                thumbnail, 0,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
            card.findViewById<TextView>(R.id.layout_name).setText(nameOf(layout))
            card.findViewById<TextView>(R.id.layout_style).setText(styleOf(layout))
            card.gravity = Gravity.CENTER_HORIZONTAL
            card.contentDescription = context.getString(nameOf(layout))
            card.setOnClickListener {
                if (layout.id != getPersistedString(ShellLayout.BAR_DOCK.id)
                    && callChangeListener(layout.id)
                ) {
                    persistString(layout.id)
                    notifyChanged()
                }
            }
            row.addView(card)
        }
    }

    private fun nameOf(layout: ShellLayout) = when (layout) {
        ShellLayout.BAR_DOCK -> R.string.layout_name_bar_dock
        ShellLayout.CENTERED -> R.string.layout_name_centered
        ShellLayout.CLASSIC -> R.string.layout_name_classic
        ShellLayout.SHELF -> R.string.layout_name_shelf
    }

    private fun styleOf(layout: ShellLayout) = when (layout) {
        ShellLayout.BAR_DOCK -> R.string.layout_style_bar_dock
        ShellLayout.CENTERED -> R.string.layout_style_centered
        ShellLayout.CLASSIC -> R.string.layout_style_classic
        ShellLayout.SHELF -> R.string.layout_style_shelf
    }
}
