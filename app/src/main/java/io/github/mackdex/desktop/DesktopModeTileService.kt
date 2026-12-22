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

/** Quick Settings tile: on = MackDex desktop, off = the device's own launcher. */
class DesktopModeTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    // The switch takes seconds and changes system state; it must finish even when Android ends this service
    // as the shade closes, so it runs in a scope that belongs to the process, not to the service.

    override fun onStartListening() = refresh()

    override fun onTileAdded() {
        super.onTileAdded()
        // Android adds a new tile at the end, out of sight; bring it to the front once if we are allowed to.
        moveToFront(applicationContext)
    }

    override fun onClick() {
        if (switching) return
        switching = true
        work.launch {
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

    /** Says what is missing: MackDex has not been paired yet. */
    private fun askForShizuku() {
        toast(getString(R.string.desktop_mode_needs_shizuku))
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val on = DesktopMode.isOn(this)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            tile.subtitle = getString(when {
                on -> R.string.desktop_mode_on
                resources.configuration.smallestScreenWidthDp < 600 -> R.string.desktop_mode_off_phone
                else -> R.string.desktop_mode_off
            })
        tile.updateTile()
    }

    private fun toast(message: String) =
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val TILE_SPEC = "custom(io.github.mackdex/.desktop.DesktopModeTileService)"
        private const val PREF_ORDERED = "tile_ordered"
        private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        @Volatile private var switching = false

        /**
         * Puts the tile next to the first quick tiles so it is one tap away, without the user dragging it up.
         * Runs once per install (afterwards the user's own placement is respected) and only when MackDex may
         * write secure settings; otherwise it tries again when that permission appears. Everything else in
         * the list keeps its order.
         */
        fun moveToFront(context: android.content.Context) {
            val app = context.applicationContext
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                try {
                    val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
                    if (prefs.getBoolean(PREF_ORDERED, false) || !ShizukuManager.hasPermission) return@launch
                    // Apps may not read this setting on every system, so it goes through the helper (shell access).
                    val read = ShizukuManager.exec("settings get secure sysui_qs_tiles")
                    if (!read.ok) return@launch
                    val current = read.stdout.trim()
                    val parts = Regex("custom\\([^)]*\\)|[^,]+").findAll(current).map { it.value }.toMutableList()
                    if (!parts.remove(TILE_SPEC)) return@launch   // not added yet
                    // Xiaomi shows Wi-Fi and mobile data as big tiles first; the small ones start at Bluetooth.
                    val at = parts.indexOf("bt").takeIf { it >= 0 } ?: 0
                    parts.add(at, TILE_SPEC)
                    val write = ShizukuManager.exec("settings put secure sysui_qs_tiles '" + parts.joinToString(",") + "'")
                    if (write.ok) prefs.edit().putBoolean(PREF_ORDERED, true).apply()
                    else Log.w("MackDex/DesktopMode", "Could not move the tile: ${write.describeFailure()}")
                } catch (e: Exception) {
                    Log.w("MackDex/DesktopMode", "Could not move the tile: $e")
                }
            }
        }
    }
}
