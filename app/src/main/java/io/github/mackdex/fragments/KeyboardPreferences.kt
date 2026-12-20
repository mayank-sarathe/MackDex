package io.github.mackdex.fragments

import android.os.Bundle
import io.github.mackdex.R
import io.github.mackdex.dialogs.ShortcutsDialog

class KeyboardPreferences : ThemedPreferenceFragment() {
    override fun onCreatePreferences(arg0: Bundle?, arg1: String?) {
        setPreferencesFromResource(R.xml.preferences_keyboard, arg1)
        findPreference<androidx.preference.Preference>("custom_shortcuts_open")?.setOnPreferenceClickListener {
            ShortcutsDialog.showCustom(requireContext()); true
        }
    }
}
