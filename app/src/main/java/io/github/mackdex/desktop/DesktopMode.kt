package io.github.mackdex.desktop

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.mackdex.activities.LauncherActivity
import io.github.mackdex.privileged.ShizukuManager
import io.github.mackdex.utils.DeviceUtils
import kotlinx.coroutines.delay

/**
 * Switches the device between desktop mode (MackDex is the home screen and the dock runs)
 * and tablet mode (the previous launcher is restored and the dock stops).
 */
object DesktopMode {
    private const val TAG = "MackDex/DesktopMode"
    private const val KEY_PREVIOUS_HOME = "desktop_mode_previous_home"
    private const val KEY_PREVIOUS_GESTURES = "desktop_mode_previous_gestures"

    // Xiaomi turns full-screen gestures off when a third-party launcher becomes the default
    // and does not turn them back on afterwards, so the value is saved and put back.
    private const val XIAOMI_GESTURES = "force_fsg_nav_bar"
    private const val KEY_RESERVE_DOCK = "reserve_dock_space"
    private const val GESTURE_SETTLE_MS = 1_500L
    private const val GESTURE_ATTEMPTS = 3

    sealed class Result {
        object Success : Result()
        object NeedsShizuku : Result()
        data class Failure(val reason: String) : Result()
    }

    fun isOn(context: Context): Boolean = currentHome(context)?.packageName == context.packageName

    suspend fun toggle(context: Context): Result =
        if (isOn(context)) disable(context) else enable(context)

    suspend fun enable(context: Context): Result {
        if (!ShizukuManager.hasPermission) return Result.NeedsShizuku
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val previous = currentHome(context)?.takeIf { it.packageName != context.packageName }
        val gestures = readGestures(context)
        prefs.edit {
            if (previous != null) putString(KEY_PREVIOUS_HOME, previous.flattenToString())
            if (gestures != null) putInt(KEY_PREVIOUS_GESTURES, gestures)
        }

        val mine = ComponentName(context, LauncherActivity::class.java)
        setHome(context, mine)?.let { return it }
        if (prefs.getBoolean(KEY_RESERVE_DOCK, true)) useButtonNavigation(context, gestures)
        else keepGestures(context, gestures)
        try {
            DeviceUtils.enableService(context)
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not start the dock service", e)
            return Result.Failure("MackDex is now the home screen, but the dock could not be started: ${e.message}")
        }
        goHome(context)
        return Result.Success
    }

    suspend fun disable(context: Context): Result {
        if (!ShizukuManager.hasPermission) return Result.NeedsShizuku
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val previous = prefs.getString(KEY_PREVIOUS_HOME, null)
            ?.let(ComponentName::unflattenFromString)
            ?.takeIf { isInstalled(context, it) }
            ?: findOtherHome(context)
            ?: return Result.Failure("No other home screen app is installed")

        setHome(context, previous)?.let { return it }
        restoreGestures(prefs.getInt(KEY_PREVIOUS_GESTURES, -1).takeIf { it >= 0 })
        try {
            DeviceUtils.disableService(context)
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not stop the dock service", e)
        }
        goHome(context)
        return Result.Success
    }

    /** Returns null on success, or the failure to report. */
    private suspend fun setHome(context: Context, home: ComponentName): Result? {
        val result = ShizukuManager.exec("cmd package set-home-activity ${home.flattenToShortString()}")
        // Check the outcome, not the exit code: some systems report success without applying it.
        if (currentHome(context) == home) return null
        Log.w(TAG, "Home screen did not change: ${result.describeFailure()}")
        return Result.Failure("The system refused to change the home screen")
    }

    private fun readGestures(context: Context): Int? =
        Settings.Global.getInt(context.contentResolver, XIAOMI_GESTURES, -1).takeIf { it >= 0 }

    /**
     * Xiaomi switches gestures off a moment after the home screen changes, and a value
     * written before it has finished gets overwritten. There is no event to wait for, so
     * give it time to settle, write the user's value back, and check that it held.
     */
    private suspend fun keepGestures(context: Context, value: Int?) {
        if (value == null) return
        repeat(GESTURE_ATTEMPTS) {
            delay(GESTURE_SETTLE_MS)
            restoreGestures(value)
            delay(GESTURE_SETTLE_MS / 3)
            if (readGestures(context) == value) return
        }
        Log.w(TAG, "Gesture navigation could not be kept on in desktop mode")
    }

    /**
     * With button navigation Android keeps a strip at the bottom free of app content,
     * and the dock sits in that strip. Xiaomi drops to buttons by itself when the home
     * screen changes; write it anyway so the result does not depend on that.
     */
    private suspend fun useButtonNavigation(context: Context, previous: Int?) {
        if (previous == null) return
        delay(GESTURE_SETTLE_MS)
        val result = ShizukuManager.exec("settings put global $XIAOMI_GESTURES 0")
        if (!result.ok) Log.w(TAG, "Could not switch to button navigation: ${result.describeFailure()}")
    }

    private suspend fun restoreGestures(value: Int?) {
        if (value == null) return
        val result = ShizukuManager.exec("settings put global $XIAOMI_GESTURES $value")
        if (!result.ok) Log.w(TAG, "Could not restore gesture navigation: ${result.describeFailure()}")
    }

    private fun currentHome(context: Context): ComponentName? {
        val info = context.packageManager
            .resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
            ?: return null
        return ComponentName(info.packageName, info.name)
    }

    /** Another launcher to fall back to, preferring one that came with the device. */
    private fun findOtherHome(context: Context): ComponentName? =
        context.packageManager.queryIntentActivities(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo }
            // Settings' FallbackHome is a boot-time placeholder, not a usable launcher.
            .filter { it.packageName != context.packageName && it.packageName != "com.android.settings" }
            .sortedByDescending { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .firstOrNull()
            ?.let { ComponentName(it.packageName, it.name) }

    private fun isInstalled(context: Context, component: ComponentName): Boolean = try {
        context.packageManager.getActivityInfo(component, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    private fun goHome(context: Context) {
        try {
            context.startActivity(homeIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w(TAG, "Could not open the home screen", e)
        }
    }
}
