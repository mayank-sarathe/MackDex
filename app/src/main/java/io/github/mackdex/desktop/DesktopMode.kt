package io.github.mackdex.desktop

import io.github.mackdex.R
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
import io.github.mackdex.utils.DeviceProfile
import io.github.mackdex.utils.DeviceUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock

/**
 * Switches the device between desktop mode (MackDex is the home screen and the dock runs)
 * and tablet mode (the previous launcher is restored and the dock stops).
 */
object DesktopMode {
    private const val TAG = "MackDex/DesktopMode"
    private const val KEY_PREVIOUS_HOME = "desktop_mode_previous_home"
    private const val KEY_PREVIOUS_GESTURES = "desktop_mode_previous_gestures"
    private const val KEY_PREVIOUS_NAV_MODE = "desktop_mode_previous_nav_mode"
    private const val KEY_NAV_SAVED = "desktop_mode_nav_saved"
    private const val KEY_PREVIOUS_NAV_OVERLAY = "desktop_mode_previous_nav_overlay"

    // Xiaomi turns full-screen gestures off when a third-party launcher becomes the default
    // and does not turn them back on afterwards, so the value is saved and put back.
    private const val XIAOMI_GESTURES = "force_fsg_nav_bar"
    private const val KEY_RESERVE_DOCK = "reserve_dock_space"
    private const val KEY_FORCE_LANDSCAPE = "desktop_force_landscape"
    private const val KEY_ROTATION_SAVED = "desktop_mode_rotation_saved"
    private const val KEY_PREVIOUS_AUTO_ROTATE = "desktop_mode_previous_auto_rotate"
    private const val KEY_PREVIOUS_USER_ROTATION = "desktop_mode_previous_user_rotation"
    private const val GESTURE_SETTLE_MS = 1_500L
    private const val GESTURE_ATTEMPTS = 3

    // Standard Android (Pixel, Motorola, Nothing, OnePlus, custom ROMs): the navigation style is
    // Settings.Secure "navigation_mode" and is changed by switching the system's navbar overlay.
    private const val NAV_MODE = "navigation_mode"
    private const val NAV_THREE_BUTTON = 0
    private const val NAV_TWO_BUTTON = 1
    private const val NAV_GESTURE = 2
    private const val OVERLAY_THREE_BUTTON = "com.android.internal.systemui.navbar.threebutton"
    private const val OVERLAY_TWO_BUTTON = "com.android.internal.systemui.navbar.twobutton"
    private const val OVERLAY_GESTURE = "com.android.internal.systemui.navbar.gestural"

    sealed class Result {
        object Success : Result()
        object NeedsShizuku : Result()
        data class Failure(val reason: String) : Result()
    }

    /** A phone-sized screen. Button navigation there puts system buttons at the side in landscape, so phones stay on gestures. */
    private fun isPhone(): Boolean = android.content.res.Resources.getSystem().configuration.smallestScreenWidthDp < 600

    private fun reservesDock(prefs: android.content.SharedPreferences) = prefs.getBoolean(KEY_RESERVE_DOCK, true) && !isPhone()

