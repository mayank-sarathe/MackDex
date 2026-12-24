package io.github.mackdex.fragments

import android.os.Bundle
import io.github.mackdex.R
import io.github.mackdex.workmode.WorkMode

/** Settings > Work Mode: whether the standalone Mack Web Browser is installed, and whether it may ask for screen frames. */
class WorkModePreferences : ThemedPreferenceFragment() {
    override fun onCreatePreferences(arg0: Bundle?, arg1: String?) {
        setPreferencesFromResource(R.xml.preferences_work_mode, arg1)
        findPreference<androidx.preference.Preference>("work_mode_browser")?.setOnPreferenceClickListener {
            activity?.let { a -> WorkMode.open(a) }; true
        }
    }

    override fun onResume() {
        super.onResume()
        val st = WorkMode.state(requireContext())
        findPreference<androidx.preference.Preference>("work_mode_browser")?.summary = getString(when (st) {
            WorkMode.State.READY -> R.string.wm_status_ready
            WorkMode.State.UNTRUSTED -> R.string.wm_status_untrusted
            WorkMode.State.MISSING -> R.string.wm_status_missing
        })
    }
}
