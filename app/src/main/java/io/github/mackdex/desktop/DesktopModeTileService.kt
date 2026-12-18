package io.github.mackdex.desktop

import android.os.Build
import android.service.quicksettings.Tile
import android.util.Log
import android.service.quicksettings.TileService
import android.widget.Toast
import io.github.mackdex.R
import io.github.mackdex.privileged.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

/** Quick Settings tile: on = MackDex desktop, off = the device's own launcher. */
class DesktopModeTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var switching = false

    override fun onStartListening() = refresh()

    override fun onClick() {
        if (switching) return
        switching = true
        scope.launch {
            val result = DesktopMode.toggle(applicationContext)
            switching = false
            Log.i("MackDex/DesktopMode", "Tile toggle result: $result")
            when (result) {
                DesktopMode.Result.Success -> Unit
                DesktopMode.Result.NeedsShizuku -> askForShizuku()
                is DesktopMode.Result.Failure -> toast(result.reason)
            }
            refresh()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Shizuku running but not yet allowed: show its prompt. Otherwise say what is missing. */
    private fun askForShizuku() {
        if (ShizukuManager.isRunning) {
            try {
                Shizuku.requestPermission(ShizukuManager.REQUEST_CODE)
                toast(getString(R.string.desktop_mode_allow_shizuku))
                return
            } catch (e: Exception) {
                Log.w("MackDex/DesktopMode", "Could not show the Shizuku prompt", e)
            }
        }
        toast(getString(R.string.desktop_mode_needs_shizuku))
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val on = DesktopMode.isOn(this)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            tile.subtitle = getString(if (on) R.string.desktop_mode_on else R.string.desktop_mode_off)
        tile.updateTile()
    }

    private fun toast(message: String) =
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
}
