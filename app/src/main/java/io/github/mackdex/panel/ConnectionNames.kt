package io.github.mackdex.panel

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import io.github.mackdex.privileged.ShizukuManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The names the control panel shows under its Wi-Fi and Bluetooth cards. Both return
 * null when the name cannot be read, and the card then just says On.
 */
object ConnectionNames {
    private const val TAG = "MackDex/Names"
    private const val PROFILE_TIMEOUT_MS = 1_500L
    private val connectedTo = Regex("Wifi is connected to \"(.+)\"")

    /**
     * Android only gives an app the network name with location access, so ask the
     * shell instead; MackDex does not need to know where the tablet is.
     */
    suspend fun wifi(context: Context): String? {
        val result = ShizukuManager.exec("cmd wifi status")
        if (result.exitCode != 0) return null
        return connectedTo.find(result.stdout)?.groupValues?.get(1)
    }

    /** The first connected audio or headset device, if any. */
    suspend fun bluetooth(context: Context): String? {
        val granted = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (!granted || adapter == null) return null
        return try {
            if (!adapter.isEnabled) return null
            connectedName(context, adapter, BluetoothProfile.A2DP)
                ?: connectedName(context, adapter, BluetoothProfile.HEADSET)
        } catch (e: SecurityException) {
            Log.w(TAG, "Bluetooth device names need the Nearby devices permission", e)
            null
        }
    }

    private suspend fun connectedName(
        context: Context, adapter: BluetoothAdapter, profile: Int
    ): String? = withTimeoutOrNull(PROFILE_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(which: Int, proxy: BluetoothProfile) {
                    val name = try {
                        proxy.connectedDevices.firstOrNull()?.let { it.alias ?: it.name }
                    } catch (e: SecurityException) {
                        null
                    }
                    adapter.closeProfileProxy(which, proxy)
                    if (continuation.isActive) continuation.resume(name)
                }

                override fun onServiceDisconnected(which: Int) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
            if (!adapter.getProfileProxy(context, listener, profile)) continuation.resume(null)
        }
    }
}
