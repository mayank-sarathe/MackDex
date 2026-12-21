package io.github.mackdex.dialogs

import android.content.Context
import androidx.preference.PreferenceManager
import io.github.mackdex.R

class DockLayoutDialog(context: Context, asOverlay: Boolean = false, onDismiss: (() -> Unit)? = null) {
    init {
        val dialog = DockDialog(context, asOverlay)
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        val editor = sharedPreferences.edit()
        dialog.setTitle(R.string.choose_dock_layout)
        val layout = sharedPreferences.getInt("dock_layout", -1)
        dialog.setSingleChoiceItems(R.array.layouts, layout) { _, which ->
            editor.putBoolean("enable_nav_back", which != 0)
            editor.putBoolean("enable_nav_home", which != 0)
            editor.putBoolean("enable_nav_recents", which != 0)
            // The tray clock and Wi-Fi stay on for every preset: the bar fit hides what does not fit, so a phone shows them when there is room.
            editor.putBoolean("enable_qs_wifi", true)
            editor.putBoolean("enable_qs_vol", true)
            editor.putBoolean("enable_qs_date", true)
            //editor.putBoolean("enable_qs_notif", which != 0)
            editor.putBoolean("app_menu_fullscreen", which != 2)
            editor.putString("launch_mode", if (which != 2) "fullscreen" else "standard")
            editor.putString(
                "max_running_apps", when (which) {
                    0 -> "4"
                    1 -> "10"
                    else -> "15"
                }
            )
            editor.putString(
                "max_running_apps_landscape", when (which) {
                    0 -> "8"
                    1 -> "10"
                    else -> "15"
                }
            )
            editor.putString("dock_activation_area", if (which == 2) "5" else "25")
            editor.putInt("dock_layout", which)
            editor.putString("activation_method", if (which != 2) "handle" else "swipe")
            editor.putBoolean("show_notifications", which != 0)
            editor.putBoolean("enable_qs_pin", which != 2)
            editor.apply()
        }
        dialog.setPositiveButton(R.string.ok, null)
        if (onDismiss != null) dialog.setOnDismissListener { onDismiss() }
        dialog.show()
    }
}