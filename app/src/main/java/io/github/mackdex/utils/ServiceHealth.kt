package io.github.mackdex.utils

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.accessibility.AccessibilityEvent
import io.github.mackdex.desktop.DesktopMode

/**
 * Notices a dock service that is switched on but no longer hears anything, and restarts it.
 *
 * After the app is killed (HyperOS does it when recents are cleared or memory is cleaned) the
 * system can bring the service back in a state where its bar and dock are drawn but no window
 * events reach it. Nothing that depends on those events then works: window buttons do not
 * appear, the dock does not follow the app in front, and the desktop is not brought back when
 * the device's own launcher shows through. So each time one of MackDex's screens comes to the
 * front it sends an event of its own; if the service has not heard anything a moment later, the
 * service entry is rewritten, which makes the system bind it afresh.
 */
object ServiceHealth {
    /** When the dock service last received any accessibility event. Written by the service. */
    @Volatile var lastEventAt = 0L

    private var lastHealAt = 0L
    private val handler = Handler(Looper.getMainLooper())

    fun check(view: View) {
        val context = view.context.applicationContext
        if (!DesktopMode.isOn(context)) return
        if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return
        val pingAt = SystemClock.uptimeMillis()
        try {
            view.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        } catch (e: Exception) {
            Log.w("MackDex/Health", "Could not send the check event", e)
        }
        handler.postDelayed({
            if (lastEventAt >= pingAt) return@postDelayed
            val now = SystemClock.uptimeMillis()
            // Give a restart time to finish before judging it.
            if (now - lastHealAt < 20_000) return@postDelayed
            lastHealAt = now
            Log.w("MackDex/Health", "The dock service is on but hears nothing; restarting it")
            try {
                DeviceUtils.disableService(context)
                handler.postDelayed({
                    try { DeviceUtils.enableService(context) } catch (e: SecurityException) {
                        Log.w("MackDex/Health", "Could not switch the dock service back on", e)
                    }
                }, 400)
            } catch (e: SecurityException) {
                Log.w("MackDex/Health", "Could not restart the dock service", e)
            }
        }, 2500)
    }
}
