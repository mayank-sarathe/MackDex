package io.github.mackdex.services

import android.view.KeyEvent
import io.github.mackdex.desktop.AppSwitcher
import io.github.mackdex.desktop.ShellLayout

/**
 * The keyboard shortcuts of the desktop in use: the Mac ones (Cmd is the Windows key), the Windows
 * ones (Win+D, Win+E, Alt+F4, Alt+Tab ...) and ChromeOS's. It only decides what a key press means;
 * what each shortcut does is up to the [Actions] it is given.
 */
class ShortcutRouter(private val actions: Actions) {

    interface Actions {
        val layout: ShellLayout
        val barDockLayout: Boolean
        val appSwitcher: AppSwitcher
        fun showAppSwitcher(backwards: Boolean)
        fun launchAssistant()
        fun openTerminal()
        fun openShellSettings()
        fun openFiles()
        fun showDesktop()
        fun toggleMissionControl()
        fun toggleAppMenu()
        fun toggleClipboard()
        fun toggleEmoji()
        fun toggleControlPanel()
        fun toggleNotifications()
        fun startSnip()
        fun takeScreenshot()
        fun lockScreen()
        fun closeFrontApp()
        fun minimizeFrontApp()
        fun tileFrontApp(mode: String)
        /** The shortcuts the person has recorded themselves. */
        val customShortcuts: List<CustomShortcuts.Entry>
        fun switchLayout(id: String)
        fun cycleLayout()
        fun openApp(packageName: String)
    }

    /** Does [act]. */
    private fun run(act: CustomShortcuts.Act) {
        when (act) {
            CustomShortcuts.Act.DESKTOP -> actions.showDesktop()
            CustomShortcuts.Act.FILES -> actions.openFiles()
            CustomShortcuts.Act.LOCK -> actions.lockScreen()
            CustomShortcuts.Act.MENU -> actions.toggleAppMenu()
            CustomShortcuts.Act.CONTROL -> actions.toggleControlPanel()
            CustomShortcuts.Act.NOTIFICATIONS -> actions.toggleNotifications()
            CustomShortcuts.Act.CLIPBOARD -> actions.toggleClipboard()
            CustomShortcuts.Act.EMOJI -> actions.toggleEmoji()
            CustomShortcuts.Act.ASSISTANT -> actions.launchAssistant()
            CustomShortcuts.Act.SETTINGS -> actions.openShellSettings()
            CustomShortcuts.Act.MINIMIZE -> actions.minimizeFrontApp()
            CustomShortcuts.Act.CLOSE -> actions.closeFrontApp()
            CustomShortcuts.Act.TILE_LEFT -> actions.tileFrontApp("tiled-left")
            CustomShortcuts.Act.TILE_RIGHT -> actions.tileFrontApp("tiled-right")
            CustomShortcuts.Act.MAXIMIZE -> actions.tileFrontApp("maximized")
            CustomShortcuts.Act.SNIP -> actions.startSnip()
            CustomShortcuts.Act.SCREENSHOT -> actions.takeScreenshot()
            CustomShortcuts.Act.TERMINAL -> actions.openTerminal()
            CustomShortcuts.Act.OVERVIEW -> actions.toggleMissionControl()
        }
    }

    /** A shortcut the person made: true when [event] is one and its job was done. */
    fun handleCustom(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
        val list = actions.customShortcuts
        if (list.isEmpty()) return false
        val pressed = CustomShortcuts.bindingOf(event) ?: return false
        val entry = list.firstOrNull { it.binding == pressed } ?: return false
        val action = entry.action
        when {
            action == "layout:next" -> actions.cycleLayout()
            action.startsWith("layout:") -> actions.switchLayout(action.removePrefix("layout:"))
            action.startsWith("app:") -> actions.openApp(action.removePrefix("app:"))
            action.startsWith("act:") -> CustomShortcuts.Act.fromId(action.removePrefix("act:"))?.let { run(it) } ?: return false
            else -> return false
        }
        return true
    }

    private val layout get() = actions.layout

    private var searchKeyAlone = false

