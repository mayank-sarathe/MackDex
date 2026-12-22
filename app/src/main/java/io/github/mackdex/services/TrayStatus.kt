package io.github.mackdex.services

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.net.wifi.WifiManager
import android.provider.Settings
import android.view.Display
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.utils.NetworkStatus

/**
 * The status area beside the clock: the icons that show a state (airplane, Do Not Disturb, Night
 * Light, dark style, battery saver, rotation lock, Bluetooth, Wi-Fi, silent) and the live network
 * readout. Each icon is there only while its state is on; the readout follows the connection and
 * can be pinned or unpinned. The dock service owns one and feeds it the bars it builds.
 */
class TrayStatus(private val service: AccessibilityService, private val host: Host) {

    /** What the tray needs from the shell around it. */
    interface Host {
        val stopped: Boolean
        val barDockLayout: Boolean
        /** "" in portrait, "_landscape" in landscape: the suffix of the per-orientation settings. */
        val orientationSuffix: String
        /** Offer to unpin (or pin) the readout, anchored at [anchor]. */
        fun showUnpinMenu(anchor: View, pinned: Boolean)
        /** The tray has just shown or hidden its items; the bar may need to make room again. */
        fun refreshed() {}
    }

    private val prefs = PreferenceManager.getDefaultSharedPreferences(service)
    private val wifiManager = service.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var refresh: (() -> Unit)? = null

    val pinned get() = prefs.getBoolean(NetworkStatus.PREF_PINNED, true)

    fun setPinned(pinned: Boolean) = prefs.edit { putBoolean(NetworkStatus.PREF_PINNED, pinned) }

    /** Runs the readout again at once: for when the pin or the label setting changes. */
    fun refreshNow() { refresh?.invoke() }

    private fun bluetoothOn() = Settings.Global.getInt(service.contentResolver, Settings.Global.BLUETOOTH_ON, 0) == 1

