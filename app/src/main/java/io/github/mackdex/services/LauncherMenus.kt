package io.github.mackdex.services

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.view.Display
import android.view.WindowManager
import io.github.mackdex.adapters.AppAdapter
import io.github.mackdex.desktop.ChromeLauncher
import io.github.mackdex.desktop.StartMenu
import io.github.mackdex.desktop.Win10StartMenu
import io.github.mackdex.models.App
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The launcher of each desktop that has one of its own: the Windows 11 Start menu, the ChromeOS
 * launcher and the Windows 10 Start menu. (macOS has the Launchpad, which is part of the shared
 * drawer.) They are built when first opened and kept; opening one fills it with the apps
 * installed now, less the ones the user hid.
 */
class LauncherMenus(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val host: Host
) {
    interface Host {
        val appClicks: AppAdapter.OnAppClickListener
        val preferSecondaryDisplay: Boolean
        val dockHeight: Int
        /** Takes down what a launcher covers: Task View, the control panel, the notification list. */
        fun closeOtherPanels()
        fun hide()
        fun showPowerMenu()
        fun openAccount()
        fun openFiles()
        fun openShellSettings()
        fun opened()
    }

    private var start: StartMenu? = null
    private var chrome: ChromeLauncher? = null
    private var win10: Win10StartMenu? = null

    /** Takes down whichever of the three is open. True if one was. */
    fun hideOpen(): Boolean {
        start?.takeIf { it.isShowing }?.let { it.hide(); return true }
        chrome?.takeIf { it.isShowing }?.let { it.hide(); return true }
        win10?.takeIf { it.isShowing }?.let { it.hide(); return true }
        return false
    }

    fun release() {
        start?.hide(); chrome?.hide(); win10?.hide()
    }

    private fun callbacks() = object : StartMenu.Callbacks {
        override fun dismiss() = host.hide()
        override fun power() { host.hide(); host.showPowerMenu() }
        override fun account() { host.hide(); host.openAccount() }
        override fun files() { host.hide(); host.openFiles() }
        override fun settings() { host.hide(); host.openShellSettings() }
    }

    private fun bounds(): android.graphics.Rect {
        val displayId = if (host.preferSecondaryDisplay) DeviceUtils.getSecondaryDisplay(context).displayId else Display.DEFAULT_DISPLAY
        return DeviceUtils.getDisplayBounds(context, displayId)
    }

    private fun ownPicture() = prefs.getString("user_icon_uri", "default")?.takeIf { it != "default" }?.let {
        Utils.getCircularBitmap(Utils.getBitmapFromUri(context, Uri.parse(it)))
    }

    /** The apps to list, loaded away from the main thread and handed over when ready. */
    private fun loadApps(deliver: (List<App>) -> Unit) {
        scope.launch(Dispatchers.Default) {
            val hidden = prefs.getStringSet("hidden_apps_grid", setOf())!!
            val apps = AppUtils.getInstalledApps(context).filterNot { hidden.contains(it.packageName) }
            withContext(Dispatchers.Main) { deliver(apps) }
        }
    }

    /** Windows 11's Start menu. */
    fun showStart() {
        host.closeOtherPanels()
        val menu = start ?: StartMenu(context, windowManager, host.appClicks, callbacks()).also { start = it }
        val system = AppUtils.isSystemApp(context, context.packageName)
        val ownName = prefs.getString("user_name", "").orEmpty()
        menu.setUser(ownName.ifEmpty { if (system) DeviceUtils.getUserName(context) else "" },
            ownPicture() ?: if (system) DeviceUtils.getUserIcon(context) else null)
        loadApps { menu.setApps(it) }
        val b = bounds()
        menu.show(host.dockHeight, b.width(), b.height())
        host.opened()
    }

    /** The ChromeOS launcher. */
    fun showChrome() {
        host.closeOtherPanels()
        val menu = chrome ?: ChromeLauncher(context, windowManager, host.appClicks, callbacks()).also { chrome = it }
        loadApps { menu.setApps(it) }
        val b = bounds()
        menu.show(host.dockHeight, b.width(), b.height())
        host.opened()
    }

    /** Windows 10's Start menu. */
    fun showWin10() {
        host.closeOtherPanels()
        val menu = win10 ?: Win10StartMenu(context, windowManager, host.appClicks, callbacks()).also { win10 = it }
        menu.setUser(null, ownPicture() ?: if (AppUtils.isSystemApp(context, context.packageName)) DeviceUtils.getUserIcon(context) else null)
        loadApps { menu.setApps(it) }
        val b = bounds()
        menu.show(host.dockHeight, b.width(), b.height())
        host.opened()
    }
}
