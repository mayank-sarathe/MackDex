package io.github.mackdex.panel

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.wifi.WifiManager
import android.provider.Settings
import android.util.Log
import io.github.mackdex.R
import io.github.mackdex.privileged.ShizukuManager
import kotlinx.coroutines.delay

/**
 * System switches shown as cards in the control panel.
 *
 * Android does not let an ordinary app flip most of these, so each one runs a shell
 * command through MackDex's own adb connection and then checks that the state really changed. The command
 * set is MackDex's own.
 */
enum class SystemToggle(
    val title: Int,
    val icon: Int,
    /** Settings screen to open from the card's arrow, or when the switch cannot be flipped. */
    val settingsAction: String,
    /** Whether the card shows an arrow that opens [settingsAction]. */
    val hasDetails: Boolean = false
) {
    WIFI(R.string.toggle_wifi, R.drawable.ic_wifi_on, Settings.ACTION_WIFI_SETTINGS, true),
    BLUETOOTH(R.string.toggle_bluetooth, R.drawable.ic_bluetooth, Settings.ACTION_BLUETOOTH_SETTINGS, true),
    NIGHT_LIGHT(R.string.toggle_night_light, R.drawable.ic_night_light, Settings.ACTION_NIGHT_DISPLAY_SETTINGS),
    DARK_STYLE(R.string.toggle_dark_style, R.drawable.ic_dark_style, Settings.ACTION_DISPLAY_SETTINGS),
    AIRPLANE(R.string.toggle_airplane, R.drawable.ic_airplane, Settings.ACTION_AIRPLANE_MODE_SETTINGS),
    DO_NOT_DISTURB(R.string.toggle_dnd, R.drawable.ic_dnd, Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS),
    BATTERY_SAVER(R.string.toggle_battery_saver, R.drawable.ic_battery_saver, Settings.ACTION_BATTERY_SAVER_SETTINGS),
    ROTATION_LOCK(R.string.toggle_rotation_lock, R.drawable.ic_rotation_lock, Settings.ACTION_DISPLAY_SETTINGS);

    fun settingsIntent() = Intent(settingsAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

object SystemToggles {
    private const val TAG = "MackDex/Toggles"
    private const val NIGHT_LIGHT_KEY = "night_display_activated"
    // Radios take a few seconds to come up.
    private const val VERIFY_TIMEOUT_MS = 6_000L
    private const val VERIFY_POLL_MS = 150L

    fun isOn(context: Context, toggle: SystemToggle): Boolean = try {
        when (toggle) {
            SystemToggle.WIFI ->
                context.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled
            // The adapter's own isEnabled needs a runtime permission on Android 12+ and
            // reads as off without it; the system setting needs none.
            SystemToggle.BLUETOOTH ->
                Settings.Global.getInt(context.contentResolver, Settings.Global.BLUETOOTH_ON, 0) == 1
            SystemToggle.NIGHT_LIGHT ->
                Settings.Secure.getInt(context.contentResolver, NIGHT_LIGHT_KEY, 0) == 1
            // The system's own choice (1 light, 2 dark, 0 automatic), so the toggle agrees with the tray icon.
            SystemToggle.DARK_STYLE -> when (Settings.Secure.getInt(context.contentResolver, "ui_night_mode", 0)) {
                2 -> true
                1 -> false
                else -> context.applicationContext.resources.configuration.uiMode and
                        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            SystemToggle.AIRPLANE ->
                Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            SystemToggle.DO_NOT_DISTURB ->
                Settings.Global.getInt(context.contentResolver, "zen_mode", 0) != 0
            SystemToggle.BATTERY_SAVER ->
                context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode
            // On means rotation is locked, so auto-rotate is off.
            SystemToggle.ROTATION_LOCK ->
                Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0
        }
    } catch (e: Exception) {
        Log.w(TAG, "Could not read $toggle", e)
        false
    }

    /** Flips [toggle] and returns true only once the system reports the new state. */
    suspend fun set(context: Context, toggle: SystemToggle, on: Boolean): Boolean {
        // The user's own rotation choice in desktop mode stands: the landscape hold stops fighting it.
        if (toggle == SystemToggle.ROTATION_LOCK) io.github.mackdex.desktop.DesktopMode.userChoseRotation()
        if (toggle == SystemToggle.NIGHT_LIGHT && putNightLight(context, on))
            return awaitState(context, toggle, on)
        if (!ShizukuManager.ready(context)) {
            Log.i(TAG, "$toggle needs Shizuku, which is not available")
            return false
        }
        val result = ShizukuManager.exec(command(toggle, on))
        if (!result.ok) Log.w(TAG, "$toggle command failed: ${result.describeFailure()}")
        return awaitState(context, toggle, on)
    }

    private fun command(toggle: SystemToggle, on: Boolean): String = when (toggle) {
        SystemToggle.WIFI -> "svc wifi " + if (on) "enable" else "disable"
        SystemToggle.BLUETOOTH -> "svc bluetooth " + if (on) "enable" else "disable"
        SystemToggle.NIGHT_LIGHT -> "settings put secure $NIGHT_LIGHT_KEY " + if (on) 1 else 0
        SystemToggle.DARK_STYLE -> "cmd uimode night " + if (on) "yes" else "no"
        SystemToggle.AIRPLANE -> "cmd connectivity airplane-mode " + if (on) "enable" else "disable"
        SystemToggle.DO_NOT_DISTURB -> "cmd notification set_dnd " + if (on) "on" else "off"
        SystemToggle.BATTERY_SAVER -> "settings put global low_power " + if (on) 1 else 0
        SystemToggle.ROTATION_LOCK -> "settings put system accelerometer_rotation " + if (on) 0 else 1
    }

    /** Night Light only needs WRITE_SECURE_SETTINGS, so try without Shizuku first. */
    private fun putNightLight(context: Context, on: Boolean): Boolean = try {
        Settings.Secure.putInt(context.contentResolver, NIGHT_LIGHT_KEY, if (on) 1 else 0)
    } catch (e: SecurityException) {
        Log.i(TAG, "No secure-settings permission for Night Light; falling back to Shizuku")
        false
    }

    private suspend fun awaitState(context: Context, toggle: SystemToggle, wanted: Boolean): Boolean {
        var waited = 0L
        while (waited < VERIFY_TIMEOUT_MS) {
            if (isOn(context, toggle) == wanted) return true
            delay(VERIFY_POLL_MS)
            waited += VERIFY_POLL_MS
        }
        Log.w(TAG, "$toggle did not reach ${if (wanted) "on" else "off"}")
        return false
    }
}
