package io.github.mackdex.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.mackdex.desktop.DesktopMode

/**
 * Brings the dock service back whenever MackDex's process starts while desktop mode is on.
 *
 * Android removes an accessibility service from the list of enabled services when its app is
 * force-stopped, and HyperOS force-stops apps on its own (clearing recents, the memory cleaner).
 * The process is started again a moment later for the notification service, but with the dock
 * service no longer listed there is no bar or dock, and the device's own home screen is left in
 * front. So every process start checks the list and writes the service back when it is missing.
 */
object DesktopGuard {
    private val handler = Handler(Looper.getMainLooper())
    private const val RESTORE_GAP_MS = 2_000L
    @Volatile private var lastRestoreAt = -RESTORE_GAP_MS

    fun onProcessStart(context: Context) {
        val app = context.applicationContext
        // Once right away, and again shortly after: the first write can come before the system
        // has finished handling the kill that started this process.
        handler.postDelayed({ ensureService(app) }, 300)
        handler.postDelayed({ ensureService(app) }, 4_000)
        watchSetting(app)
    }

    @Volatile private var observing = false

    /**
     * The service can also be switched off while the app keeps running, for instance from Settings in a
     * floating window above the desktop, where the desktop screen never comes back to the front to notice.
     * Without the dock the device is left with a bare wallpaper, so watch the list and put the service back.
     * Turning desktop mode off on purpose first hands the home screen back, so this stays quiet then.
     */
    private fun watchSetting(app: Context) {
        if (observing) return
        observing = true
        val observer = object : android.database.ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(recheck)
                handler.postDelayed(recheck, 3_000)
            }
            private val recheck = Runnable { ensureService(app) }
        }
        app.contentResolver.registerContentObserver(
            android.provider.Settings.Secure.getUriFor("enabled_accessibility_services"), false, observer
        )
    }

    /** True if the service was missing and has been switched back on. */
    fun ensureService(context: Context): Boolean {
        try {
            if (DeviceUtils.isAccessibilityServiceEnabled(context)) return false
            if (!DesktopMode.isOn(context)) return false
            if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return false
            // Several places ask at the same moment after a restart; one rewrite is enough for all of them.
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastRestoreAt < RESTORE_GAP_MS) return false
            lastRestoreAt = now
            Log.w("MackDex/Guard", "Desktop mode is on but the dock service is off; switching it back on")
            // Rewrite the entry even if it is still listed, so the system binds the service again.
            DeviceUtils.disableService(context)
            DeviceUtils.enableService(context)
            return true
        } catch (e: Exception) {
            Log.w("MackDex/Guard", "Could not restore the dock service", e)
            return false
        }
    }
}