    /**
     * A desktop is wide, so desktop mode turns auto-rotate off and holds the screen in landscape (the user's own rotation
     * settings are saved the first time and put back when desktop mode ends).
     */
    private suspend fun holdLandscape(context: Context, prefs: android.content.SharedPreferences) {
        if (!prefs.getBoolean(KEY_FORCE_LANDSCAPE, true)) return
        val resolver = context.contentResolver
        if (!prefs.getBoolean(KEY_ROTATION_SAVED, false)) {
            prefs.edit {
                putBoolean(KEY_ROTATION_SAVED, true)
                putInt(KEY_PREVIOUS_AUTO_ROTATE, Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1))
                putInt(KEY_PREVIOUS_USER_ROTATION, Settings.System.getInt(resolver, Settings.System.USER_ROTATION, 0))
            }
        }
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return
        val size = android.graphics.Point().also { @Suppress("DEPRECATION") display.getRealSize(it) }
        // Already wide: keep the way it is held. Tall: turn it a quarter.
        val rotation = if (size.x >= size.y) display.rotation else (display.rotation + 1) % 4
        heldRotation = rotation
        ShizukuManager.exec("settings put system accelerometer_rotation 0; settings put system user_rotation $rotation")
        // Also written where the helper can read it, so an uninstall while desktop mode is on gives rotation back too.
        val auto = prefs.getInt(KEY_PREVIOUS_AUTO_ROTATE, 1); val user = prefs.getInt(KEY_PREVIOUS_USER_ROTATION, 0)
        ShizukuManager.exec("printf '%s\\n' 'autorot=$auto' 'userrot=$user' >> ${restoreFile(context)}")
    }

    /** True once the user changed rotation themselves in desktop mode (the rotation switch in the panel): then it is left alone. */
    @Volatile private var rotationOverride = false
    private var lastRotationKeep = 0L
    @Volatile private var heldRotation = -1

    fun userChoseRotation() { rotationOverride = true }

    /**
     * Some systems (Samsung One UI) switch auto-rotate back on as soon as an app opens. While desktop mode is on and the
     * landscape hold is wanted, put it back; at most once a second, and never against the user's own choice.
     */
    suspend fun keepLandscape(context: Context) {
        if (rotationOverride || !isOn(context) || !ShizukuManager.ready(context, reconnect = false)) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (!prefs.getBoolean(KEY_FORCE_LANDSCAPE, true) || !prefs.getBoolean(KEY_ROTATION_SAVED, false)) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastRotationKeep < 1_000) return
        lastRotationKeep = now
        val resolver = context.contentResolver
        // Held already: auto-rotate is off and the rotation is the one set (an app that asks for portrait changes what is
        // shown, not these settings, so it is left alone).
        if (Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 0 &&
            Settings.System.getInt(resolver, Settings.System.USER_ROTATION, -1) == heldRotation) return
        Log.i(TAG, "Auto-rotate came back on, or the screen turned upright, during desktop mode; holding landscape again")
        holdLandscape(context, prefs)
    }

    private suspend fun releaseLandscape(context: Context, prefs: android.content.SharedPreferences) {
        if (!prefs.getBoolean(KEY_ROTATION_SAVED, false)) return
        val user = prefs.getInt(KEY_PREVIOUS_USER_ROTATION, 0)
        val auto = prefs.getInt(KEY_PREVIOUS_AUTO_ROTATE, 1)
        ShizukuManager.exec("settings put system user_rotation $user; settings put system accelerometer_rotation $auto")
        prefs.edit { remove(KEY_ROTATION_SAVED); remove(KEY_PREVIOUS_AUTO_ROTATE); remove(KEY_PREVIOUS_USER_ROTATION) }
    }

    fun isOn(context: Context): Boolean = currentHome(context)?.packageName == context.packageName

    /** Switching on and off never overlap: a second tap while one is running waits, then acts on the state that results. */
    private val switching = kotlinx.coroutines.sync.Mutex()

    suspend fun toggle(context: Context): Result = switching.withLock {
        if (isOn(context)) disableNow(context) else enableNow(context)
    }

    suspend fun enable(context: Context): Result = switching.withLock { enableNow(context) }

    suspend fun disable(context: Context): Result = switching.withLock { disableNow(context) }

    private suspend fun enableNow(context: Context): Result {
        rotationOverride = false
        if (!ShizukuManager.ready(context)) return Result.NeedsShizuku
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val previous = currentHome(context)?.takeIf { it.packageName != context.packageName }
        // The user's own navigation settings are saved once, the first time. If they were saved again on every
        // switch, a restore that did not hold (or an uninstall in between) would leave the changed value behind
        // and the next switch would then store that as the "original".
        if (!prefs.getBoolean(KEY_NAV_SAVED, false)) {
            val gestures = readGestures(context)
            val navMode = if (gestures == null) readNavMode(context) else null
            prefs.edit {
                putBoolean(KEY_NAV_SAVED, true)
                if (gestures != null) putInt(KEY_PREVIOUS_GESTURES, gestures)
                if (navMode != null) putInt(KEY_PREVIOUS_NAV_MODE, navMode)
            }
        }
        if (previous != null) prefs.edit { putString(KEY_PREVIOUS_HOME, previous.flattenToString()) }
        val gestures = prefs.getInt(KEY_PREVIOUS_GESTURES, -1).takeIf { it >= 0 }
        val navMode = prefs.getInt(KEY_PREVIOUS_NAV_MODE, -1).takeIf { it >= 0 }
        // The exact navigation overlay in use (Samsung has its own gesture overlays, different from Android's), so
        // it can be put back as it was. Only read while the user's own navigation is still active.
        if (navMode != null && gestures == null && readNavMode(context) == navMode)
            activeNavOverlay()?.let { prefs.edit { putString(KEY_PREVIOUS_NAV_OVERLAY, it) } }
        val navOverlay = prefs.getString(KEY_PREVIOUS_NAV_OVERLAY, null)
        // Also written where the helper can read it: if MackDex is uninstalled while navigation is on buttons,
        // the helper puts it back (nothing in the app can run after it is removed).
        writeRestoreFile(context, gestures, navMode, navOverlay)

        val mine = ComponentName(context, LauncherActivity::class.java)
        setHome(context, mine)?.let { return it }
        if (reservesDock(prefs)) {
            if (gestures != null) useButtonNavigation(context, gestures)
            else if (navMode != null) useStockButtonNavigation(context, navMode)
        } else keepGestures(context, gestures)
        try {
            DeviceUtils.enableService(context)
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not start the dock service", e)
            return Result.Failure(context.getString(R.string.desktop_mode_dock_failed, e.message ?: ""))
        }
        holdLandscape(context, prefs)
        goHome(context)
        return Result.Success
    }

    private suspend fun disableNow(context: Context): Result {
        if (!ShizukuManager.ready(context)) return Result.NeedsShizuku
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val previous = prefs.getString(KEY_PREVIOUS_HOME, null)
            ?.let(ComponentName::unflattenFromString)
            ?.takeIf { isInstalled(context, it) }
            ?: findOtherHome(context)
            ?: return Result.Failure(context.getString(R.string.desktop_mode_no_other_home))

        setHome(context, previous)?.let { return it }
        // Xiaomi changes navigation a moment after the home screen changes, so a single write can be overwritten:
        // write, wait, check, and write again.
        keepGestures(context, prefs.getInt(KEY_PREVIOUS_GESTURES, -1).takeIf { it >= 0 })
        restoreStockNavigation(prefs.getInt(KEY_PREVIOUS_NAV_MODE, -1).takeIf { it >= 0 }, prefs.getString(KEY_PREVIOUS_NAV_OVERLAY, null))
        prefs.edit { remove(KEY_NAV_SAVED); remove(KEY_PREVIOUS_GESTURES); remove(KEY_PREVIOUS_NAV_MODE); remove(KEY_PREVIOUS_NAV_OVERLAY) }
        releaseLandscape(context, prefs)
        ShizukuManager.exec("rm -f ${restoreFile(context)}")
        try {
            DeviceUtils.disableService(context)
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not stop the dock service", e)
        }
        goHome(context)
        return Result.Success
    }

    /**
     * Desktop mode keeps the dock in the strip that button navigation leaves free. If something switches
     * gestures back on while desktop mode is on (Xiaomi does this a moment after the home screen changes, and
     * the user can in Settings), apps would run underneath the dock, so the buttons are put back.
     * Does nothing when desktop mode is off, so switching it off and restoring gestures is never undone.
     */
    suspend fun keepDockClear(context: Context) {
        if (!isOn(context) || !ShizukuManager.ready(context, reconnect = false)) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (!reservesDock(prefs)) return
        if (DeviceProfile.isXiaomi) {
            if (readGestures(context) == 1) useButtonNavigationNow()
        } else if (readNavMode(context) == NAV_GESTURE) setNavigationOverlay(OVERLAY_THREE_BUTTON)
    }

    private suspend fun useButtonNavigationNow() {
        val result = ShizukuManager.exec("settings put global $XIAOMI_GESTURES 0")
        if (!result.ok) Log.w(TAG, "Could not keep button navigation: ${result.describeFailure()}")
    }

    /** Returns null on success, or the failure to report. */
    private suspend fun setHome(context: Context, home: ComponentName): Result? {
        val result = ShizukuManager.exec("cmd package set-home-activity ${home.flattenToShortString()}")
        // Check the outcome, not the exit code: some systems report success without applying it.
        if (currentHome(context) == home) return null
        Log.w(TAG, "Home screen did not change: ${result.describeFailure()}")
        return Result.Failure(context.getString(R.string.desktop_mode_home_refused))
    }

    private fun restoreFile(context: Context) = "/data/local/tmp/mackdex_restore_${context.packageName}"

    /** What the helper needs to put navigation back after an uninstall: one `name=value` per line. */
    private suspend fun writeRestoreFile(context: Context, gestures: Int?, navMode: Int?, navOverlay: String? = null) {
        val lines = buildList {
            if (gestures != null) add("fsg=$gestures")
            if (navMode != null) add("overlay=" + (navOverlay ?: when (navMode) {
                NAV_GESTURE -> OVERLAY_GESTURE
                NAV_TWO_BUTTON -> OVERLAY_TWO_BUTTON
                else -> OVERLAY_THREE_BUTTON
            }))
        }
        // An empty file is still written: the rotation lines are appended to it afterwards.
        ShizukuManager.exec("printf '%s\\n' ${lines.joinToString(" ") { "'$it'" }.ifEmpty { "''" }} > ${restoreFile(context)}")
    }

    /** Xiaomi's own full-screen-gesture switch. Null on every other device. */
    private fun readGestures(context: Context): Int? =
        if (!DeviceProfile.isXiaomi) null
        else Settings.Global.getInt(context.contentResolver, XIAOMI_GESTURES, -1).takeIf { it >= 0 }

    /** The standard Android navigation style (0 buttons, 1 two buttons, 2 gestures), or null if unreadable. */
    private fun readNavMode(context: Context): Int? =
        Settings.Secure.getInt(context.contentResolver, NAV_MODE, -1).takeIf { it >= 0 }

    /**
     * Standard Android counterpart of [useButtonNavigation]: with gestures on, apps run to the
     * bottom edge, so switch to three-button navigation, which keeps the strip for the dock.
     * A device whose maker manages navigation itself may ignore this; that is logged and the
     * dock simply draws over the bottom edge.
     */
    private suspend fun useStockButtonNavigation(context: Context, previous: Int) {
        if (previous != NAV_GESTURE) return
        setNavigationOverlay(OVERLAY_THREE_BUTTON)
        delay(GESTURE_SETTLE_MS / 3)
        if (readNavMode(context) != NAV_THREE_BUTTON)
            Log.w(TAG, "This system did not switch to button navigation; the dock will overlap the bottom edge")
    }

    /** The navigation-bar overlay that is switched on now (for example Samsung's sec_gestural), or null if unknown. */
    private suspend fun activeNavOverlay(): String? {
        val result = ShizukuManager.exec("cmd overlay list")
        if (!result.ok) return null
        return result.stdout.lineSequence().map { it.trim() }
            .firstOrNull { it.startsWith("[x]") && it.contains(".navbar.") }
            ?.removePrefix("[x]")?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9._]+")) }
    }

    private suspend fun restoreStockNavigation(previous: Int?, exactOverlay: String? = null) {
        val overlay = exactOverlay ?: when (previous) {
            NAV_GESTURE -> OVERLAY_GESTURE
            NAV_TWO_BUTTON -> OVERLAY_TWO_BUTTON
            NAV_THREE_BUTTON -> OVERLAY_THREE_BUTTON
            else -> return
        }
        setNavigationOverlay(overlay)
    }

    private suspend fun setNavigationOverlay(overlay: String) {
        val result = ShizukuManager.exec("cmd overlay enable-exclusive --category $overlay")
        if (!result.ok) Log.w(TAG, "Could not change the navigation style: ${result.describeFailure()}")
    }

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
