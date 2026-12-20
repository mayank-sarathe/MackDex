package io.github.mackdex.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.SystemClock
import android.provider.Settings
import android.telephony.ServiceState
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager

/**
 * What the network looks like right now: how the device is connected, what the SIM is doing and how
 * fast data is moving. The dock's speed and SIM readout and the desktop's Network widget both draw
 * from one of these, so they always agree.
 *
 * Call [start] when something begins showing it and [stop] when that goes away; [sample] reads the
 * current state and measures speed against the previous sample.
 */
class NetworkStatus(private val context: Context, private val lteLabel: () -> String = { "4G" }) {

    enum class Link { WIFI, MOBILE, ETHERNET, OFFLINE }

    data class Snapshot(
        val airplane: Boolean,
        val link: Link,
        /** Connected, but the system found no working internet behind it (a captive or dead Wi-Fi). */
        val noInternet: Boolean,
        val vpn: Boolean,
        val simReady: Boolean,
        val inService: Boolean,
        /** Signal bars, 0 to 4. */
        val bars: Int,
        /** 5G, 4G, LTE+, 3G and so on; empty when there is no data link. */
        val type: String,
        /** Wi-Fi signal, 0 to 4, or -1 when the device is not on Wi-Fi (or the system will not say). */
        val wifiBars: Int,
        val carrier: String,
        val roaming: Boolean,
        val downBytesPerSecond: Double,
        val upBytesPerSecond: Double
    ) {
        val idle get() = downBytesPerSecond < IDLE_BPS && upBytesPerSecond < IDLE_BPS
    }

    private val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    // The "5G" of a 4G tower with a 5G carrier (non-standalone) is only in the display info.
    @Volatile private var overrideType = TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE
    private var callback: DisplayCallback? = null

    private var lastRx = TrafficStats.getTotalRxBytes()
    private var lastTx = TrafficStats.getTotalTxBytes()
    private var lastAt = SystemClock.elapsedRealtime()

