package io.github.mackdex.fragments

import android.os.Bundle
import androidx.preference.PreferenceFragmentCompat
import io.github.mackdex.R

class DesktopPreferences : ThemedPreferenceFragment() {
    override fun onCreatePreferences(arg0: Bundle?, arg1: String?) {
        setPreferencesFromResource(R.xml.preferences_desktop, arg1)
    }
}