    /** ChromeOS shortcuts: Search key opens the launcher; Alt+[ / ] snap; Shift+Esc and F5 show overview; Ctrl+Shift+L locks. */
    private fun chrome(event: KeyEvent, down: Boolean): Boolean {
        val key = event.keyCode
        val isMeta = key == KeyEvent.KEYCODE_META_LEFT || key == KeyEvent.KEYCODE_META_RIGHT
        if (isMeta) {
            if (down && event.repeatCount == 0) searchKeyAlone = true
            if (!down && searchKeyAlone) { searchKeyAlone = false; actions.toggleAppMenu() }
            return false
        }
        if (down) searchKeyAlone = false
        if (!down || event.repeatCount != 0) return false
        when {
            event.isAltPressed && key == KeyEvent.KEYCODE_LEFT_BRACKET -> actions.tileFrontApp("tiled-left")
            event.isAltPressed && key == KeyEvent.KEYCODE_RIGHT_BRACKET -> actions.tileFrontApp("tiled-right")
            event.isAltPressed && key == KeyEvent.KEYCODE_EQUALS -> actions.tileFrontApp("maximized")
            event.isShiftPressed && key == KeyEvent.KEYCODE_ESCAPE -> actions.toggleMissionControl()
            key == KeyEvent.KEYCODE_F5 && !event.isCtrlPressed -> actions.toggleMissionControl()
            event.isCtrlPressed && event.isShiftPressed && key == KeyEvent.KEYCODE_L -> actions.lockScreen()
            event.isCtrlPressed && event.isShiftPressed && key == KeyEvent.KEYCODE_F5 -> actions.startSnip()
            event.isMetaPressed && key == KeyEvent.KEYCODE_V -> actions.toggleClipboard()
            event.isMetaPressed && key == KeyEvent.KEYCODE_PERIOD -> actions.toggleEmoji()
            else -> return false
        }
        return true
    }

