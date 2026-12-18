package io.github.mackdex.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.Utils

class BatteryStatsReceiver(
    private val context: Context,
    private var batteryBtn: TextView,
    var showLevel: Boolean
) : BroadcastReceiver() {
    var level = 0

    init {
        val batteryManager = context.applicationContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        level = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        update(isUnplugged = !batteryManager.isCharging)
    }

    /** Points the receiver at the tray's battery view after the shell was rebuilt. */
    fun attach(view: TextView) {
        batteryBtn = view
        val batteryManager =
            context.applicationContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        update(isUnplugged = !batteryManager.isCharging)
    }

    override fun onReceive(context: Context, intent: Intent) {
        level = intent.extras!!.getInt("level")
        if (showLevel)
            batteryBtn.text = "$level%"
        update(isUnplugged = intent.extras!!.getInt("plugged") == 0)

    }

    private fun update(isUnplugged: Boolean) {
        if (isUnplugged)
            batteryBtn.setCompoundDrawablesWithIntrinsicBounds(
                AppCompatResources.getDrawable(
                    context,
                    Utils.getBatteryDrawable(level, false)
                ), null, null, null
            )
        else {
            batteryBtn.setCompoundDrawablesWithIntrinsicBounds(
                AppCompatResources.getDrawable(
                    context,
                    Utils.getBatteryDrawable(level, true)
                ), null, null, null
            )
            if (level == 100) {
                if (Utils.shouldPlayChargeComplete)
                    DeviceUtils.playEventSound(context, "charge_complete_sound")
                Utils.shouldPlayChargeComplete = false
            }
        }
    }
}
