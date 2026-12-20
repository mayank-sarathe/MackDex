package io.github.mackdex.services

import android.content.SharedPreferences
import android.view.KeyEvent

/**
 * The configurable shortcuts that act when a key is let go: Alt plus a letter opens an app or does
 * a job (lock, settings, browser ...), Alt plus the arrows moves the window in front, Alt+Shift+1..4
 * sends it to another display, and a few single keys (Menu, F10, Home, the Windows key) do theirs.
 * Each is switched on or off in Settings, Keyboard. It decides what a key means; [Actions] does it.
 */
class AltShortcuts(private val prefs: SharedPreferences, private val actions: Actions) {

    /** The window in front: its task and its app. */
    class FrontTask(val id: Int, val packageName: String)

    interface Actions {
        val appMenuVisible: Boolean
        fun hideAppMenu()
        fun toggleAppMenu()
        fun lockScreen()
        fun openSettings()
        fun openApp(packageName: String)
        fun goHome()
        fun togglePin()
        fun toggleSoftKeyboard()
        fun softReboot()
        fun back()
        fun recents()
        fun quickSettings()
        fun splitScreen()
        fun frontTask(): FrontTask?
        /** Resizes a task with the window-mode helper ("maximized", "tiled-left", "tiled-right", "standard", "portrait"). */
        fun resizeTask(mode: String, taskId: Int)
        /** Starts [packageName] in [mode] (a new window when [newInstance]), without remembering the mode. */
        fun launchInMode(mode: String, packageName: String, newInstance: Boolean)
        fun launchOnDisplay(packageName: String, displayIndex: Int)
        fun newInstance(packageName: String)
        fun displayCount(): Int
    }

    private fun on(key: String, default: Boolean) = prefs.getBoolean(key, default)
    private fun app(key: String, default: String = "") = prefs.getString(key, default).orEmpty()

    /** True when [event] (a key being let go) was used. */
    fun handleKeyUp(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (key == KeyEvent.KEYCODE_ESCAPE && actions.appMenuVisible) { actions.hideAppMenu(); return true }
        return if (event.isAltPressed) alt(event) else single(key)
    }

    private fun alt(event: KeyEvent): Boolean {
        val key = event.keyCode
        when (key) {
            KeyEvent.KEYCODE_L -> if (on("enable_lock_desktop", true)) actions.lockScreen()
            KeyEvent.KEYCODE_P -> if (on("enable_open_settings", true)) actions.openSettings()
            KeyEvent.KEYCODE_T -> if (on("enable_open_terminal", false)) actions.openApp(app("app_terminal", "com.termux"))
            KeyEvent.KEYCODE_Q -> if (on("enable_expand_notifications", true)) actions.quickSettings()
            KeyEvent.KEYCODE_W -> if (on("enable_toggle_pin", true)) actions.togglePin()
            KeyEvent.KEYCODE_M -> if (on("enable_open_music", true)) actions.openApp(app("app_music"))
            KeyEvent.KEYCODE_B -> if (on("enable_open_browser", true)) actions.openApp(app("app_browser"))
            KeyEvent.KEYCODE_A -> if (on("enable_open_assist", true)) actions.openApp(app("app_assistant"))
            KeyEvent.KEYCODE_R -> if (on("enable_open_rec", true)) actions.openApp(app("app_rec"))
            KeyEvent.KEYCODE_D -> actions.goHome()
            KeyEvent.KEYCODE_O -> actions.toggleSoftKeyboard()
            KeyEvent.KEYCODE_F12 -> actions.softReboot()
            // Window management on the window in front.
            KeyEvent.KEYCODE_F3 -> actions.frontTask()?.let { actions.resizeTask("portrait", it.id) }
            KeyEvent.KEYCODE_DPAD_UP -> arrow(event, "maximized")
            KeyEvent.KEYCODE_DPAD_LEFT -> return arrow(event, "tiled-left")
            KeyEvent.KEYCODE_DPAD_RIGHT -> return arrow(event, "tiled-right")
            KeyEvent.KEYCODE_DPAD_DOWN -> arrow(event, "standard")
            else -> if (event.isShiftPressed) shiftNumber(key)
        }
        return false
    }

    /** Alt+arrow resizes the window in front; with Shift it opens a new window in that mode instead. True when there was a window. */
    private fun arrow(event: KeyEvent, mode: String): Boolean {
        val task = actions.frontTask() ?: return false
        if (event.isShiftPressed) actions.launchInMode(mode, task.packageName, newInstance = true)
        else actions.resizeTask(mode, task.id)
        return true
    }

    /** Alt+Shift+1..4 sends the window in front to that display; Alt+Shift+N opens a new window of the app. */
    private fun shiftNumber(key: Int) {
        val index = when (key) {
            KeyEvent.KEYCODE_1 -> 0
            KeyEvent.KEYCODE_2 -> 1
            KeyEvent.KEYCODE_3 -> 2
            KeyEvent.KEYCODE_4 -> 3
            KeyEvent.KEYCODE_N -> 4
            else -> return
        }
        val task = actions.frontTask() ?: return
        if (index == 4) { if (on("enable_new_instance", true)) actions.newInstance(task.packageName) }
        else if (on("enable_tiling", true) && actions.displayCount() > index) actions.launchOnDisplay(task.packageName, index)
    }

    private fun single(key: Int): Boolean {
        when {
            key == KeyEvent.KEYCODE_CTRL_RIGHT && on("enable_ctrl_back", true) -> actions.back()
            key == KeyEvent.KEYCODE_MENU && on("enable_menu_recents", false) -> actions.recents()
            key == KeyEvent.KEYCODE_F10 && on("enable_f10", true) -> actions.splitScreen()
            (key == KeyEvent.KEYCODE_HOME || key == KeyEvent.KEYCODE_META_LEFT) && on("enable_open_menu", true) -> actions.toggleAppMenu()
            else -> return false
        }
        return true
    }
}
