package io.github.mackdex.services

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import androidx.core.content.ContextCompat
import io.github.mackdex.R
import io.github.mackdex.utils.NetworkStatus
import io.github.mackdex.utils.VolumeDrawable
import io.github.mackdex.utils.WifiDrawable

/**
 * Keeps the Wi-Fi, sound and Bluetooth icons of the tray in step with the real state, in every layout: signal bars,
 * joined or not, internet or not; volume tier or silent; Bluetooth on with and without a connected device.
 * It listens (a network callback and a few system broadcasts) and repaints once, shortly after a burst of changes;
 * nothing here polls. The views are asked for each time, since a layout change builds new ones.
 */
class LiveIcons(
    private val context: Context,
    private val wifi: () -> ImageView?,
    private val volume: () -> ImageView?,
    private val bluetooth: () -> ImageView?
) {
    private val main = Handler(Looper.getMainLooper())
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var scheduled = false
    private var started = false
    private val wifiIcon = WifiDrawable()
    private val volumeIcon = VolumeDrawable()

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = schedule()
        override fun onAvailable(network: Network) = schedule()
        override fun onLost(network: Network) = schedule()
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = schedule()
    }

    fun start() {
        if (started) return
        started = true
        try { cm.registerNetworkCallback(android.net.NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), netCallback, main) } catch (_: Exception) {}
        try { cm.registerDefaultNetworkCallback(netCallback, main) } catch (_: Exception) {}
        val filter = IntentFilter().apply {
            addAction(WifiManager.RSSI_CHANGED_ACTION); addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction("android.media.VOLUME_CHANGED_ACTION"); addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED); addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction("android.bluetooth.device.action.ACL_CONNECTED"); addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        schedule()
    }

    fun stop() {
        if (!started) return
        started = false
        try { cm.unregisterNetworkCallback(netCallback) } catch (_: Exception) {}
        try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        main.removeCallbacksAndMessages(null)
        scheduled = false
    }

    /** Repaints once after a burst of changes (signal reports can come several a second). */
    fun schedule() {
        if (!started || scheduled) return
        scheduled = true
        main.postDelayed({ scheduled = false; paint() }, 200)
    }

    fun paint() {
        try { paintWifi() } catch (_: Exception) {}
        try { paintVolume() } catch (_: Exception) {}
        try { paintBluetooth() } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    private fun paintWifi() {
        val icon = wifi() ?: return
        var state = WifiDrawable.State.CONNECTED
        var level = 0
        if (!wm.isWifiEnabled) state = WifiDrawable.State.OFF
        else {
            val net = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.takeIf { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } }.firstOrNull()
            if (net == null) state = WifiDrawable.State.DISCONNECTED
            else {
                level = NetworkStatus.wifiLevel(net.signalStrength).takeIf { it >= 0 }
                    ?: wm.connectionInfo?.rssi?.takeIf { it > -127 }?.let { NetworkStatus.wifiLevel(it) }
                    ?: 4
                if (!net.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) state = WifiDrawable.State.LIMITED
            }
        }
        wifiIcon.bars = level; wifiIcon.state = state
        icon.setImageDrawable(wifiIcon); icon.imageAlpha = 255; wifiIcon.invalidateSelf()
        icon.contentDescription = when (state) {
            WifiDrawable.State.OFF -> context.getString(R.string.live_wifi_off)
            WifiDrawable.State.DISCONNECTED -> context.getString(R.string.live_wifi_not_joined)
            WifiDrawable.State.LIMITED -> context.getString(R.string.live_wifi_limited, level)
            WifiDrawable.State.CONNECTED -> context.getString(R.string.live_wifi_signal, level)
        }
    }

    private fun paintVolume() {
        val icon = volume() ?: return
        // The tray decides when this icon is shown at all; here it only says what it shows.
        when (audio.ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> icon.setImageResource(R.drawable.ic_vibrate)
            AudioManager.RINGER_MODE_SILENT -> icon.setImageResource(R.drawable.ic_volume_off)
            else -> {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val v = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                volumeIcon.tier = if (v == 0 || audio.isStreamMute(AudioManager.STREAM_MUSIC)) 0 else (1 + (v * 3 - 1) / max).coerceIn(1, 3)
                icon.setImageDrawable(volumeIcon); volumeIcon.invalidateSelf()
                icon.contentDescription = context.getString(R.string.live_volume, v * 100 / max)
            }
        }
    }

    private fun paintBluetooth() {
        val icon = bluetooth() ?: return
        // The tray only shows this icon while Bluetooth is on, so it is always drawn at full strength. (It used to be
        // dimmed when no device was connected, which read as "greyed out" although Bluetooth was on.)
        icon.imageAlpha = 255
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return
        val connected = adapter.isEnabled && listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.GATT)
            .any { adapter.getProfileConnectionState(it) == BluetoothProfile.STATE_CONNECTED }
        icon.contentDescription = context.getString(if (connected) R.string.live_bt_connected else R.string.live_bt_on)
    }
}