    private inner class DisplayCallback : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
        override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) { overrideType = info.overrideNetworkType }
    }

    fun start() {
        if (callback != null) return
        val c = DisplayCallback()
        try {
            telephony?.registerTelephonyCallback(context.mainExecutor, c)
            callback = c
        } catch (_: SecurityException) {
        }
        // Speed is measured between samples: start from now, not from the last time this was used.
        lastRx = TrafficStats.getTotalRxBytes(); lastTx = TrafficStats.getTotalTxBytes(); lastAt = SystemClock.elapsedRealtime()
    }

    fun stop() {
        val c = callback ?: return
        callback = null
        try { telephony?.unregisterTelephonyCallback(c) } catch (_: Exception) {}
    }

    fun sample(): Snapshot {
        val airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

        val now = SystemClock.elapsedRealtime()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val seconds = ((now - lastAt) / 1000.0).coerceAtLeast(0.2)
        val down = if (rx >= 0 && lastRx >= 0) ((rx - lastRx) / seconds).coerceAtLeast(0.0) else 0.0
        val up = if (tx >= 0 && lastTx >= 0) ((tx - lastTx) / seconds).coerceAtLeast(0.0) else 0.0
        lastRx = rx; lastTx = tx; lastAt = now

        val caps = try { connectivity?.activeNetwork?.let { connectivity.getNetworkCapabilities(it) } } catch (_: SecurityException) { null }
        val link = when {
            caps == null -> Link.OFFLINE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Link.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Link.ETHERNET
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Link.MOBILE
            // A VPN on its own: the network under it decides, and it is not reported here.
            else -> Link.OFFLINE
        }
        val noInternet = caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        // No SIM (or one that is locked) and a SIM without service (out of range, airplane mode)
        // are told apart: the first has nothing to show, the second still has a carrier name.
        val simReady = telephony?.simState == TelephonyManager.SIM_STATE_READY
        val inService = try {
            simReady && telephony?.serviceState?.state == ServiceState.STATE_IN_SERVICE
        } catch (_: SecurityException) { simReady }
        val bars = if (inService) try { telephony?.signalStrength?.level ?: 0 } catch (_: SecurityException) { 0 } else 0

        val wifiBars = if (link == Link.WIFI) wifiLevel(caps?.signalStrength) else -1

        return Snapshot(
            airplane = airplane,
            link = link,
            noInternet = noInternet,
            vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
            simReady = simReady,
            inService = inService,
            bars = bars.coerceIn(0, 4),
            type = if (inService) networkType() else "",
            wifiBars = wifiBars,
            carrier = if (simReady) telephony?.networkOperatorName.orEmpty() else "",
            roaming = inService && telephony?.isNetworkRoaming == true,
            downBytesPerSecond = down,
            upBytesPerSecond = up
        )
    }

    /** What the carrier calls the connection: 5G, 4G or LTE, 3G, 2G; empty when there is no data link. */
    private fun networkType(): String = try {
        val label = lteLabel()
        val nsa5g = overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
                overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED
        // With Wi-Fi calling the data link reports IWLAN: show the radio the SIM is camped on.
        var radio = telephony?.dataNetworkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
        if (radio == TelephonyManager.NETWORK_TYPE_IWLAN || radio == TelephonyManager.NETWORK_TYPE_UNKNOWN)
            radio = telephony?.voiceNetworkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
        when (radio) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE ->
                if (nsa5g) "5G"
                else if (overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA ||
                    overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO
                ) "$label+" else label
            TelephonyManager.NETWORK_TYPE_UNKNOWN, TelephonyManager.NETWORK_TYPE_IWLAN -> ""
            TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_CDMA,
            TelephonyManager.NETWORK_TYPE_1xRTT, TelephonyManager.NETWORK_TYPE_IDEN -> "2G"
            TelephonyManager.NETWORK_TYPE_HSPAP -> "3G+"
            else -> "3G"
        }
    } catch (_: SecurityException) { "" }

    companion object {
        /** Wi-Fi signal in dBm as bars: 4 from -55, 3 from -67, 2 from -78, 1 from -88, else 0. -1 when not known. */
        fun wifiLevel(rssi: Int?): Int = when {
            rssi == null || rssi == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED -> -1
            rssi >= -55 -> 4
            rssi >= -67 -> 3
            rssi >= -78 -> 2
            rssi >= -88 -> 1
            else -> 0
        }

        /** Below this, in bytes a second, nothing is really moving. */
        const val IDLE_BPS = 1_000.0

        private val UNITS = arrayOf("B/s", "KB/s", "MB/s", "GB/s", "TB/s")

        /**
         * A speed as a number and the unit that suits it: bytes up to a thousand, then kilobytes,
         * megabytes, gigabytes and terabytes a second, so 19 KB/s reads "19" "KB/s" and 2 MB/s
         * reads "2.00" "MB/s". Large numbers lose their decimals to keep the text short.
         */
        fun parts(bytesPerSecond: Double): Pair<String, String> {
            var value = bytesPerSecond.coerceAtLeast(0.0)
            var unit = 0
            while (value >= 1_000 && unit < UNITS.lastIndex) { value /= 1_000; unit++ }
            val text = when {
                unit == 0 -> String.format(java.util.Locale.US, "%.0f", value)
                value >= 100 -> String.format(java.util.Locale.US, "%.0f", value)
                value >= 10 -> String.format(java.util.Locale.US, "%.1f", value)
                else -> String.format(java.util.Locale.US, "%.2f", value)
            }
            return text to UNITS[unit]
        }

        fun format(bytesPerSecond: Double): String = parts(bytesPerSecond).let { "${it.first} ${it.second}" }

        /** The preference that pins or unpins the readout in the dock, taskbar and menu bar. */
        const val PREF_PINNED = "show_network_widget"
    }
}
