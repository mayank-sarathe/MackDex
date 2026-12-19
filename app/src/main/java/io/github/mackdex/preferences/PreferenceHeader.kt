package io.github.mackdex.preferences

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.AttributeSet
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.google.android.material.button.MaterialButton
import io.github.mackdex.R

/** A row of the settings list: a coloured rounded tile with the icon, as in System Settings. */
class PreferenceHeader(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    init {
        layoutResource = R.layout.preference_header
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val iconBtn = holder.findViewById(R.id.preference_icon_btn) as MaterialButton
        iconBtn.icon = icon
        // Each section gets its own colour, picked from its name so it never changes.
        val tint = TILE_COLOURS[Math.abs((title?.toString() ?: "").hashCode()) % TILE_COLOURS.size]
        iconBtn.backgroundTintList = ColorStateList.valueOf(Color.parseColor(tint))
        iconBtn.iconTint = ColorStateList.valueOf(Color.WHITE)
    }

    private companion object {
        val TILE_COLOURS = listOf("#0A84FF", "#30B0C7", "#FF9F0A", "#BF5AF2", "#FF453A", "#32D74B", "#8E8E93", "#5E5CE6")
    }
}