    /**
     * Live download/upload speed and mobile signal for the bar, refreshed every second. It follows
     * the connection: it shows "Offline" with no link, the speed with a link, a crossed signal icon
     * with no SIM or no service, and nothing at all in airplane mode or once it has been unpinned.
     * Press and hold (or right-click) it to unpin; pin it again from the bar's menu or Appearance.
     */
    fun start(bar: View, windowsTray: Boolean = false) {
        val speed = bar.findViewById<TextView>(R.id.net_speed)
        val signal = bar.findViewById<ImageView>(R.id.sim_signal)
        val type = bar.findViewById<TextView>(R.id.sim_type)
        val drawable = io.github.mackdex.utils.SignalDrawable(0)
        signal.setImageDrawable(drawable)
        val status = NetworkStatus(service) { prefs.getString("sim_lte_label", "4G") ?: "4G" }
        status.start()
        val pieces = listOf<View>(speed, signal, type)
        pieces.forEach { piece ->
            piece.setOnLongClickListener { host.showUnpinMenu(speed, pinned); true }
            piece.setOnContextClickListener { host.showUnpinMenu(speed, pinned); true }
        }

        lateinit var tick: Runnable
        tick = Runnable {
            if (!bar.isAttachedToWindow || host.stopped) return@Runnable
            // Nobody can see the tray while the screen is off or the bar is hidden (lock
            // screen): look again in a while instead of polling the radios every second.
            if (!bar.isShown || bar.display?.state != Display.STATE_ON) {
                bar.postDelayed(tick, 5000)
                return@Runnable
            }
            update(bar, extrasOnly = windowsTray)
            if (!pinned) {
                pieces.forEach { it.isVisible = false }
                host.refreshed(); bar.postDelayed(tick, 3000)
                return@Runnable
            }
            val now = status.sample()
            if (now.airplane) {
                // The aeroplane (from updateTray) stands in for the readout.
                pieces.forEach { it.isVisible = false }
                host.refreshed(); bar.postDelayed(tick, 2000)
                return@Runnable
            }
            speed.isVisible = true
            if (now.link == NetworkStatus.Link.OFFLINE) {
                speed.text = service.getString(R.string.net_offline)
                speed.alpha = 0.6f
            } else {
                speed.text = "↓ ${NetworkStatus.format(now.downBytesPerSecond)}\n↑ ${NetworkStatus.format(now.upBytesPerSecond)}"
                // Dim while nothing moves, so activity stands out at a glance.
                speed.alpha = if (now.idle) 0.65f else 1f
            }

            // No SIM (or one that is locked): a greyed-out, crossed icon and no label.
            // A SIM without service (out of range): the same icon, no label.
            signal.isVisible = true
            drawable.crossed = !now.inService
            drawable.bars = now.bars
            type.text = now.type
            type.isVisible = now.type.isNotEmpty()
            signal.contentDescription = when {
                !now.simReady -> service.getString(R.string.net_no_sim)
                !now.inService -> service.getString(R.string.net_no_service)
                else -> service.getString(R.string.net_signal_description, now.type, now.bars)
            }
            drawable.invalidateSelf()
            host.refreshed(); bar.postDelayed(tick, 1000)
        }
        refresh = { bar.removeCallbacks(tick); bar.post(tick) }
        bar.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                status.stop()
                bar.removeCallbacks(tick)
                if (!bar.isAttachedToWindow) refresh = null
            }
        })
        bar.post(tick)
    }

    /** Unpin (or pin) the speed and SIM readout, from a press and hold on it. */

    /**
     * The right side of the macOS menu bar follows the system: an icon shows only while its switch
     * is on (Bluetooth, Wi-Fi, Do Not Disturb, Night Light, Dark Style, Battery Saver, Rotation Lock),
     * the sound icon only when the ringer is on vibrate or silent, and airplane mode swaps Wi-Fi,
     * SIM and speed for an aeroplane.
     */
    fun update(bar: View, extrasOnly: Boolean = false) {
        fun icon(id: Int) = bar.findViewById<ImageView>(id)
        fun show(id: Int, on: Boolean) = icon(id).apply {
            isVisible = on
            setColorFilter(android.graphics.Color.WHITE)
        }
        val global = { key: String -> Settings.Global.getInt(service.contentResolver, key, 0) }
        val airplane = global(Settings.Global.AIRPLANE_MODE_ON) == 1
        show(R.id.tray_airplane, airplane)
        show(R.id.tray_dnd, global("zen_mode") != 0)
        show(R.id.tray_night, Settings.Secure.getInt(service.contentResolver, "night_display_activated", 0) == 1)
        val nightMode = Settings.Secure.getInt(service.contentResolver, "ui_night_mode", 0)
        val dark = when (nightMode) {
            2 -> true
            1 -> false
            else -> service.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        show(R.id.tray_dark, dark)
        show(R.id.tray_saver, (service.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode)
        show(R.id.tray_rotation, Settings.System.getInt(service.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0)
        // Bluetooth only while it is on, in every layout, and checked on each pass so that an icon
        // can never linger after it was switched off. (The bar's own setting can still hide it.)
        val bluetoothWanted = bluetoothOn() &&
                (host.barDockLayout || prefs.getBoolean("enable_qs_bluetooth${host.orientationSuffix}", true))
        if (host.barDockLayout) show(R.id.bluetooth_btn, bluetoothWanted).setImageResource(R.drawable.ic_bluetooth)
        else icon(R.id.bluetooth_btn).apply { isVisible = bluetoothWanted; setImageResource(R.drawable.ic_bluetooth) }
        if (extrasOnly) {
            // In airplane mode the SIM has no signal to show.
            if (airplane) for (id in listOf(R.id.sim_signal, R.id.sim_type)) bar.findViewById<View>(id).visibility = View.GONE
            return
        }
        show(R.id.wifi_btn, !airplane && wifiManager.isWifiEnabled).also { wifi -> paintWifi(wifi) }
        for (id in listOf(R.id.net_speed, R.id.sim_signal, R.id.sim_type)) {
            if (airplane) bar.findViewById<View>(id).visibility = View.GONE
        }
        val ringer = (service.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).ringerMode
        show(R.id.volume_btn, ringer != android.media.AudioManager.RINGER_MODE_NORMAL).setImageResource(
            if (ringer == android.media.AudioManager.RINGER_MODE_VIBRATE) R.drawable.ic_vibrate else R.drawable.ic_volume_off
        )
    }

    /** Wi-Fi that is on but not joined to a network is drawn dimmed; the name of the icon says how strong the signal is. */
    @Suppress("DEPRECATION")
    private fun paintWifi(icon: android.widget.ImageView) {
        try {
            val info = wifiManager.connectionInfo
            // Without location access Android hides the network id, so ask the connection itself whether Wi-Fi is in use.
            val cm = service.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val onWifi = cm.allNetworks.any { n ->
                cm.getNetworkCapabilities(n)?.let { it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) &&
                    it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) } == true
            }
            val joined = onWifi || (info != null && info.networkId != -1 && info.rssi > -127)
            icon.imageAlpha = if (joined) 255 else 110
            val rssi = info?.rssi ?: -127
            val level = if (joined && rssi > -127) WifiManager.calculateSignalLevel(rssi, 5) else if (joined) 4 else -1
            icon.contentDescription = if (level < 0) "Wi-Fi: not connected" else "Wi-Fi: signal ${level} of 4"
        } catch (_: Exception) {}
    }
}
