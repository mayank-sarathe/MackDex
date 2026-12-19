package io.github.mackdex.wrappers

import android.annotation.SuppressLint
import android.bluetooth.IBluetoothManager
import android.content.AttributionSource
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi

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
            check(io.github.mackdex.engine.Engine.isRunning()) { "helper not running" }
            viaEngine = true
            binder = io.github.mackdex.engine.Engine.binderFor("bluetooth_manager")
            binder?.linkToDeath(deathRecipient, 0)
            bluetoothManager = IBluetoothManager.Stub.asInterface(binder)
        }
    }

    fun isAlive() = binder?.isBinderAlive == true && bluetoothManager != null

    @RequiresApi(Build.VERSION_CODES.S)
    fun setBluetoothEnabled(enabled: Boolean): Boolean {
        return io.github.mackdex.engine.Engine.setBluetooth(enabled)
    }
}