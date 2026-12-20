package io.github.mackdex.services

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.privileged.ShizukuManager
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The menus a desktop has: the ones in the top bar of the macOS layout (File, Edit, View, Go,
 * Window, Help and the menu behind the app's name), the system menu behind the logo, and the menu
 * of the green button. Android apps do not hand their own menus to the system, so these hold the
 * actions that work for any app. With no app in front the menus belong to the desktop itself,
 * which is Finder.
 */
class GlobalMenus(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val host: Host
) {
    interface Host {
        val layout: ShellLayout
        val windowActions: WindowActions
        val tray: TrayStatus
        fun frontPackage(): String?
        fun appLabel(packageName: String): CharSequence
        fun showBarMenu(anchor: View, entries: List<MenuEntry>)
        fun launchApp(mode: String?, packageName: String?, intent: Intent? = null, newInstance: Boolean = false)
        fun openAccount(page: Int)
        fun openFiles()
        fun lockScreen()
        fun showPowerMenu()
        fun switchToTabletMode()
        fun takeScreenshot()
        fun toggleMissionControl()
        fun showAppMenu()
        fun showAppSwitcher()
        fun goHome()
        fun back()
    }

    private val handler = Handler(Looper.getMainLooper())

    private fun item(label: Int, shortcut: String? = null, action: () -> Unit) =
        MenuEntry(context.getString(label), shortcut, action = action)

    private fun separator() = MenuEntry(null)

    private fun sendKeys(command: String): () -> Unit = {
        scope.launch {
            if (ShizukuManager.exec("input $command").exitCode != 0) Toast.makeText(context, R.string.win_needs_shizuku, Toast.LENGTH_LONG).show()
        }
    }

    /** The menu of the green button: tile the window to a side of the screen, or fill it. */
    fun windowTileEntries(): List<MenuEntry> = if (host.layout == ShellLayout.SHELF) listOf(
        item(R.string.chrome_snap_left, "Alt+[") { host.windowActions.tile("tiled-left") },
        item(R.string.chrome_snap_right, "Alt+]") { host.windowActions.tile("tiled-right") },
        item(R.string.chrome_maximize, "Alt+=") { host.windowActions.tile("maximized") },
        separator(),
        item(R.string.chrome_float) { host.windowActions.toggleMaximize() }
    ) else listOf(
        item(R.string.win_tile_left) { host.windowActions.tile("tiled-left") },
        item(R.string.win_tile_right) { host.windowActions.tile("tiled-right") },
        item(R.string.win_fill) { host.windowActions.tile("maximized") },
        separator(),
        item(R.string.win_float) { host.windowActions.toggleMaximize() }
    )

    /** The menu behind the logo, the counterpart of a desktop's system menu. */
    fun systemMenuEntries(): List<MenuEntry> = listOf(
        item(R.string.gm_about_mackdex) { host.openAccount(1) },
        item(R.string.gm_account) { host.openAccount(0) },
        separator(),
        item(R.string.gm_system_settings) { host.launchApp(null, null, Intent(Settings.ACTION_SETTINGS)) },
        item(R.string.gm_app_store) {
            host.launchApp(null, "com.android.vending")
        },
        separator(),
        item(R.string.gm_force_quit) { host.windowActions.forceQuitFront() },
        separator(),
        item(R.string.gm_sleep) { host.lockScreen() },
        item(R.string.gm_restart) { host.showPowerMenu() },
        item(R.string.gm_shut_down) { host.showPowerMenu() },
        separator(),
        item(R.string.menu_lock) { host.lockScreen() },
        separator(),
        MenuEntry((if (host.tray.pinned) "✓ " else "    ") + context.getString(R.string.net_menu_entry)) { host.tray.setPinned(!host.tray.pinned) },
        item(R.string.gm_mackdex_settings) { host.launchApp(null, context.packageName) },
        MenuEntry(context.getString(R.string.shell_layout_title), enabled = false)
    ) + listOf(
        ShellLayout.BAR_DOCK to R.string.layout_name_bar_dock,
        ShellLayout.CENTERED to R.string.layout_name_centered,
        ShellLayout.CLASSIC to R.string.layout_name_classic,
        ShellLayout.SHELF to R.string.layout_name_shelf
    ).map { (layout, name) ->
        // The shell rebuilds itself when this setting changes.
        item(name) { prefs.edit { putString(ShellLayout.PREFERENCE, layout.id) } }
    } + listOf(
        separator(),
        item(R.string.menu_tablet_mode) { host.switchToTabletMode() },
        item(R.string.menu_screenshot) {
            // Wait for the menu to leave the screen so it is not in the picture.
            handler.postDelayed({ host.takeScreenshot() }, 350)
        }
    )

    /**
     * Fills the top bar with the menus a desktop's menu bar has. Android apps do not hand
     * their own menus to the system, so these hold the actions that work for any app.
     * With no app in front the menus belong to the desktop itself, which is Finder.
     */
    fun build(bar: View) {
        val row = bar.findViewById<LinearLayout>(R.id.top_menus)
        val title = bar.findViewById<TextView>(R.id.top_app_title)
        fun front() = host.frontPackage()
        val allWindows: () -> Unit = { host.toggleMissionControl() }
        val home: () -> Unit = { host.goHome() }
        val settings: () -> Unit = { host.launchApp(null, context.packageName) }

        title.setOnClickListener { anchor ->
            val target = front()
            val name = target?.let { host.appLabel(it) } ?: context.getString(R.string.desktop_title)
            host.showBarMenu(anchor, if (target == null) listOf(
                MenuEntry(context.getString(R.string.gm_about_app, name), action = settings),
                separator(),
                item(R.string.gm_settings, "Ctrl+,", settings),
                separator(),
                item(R.string.gm_all_windows, action = allWindows),
                separator(),
                item(R.string.menu_lock) { host.lockScreen() }
            ) else listOf(
                MenuEntry(context.getString(R.string.gm_about_app, name)) {
                    host.launchApp(
                        null, null, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData("package:$target".toUri())
                    )
                },
                separator(),
                MenuEntry(context.getString(R.string.gm_hide_app, name), "Ctrl+H") { host.windowActions.minimizeFront() },
                item(R.string.gm_all_windows, action = allWindows),
                separator(),
                MenuEntry(context.getString(R.string.gm_quit_app, name), "Ctrl+Q") { host.windowActions.closeFront() }
            ))
        }
        val menus: List<Pair<Int, () -> List<MenuEntry>>> = listOf(
            R.string.gm_file to {
                val target = front()
                if (target == null) listOf(
                    item(R.string.gm_new_finder_window, "Ctrl+N") { host.openFiles() },
                    separator(),
                    item(R.string.gm_all_apps) { host.showAppMenu() }
                ) else listOf(
                    item(R.string.gm_new_window, "Ctrl+N") { host.launchApp(null, target, newInstance = true) },
                    separator(),
                    item(R.string.gm_close_window, "Ctrl+W") { host.windowActions.closeFront() }
                )
            },
            R.string.gm_edit to {
                listOf(
                    item(R.string.gm_undo, "Ctrl+Z", sendKeys("keycombination 113 54")),
                    item(R.string.gm_redo, "Ctrl+Shift+Z", sendKeys("keycombination 113 59 54")),
                    separator(),
                    item(R.string.gm_cut, "Ctrl+X", sendKeys("keyevent KEYCODE_CUT")),
                    item(R.string.gm_copy, "Ctrl+C", sendKeys("keyevent KEYCODE_COPY")),
                    item(R.string.gm_paste, "Ctrl+V", sendKeys("keyevent KEYCODE_PASTE")),
                    separator(),
                    item(R.string.gm_select_all, "Ctrl+A", sendKeys("keycombination 113 29"))
                )
            },
            R.string.gm_view to {
                listOfNotNull(
                    item(R.string.gm_toggle_full_screen) { host.windowActions.toggleMaximize() }.takeIf { front() != null },
                    separator().takeIf { front() != null },
                    item(R.string.gm_show_desktop, action = home),
                    item(R.string.gm_all_windows, action = allWindows)
                )
            },
            R.string.gm_go to {
                listOf(
                    item(R.string.win_back, "Alt+Left") { host.back() },
                    item(R.string.win_forward, "Alt+Right") { host.windowActions.goForward() },
                    separator(),
                    item(R.string.gm_home, action = home),
                    item(R.string.win_recents, action = allWindows)
                )
            },
            R.string.gm_window to {
                listOf(
                    item(R.string.gm_minimize, "Ctrl+M") { host.windowActions.minimizeFront() },
                    item(R.string.gm_zoom) { host.windowActions.toggleMaximize() },
                    separator(),
                    item(R.string.gm_all_windows, action = allWindows),
                    item(R.string.gm_app_switcher, "Cmd+Tab") { host.showAppSwitcher() },
                    separator(),
                    item(R.string.gm_close_window, "Ctrl+W") { host.windowActions.closeFront() }
                )
            },
            R.string.gm_help to {
                listOf(
                    item(R.string.gm_help_online) {
                        host.launchApp(
                            null, null,
                            Intent(Intent.ACTION_VIEW, "https://github.com/mayank-sarathe/MackDex#setup".toUri())
                        )
                    },
                    separator(),
                    item(R.string.gm_about_mackdex, action = settings)
                )
            }
        )
        val side = Utils.dpToPx(context, 9)
        for ((name, entries) in menus) {
            val label = TextView(row.context).apply {
                setText(name)
                setTextColor(0xD9FFFFFF.toInt())
                textSize = 13f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(side, 0, side, 0)
                setBackgroundResource(R.drawable.win_btn_bg)
                setOnClickListener { host.showBarMenu(it, entries()) }
            }
            row.addView(
                label,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
            )
        }
    }
}
