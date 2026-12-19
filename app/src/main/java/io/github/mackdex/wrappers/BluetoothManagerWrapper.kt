package io.github.mackdex.wrappers

import android.annotation.SuppressLint
import android.bluetooth.IBluetoothManager
import android.content.AttributionSource
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

class BluetoothManagerWrapper {

    private var binder: IBinder? = null
    private var viaEngine = false
    private var bluetoothManager: IBluetoothManager? = null

    private val deathRecipient = IBinder.DeathRecipient {
        synchronized(this) {
            bluetoothManager = null
            binder = null
        }
    }

    init {
        init()
    }

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    fun init() {
        synchronized(this) {
            if (bluetoothManager != null)
                return
            viaEngine = io.github.mackdex.engine.Engine.isRunning()
            binder = if (viaEngine) io.github.mackdex.engine.Engine.binderFor("bluetooth_manager")
            else ShizukuBinderWrapper(SystemServiceHelper.getSystemService("bluetooth_manager"))
            binder?.linkToDeath(deathRecipient, 0)
            bluetoothManager = IBluetoothManager.Stub.asInterface(binder)
        }
    }

    fun isAlive() = binder?.isBinderAlive == true && bluetoothManager != null

    @RequiresApi(Build.VERSION_CODES.S)
    fun setBluetoothEnabled(enabled: Boolean): Boolean {
        if (viaEngine) return io.github.mackdex.engine.Engine.setBluetooth(enabled)
        val packageName = "com.android.shell"
        val attributionSource =
            AttributionSource.Builder(if (viaEngine) io.github.mackdex.engine.Engine.SHELL_UID else Shizuku.getUid()).setPackageName(packageName).build()
        return if (enabled)
            bluetoothManager?.enable(attributionSource) ?: false
        else
            bluetoothManager?.disable(attributionSource, true) ?: false
    }
}