    private fun windows(event: KeyEvent): Boolean {
        val key = event.keyCode
        // Alt+Tab switcher: Tab cycles while Alt is held, letting go of Alt switches.
        val down = event.action == KeyEvent.ACTION_DOWN
        if (!down && (key == KeyEvent.KEYCODE_ALT_LEFT || key == KeyEvent.KEYCODE_ALT_RIGHT) && actions.appSwitcher.isShowing) {
            actions.appSwitcher.commit(); return false
        }
        if (down && actions.appSwitcher.isShowing) when (key) {
            KeyEvent.KEYCODE_TAB -> { if (event.isShiftPressed) actions.appSwitcher.previous() else actions.appSwitcher.next(); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { actions.appSwitcher.next(); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { actions.appSwitcher.previous(); return true }
            KeyEvent.KEYCODE_ESCAPE -> { actions.appSwitcher.hide(); return true }
        }
        if (down && key == KeyEvent.KEYCODE_TAB && event.isAltPressed && !event.isMetaPressed) {
            actions.showAppSwitcher(event.isShiftPressed); return true
        }
        if (layout == ShellLayout.SHELF && chrome(event, down)) return true
        if (event.repeatCount != 0) return false
        if (event.isAltPressed && key == KeyEvent.KEYCODE_F4) { actions.closeFrontApp(); return true }
        if (!event.isMetaPressed || event.isCtrlPressed) return false
        if (event.isShiftPressed && key != KeyEvent.KEYCODE_S) return false
        when (key) {
            KeyEvent.KEYCODE_D -> actions.showDesktop()
            KeyEvent.KEYCODE_E -> actions.openFiles()
            KeyEvent.KEYCODE_L -> actions.lockScreen()
            KeyEvent.KEYCODE_TAB -> actions.toggleMissionControl()
            KeyEvent.KEYCODE_S -> if (event.isShiftPressed) actions.startSnip() else actions.toggleAppMenu()
            KeyEvent.KEYCODE_V -> actions.toggleClipboard()
            KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_SEMICOLON -> actions.toggleEmoji()
            KeyEvent.KEYCODE_I -> actions.openShellSettings()
            KeyEvent.KEYCODE_A -> {
                if (layout == ShellLayout.SHELF) actions.launchAssistant() else actions.toggleControlPanel()
            }
            KeyEvent.KEYCODE_C -> actions.launchAssistant()
            KeyEvent.KEYCODE_N -> actions.toggleNotifications()
            KeyEvent.KEYCODE_DPAD_LEFT -> actions.tileFrontApp("tiled-left")
            KeyEvent.KEYCODE_DPAD_RIGHT -> actions.tileFrontApp("tiled-right")
            KeyEvent.KEYCODE_DPAD_UP -> actions.tileFrontApp("maximized")
            KeyEvent.KEYCODE_DPAD_DOWN -> actions.minimizeFrontApp()
            else -> return false
        }
        return true
    }

    /**
     * HyperOS (and some other makers' systems) act on the Windows/Cmd key themselves, before MackDex sees it, so
     * Win+A would also open their control centre. Ctrl+Alt plus the same letter does the same job without that:
     * it is handled here as if Win/Cmd had been held. True when [event] was such a shortcut and it was used.
     */
    fun handleChordAlias(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
        if (!event.isCtrlPressed || !event.isAltPressed || event.isMetaPressed) return false
        val key = event.keyCode
        if (key == KeyEvent.KEYCODE_ESCAPE) { actions.toggleAppMenu(); return true }
        val aliased = when (key) {
            KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_V,
            KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_PERIOD,
            KeyEvent.KEYCODE_H, KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_COMMA,
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
            else -> false
        }
        if (!aliased) return false
        val meta = KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON or (event.metaState and KeyEvent.META_SHIFT_MASK)
        val asMeta = KeyEvent(event.downTime, event.eventTime, KeyEvent.ACTION_DOWN, key, 0, meta)
        // The Mac layout has no Cmd+arrow window keys: its tiling pair is Cmd+Ctrl+arrow.
        val routed = if (actions.barDockLayout && key in setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP))
            KeyEvent(event.downTime, event.eventTime, KeyEvent.ACTION_DOWN, key, 0, meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        else asMeta
        return handle(routed)
    }

    fun handle(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val key = event.keyCode
        // App switcher: Cmd+Tab (or Alt+Tab) opens it, Tab cycles, letting go of Cmd switches.
        if (actions.barDockLayout) {
            if (down && event.isCtrlPressed && event.isAltPressed && key == KeyEvent.KEYCODE_G) { actions.launchAssistant(); return true }
            if (!down && (key == KeyEvent.KEYCODE_META_LEFT || key == KeyEvent.KEYCODE_META_RIGHT ||
                        key == KeyEvent.KEYCODE_ALT_LEFT || key == KeyEvent.KEYCODE_ALT_RIGHT) && actions.appSwitcher.isShowing) {
                actions.appSwitcher.commit()
                return false
            }
            if (down && actions.appSwitcher.isShowing) {
                when (key) {
                    KeyEvent.KEYCODE_TAB -> { if (event.isShiftPressed) actions.appSwitcher.previous() else actions.appSwitcher.next(); return true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { actions.appSwitcher.next(); return true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { actions.appSwitcher.previous(); return true }
                    KeyEvent.KEYCODE_Q -> { actions.appSwitcher.quitSelected(); return true }
                    KeyEvent.KEYCODE_ESCAPE -> { actions.appSwitcher.hide(); return true }
                }
            }
            if (down && key == KeyEvent.KEYCODE_TAB && (event.isMetaPressed || event.isAltPressed) && !event.isCtrlPressed) {
                actions.showAppSwitcher(event.isShiftPressed)
                return true
            }
        }
        if (!down) return false
        // Alt+F4 closes the window in front, in every layout.
        if (key == KeyEvent.KEYCODE_F4 && event.isAltPressed && event.repeatCount == 0) { actions.closeFrontApp(); return true }
        // Ctrl+Alt+T opens the terminal.
        if (key == KeyEvent.KEYCODE_T && event.isCtrlPressed && event.isAltPressed) {
            actions.openTerminal()
            return true
        }
        // Cmd+Tab and Alt+Tab were handled above by MackDex's own App Switcher.
        // Ctrl+Up and F3: Mission Control.
        if ((key == KeyEvent.KEYCODE_DPAD_UP && event.isCtrlPressed && !event.isMetaPressed) ||
            key == KeyEvent.KEYCODE_F3
        ) {
            actions.toggleMissionControl()
            return true
        }
        if (!actions.barDockLayout) return windows(event)
        if (event.repeatCount != 0 || !event.isMetaPressed) return false
        if (event.isCtrlPressed) when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { actions.tileFrontApp("tiled-left"); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { actions.tileFrontApp("tiled-right"); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_F -> { actions.tileFrontApp("maximized"); return true }
        }
        if (event.isCtrlPressed && key == KeyEvent.KEYCODE_SPACE) { actions.toggleEmoji(); return true }
        if (event.isCtrlPressed || event.isAltPressed) return false
        when (key) {
            KeyEvent.KEYCODE_H, KeyEvent.KEYCODE_M -> actions.minimizeFrontApp()
            KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_W -> actions.closeFrontApp()
            KeyEvent.KEYCODE_COMMA -> actions.openShellSettings()
            KeyEvent.KEYCODE_3 -> if (event.isShiftPressed) actions.takeScreenshot() else return false
            KeyEvent.KEYCODE_4 -> if (event.isShiftPressed) actions.startSnip() else return false
            KeyEvent.KEYCODE_V -> if (event.isShiftPressed) actions.toggleClipboard() else return false
            else -> return false
        }
        return true
    }
}
