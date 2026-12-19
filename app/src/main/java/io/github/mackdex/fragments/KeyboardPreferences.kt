package io.github.mackdex.fragments

import android.os.Bundle
import androidx.preference.PreferenceFragmentCompat
import io.github.mackdex.R

class KeyboardPreferences : ThemedPreferenceFragment() {
    override fun onCreatePreferences(arg0: Bundle?, arg1: String?) {
        setPreferencesFromResource(R.xml.preferences_keyboard, arg1)
    }
}
