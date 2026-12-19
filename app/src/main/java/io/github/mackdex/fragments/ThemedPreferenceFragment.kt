package io.github.mackdex.fragments

import android.view.ViewGroup
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroupAdapter
import androidx.preference.PreferenceScreen
import androidx.preference.PreferenceViewHolder
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.desktop.ShellTheme

/** Base of every settings screen: draws the rows as cards in the style of the active desktop layout. */
abstract class ThemedPreferenceFragment : PreferenceFragmentCompat() {
    override fun onCreateAdapter(preferenceScreen: PreferenceScreen): RecyclerView.Adapter<*> {
        val theme = ShellTheme.current(requireContext())
        return object : PreferenceGroupAdapter(preferenceScreen) {
            override fun onBindViewHolder(holder: PreferenceViewHolder, position: Int) {
                super.onBindViewHolder(holder, position)
                val item = getItem(position)
                val view = holder.itemView
                val params = view.layoutParams as? ViewGroup.MarginLayoutParams
                // On a wide screen the list is a centred column, like the pane of a settings window.
                val dm = view.resources.displayMetrics
                val max = (760 * dm.density).toInt()
                val width = if (listView.width > 0) listView.width else dm.widthPixels
                val side = maxOf(theme.marginPx(view.context), (width - max) / 2)
                if (item is PreferenceCategory || item == null) {
                    view.background = null
                    params?.setMargins(side, 0, side, 0)
                    view.layoutParams = params
                    return
                }
                val first = position == 0 || getItem(position - 1) is PreferenceCategory
                val last = position == itemCount - 1 || getItem(position + 1) is PreferenceCategory
                view.background = theme.rowBackground(view.context, first, last)
                params?.setMargins(side, 0, side, theme.gapPx(view.context))
                view.layoutParams = params
            }
        }
    }
}
