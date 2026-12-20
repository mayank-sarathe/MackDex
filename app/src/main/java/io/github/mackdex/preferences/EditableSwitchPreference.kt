package io.github.mackdex.preferences

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceViewHolder
import androidx.preference.SwitchPreferenceCompat
import io.github.mackdex.R
import io.github.mackdex.dialogs.ShortcutsDialog
import io.github.mackdex.services.BuiltInShortcuts

/** A switch for one of the built-in shortcuts, with an edit button before it to change the keys, and the keys shown below. */
class EditableSwitchPreference @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : SwitchPreferenceCompat(context, attrs) {

    init { widgetLayoutResource = R.layout.pref_switch_with_edit }

    private fun refreshSummary() {
        val item = BuiltInShortcuts.find(key) ?: return
        summary = BuiltInShortcuts.describe(PreferenceManager.getDefaultSharedPreferences(context), item)
    }

    override fun onAttached() {
        super.onAttached()
        refreshSummary()
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        val item = BuiltInShortcuts.find(key)
        super.onBindViewHolder(holder)
        val edit = holder.findViewById(R.id.edit_shortcut) ?: return
        if (item == null) { edit.visibility = View.GONE; return }
        edit.setOnClickListener { ShortcutsDialog.editBuiltIn(context, item) { refreshSummary() } }
    }
}
