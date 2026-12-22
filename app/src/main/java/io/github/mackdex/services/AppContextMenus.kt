package io.github.mackdex.services

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ShortcutInfo
import android.view.Display
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.graphics.Rect
import android.provider.Settings
import android.widget.ListView
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.mackdex.R
import io.github.mackdex.adapters.AppActionsAdapter
import io.github.mackdex.adapters.AppShortcutAdapter
import io.github.mackdex.adapters.DisplaysAdapter
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.desktop.WinStyle
import io.github.mackdex.drawer.AppFolder
import io.github.mackdex.drawer.AppFolders
import io.github.mackdex.models.Action
import io.github.mackdex.models.App
import io.github.mackdex.models.DockApp
import io.github.mackdex.models.WINDOWING_MODE_FREEFORM
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.ColorUtils
import io.github.mackdex.utils.DeepShortcutManager
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.Utils

/**
 * The menus that open on an app: the one from a dock or taskbar icon (pin, move, resize, snap,
 * close) and the one from an app in the launcher or drawer (shortcuts, manage, open as, add to,
 * folders). One is open at a time, it is tracked so it can be closed from outside (a rebuild, the
 * service ending), and closing it twice is harmless.
 */
class AppContextMenus(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val host: Host
) {
    interface Host {
        val windowManager: WindowManager
        val layout: ShellLayout
        val dockHeight: Int
        val preferSecondaryDisplay: Boolean
        val dockPinned: Boolean
        val appMenuVisible: Boolean
        fun hideAppMenu()
        fun loadPinnedApps()
        fun loadFavoriteApps()
        fun updateRunningTasks()
        fun updateAppMenu()
        fun resizeTask(taskId: Int, bounds: Rect)
        fun removeTask(taskId: Int)
        fun desktopAppPinned()
        fun launchApp(mode: String?, packageName: String?, intent: Intent? = null, app: App? = null,
                      displayId: Int = Display.DEFAULT_DISPLAY, newInstance: Boolean = false)
    }

    private val windowManager get() = host.windowManager
    private var current: View? = null

    val isShowing get() = current != null

    private fun open(view: View, params: WindowManager.LayoutParams) {
        close()
        windowManager.addView(view, params)
        current = view
    }

    fun close() {
        val view = current ?: return
        current = null
        if (view.isAttachedToWindow) try { windowManager.removeViewImmediate(view) } catch (_: IllegalArgumentException) {}
    }

    private fun appActions(app: App): ArrayList<Action> {
        val actions = ArrayList<Action>()
        if (DeepShortcutManager.hasHostPermission(context)) {
            if (!DeepShortcutManager.getShortcuts(app.packageName, context).isNullOrEmpty())
                actions.add(Action(R.drawable.ic_shortcuts, context.getString(R.string.shortcuts)))
        }
        actions.add(Action(R.drawable.ic_manage, context.getString(R.string.manage)))
        actions.add(Action(R.drawable.ic_launch_mode, context.getString(R.string.open_as)))
        if (DeviceUtils.getDisplays(context).size > 1)
            actions.add(Action(R.drawable.ic_add_to_desktop, context.getString(R.string.launch_in)))
        if (AppUtils.isPinned(context, app, AppUtils.PINNED_LIST))
            actions.add(Action(R.drawable.ic_remove_favorite, context.getString(R.string.remove)))
        if (pinActions(app).isNotEmpty())
            actions.add(Action(R.drawable.ic_pin, context.getString(R.string.add_to)))
        if (AppFolders.isEnabled(prefs))
            actions.add(Action(R.drawable.ic_folder, context.getString(R.string.move_to_folder)))

        return actions
    }

    private fun dockAppActions(app: DockApp): ArrayList<Action> {
        val actions = ArrayList<Action>()
        // Work Mode Meetings only has a dock entry while it runs; its stand-in package name must never be pinned.
        if (app.packageName == AppUtils.MEETING_KEY || app.packageName == AppUtils.ACCOUNT_KEY || app.packageName == AppUtils.BROWSER_KEY) { /* no pin / move */ }
        else if (AppUtils.isPinned(context, app, AppUtils.DOCK_PINNED_LIST)) {
            actions.add(Action(R.drawable.ic_unpin, context.getString(R.string.unpin)))
            actions.add(Action(R.drawable.ic_arrow_right, context.getString(R.string.move)))
        } else
            actions.add(Action(R.drawable.ic_pin, context.getString(R.string.pin)))

        if (app.tasks.isNotEmpty() && app.tasks[0].id != -1 && DeviceUtils.hasShizukuPermission()) {
            if (app.tasks[0].windowingMode == WINDOWING_MODE_FREEFORM) {
                actions.add(Action(R.drawable.ic_launch_mode, context.getString(R.string.resize)))
                actions.add(Action(R.drawable.ic_snap_top, context.getString(R.string.snap)))
            }
            actions.add(Action(R.drawable.ic_close, context.getString(R.string.close)))
        }
        return actions
    }

    private fun pinActions(app: App): ArrayList<Action> {
        val actions = ArrayList<Action>()
        if (!AppUtils.isPinned(context, app, AppUtils.PINNED_LIST))
            actions.add(Action(R.drawable.ic_add_favorite, context.getString(R.string.favorites)))
        if (!AppUtils.isPinned(context, app, AppUtils.DESKTOP_LIST))
            actions.add(Action(R.drawable.ic_add_to_desktop, context.getString(R.string.desktop)))
        if (!AppUtils.isPinned(context, app, AppUtils.DOCK_PINNED_LIST))
            actions.add(Action(R.drawable.ic_pin, context.getString(R.string.dock)))

        return actions
    }

    fun showDockApp(app: DockApp, anchor: View) {
        val view = LayoutInflater.from(context).inflate(R.layout.task_list, null)
        ColorUtils.applyMainColor(context, prefs, view)
        val layoutParams = Utils.makeWindowParams(-2, -2, context, host.preferSecondaryDisplay)
        view.setBackgroundResource(R.drawable.round_rect)
        ColorUtils.applyMainColor(context, prefs, view)
        if (host.layout.hasPanels) view.setBackgroundResource(io.github.mackdex.desktop.WinStyle(host.layout).panel)
        layoutParams.gravity = Gravity.BOTTOM or Gravity.START
        layoutParams.flags =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        layoutParams.y = Utils.dpToPx(context, 2) + host.dockHeight
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        layoutParams.x = location[0]
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE)
                close()

            false
        }
        val actionsLv = view.findViewById<ListView>(R.id.tasks_lv)
        actionsLv.adapter = AppActionsAdapter(context, dockAppActions(app))
        // "Left" and "Right" appear in two submenus: moving the icon and snapping the window.
        var snapMenuOpen = false
        actionsLv.setOnItemClickListener { adapterView, _, position, _ ->
            if (adapterView.getItemAtPosition(position) is Action) {
                val action = adapterView.getItemAtPosition(position) as Action
                if (snapMenuOpen && (action.text == context.getString(R.string.left) || action.text == context.getString(R.string.right))) {
                    val side = if (action.text == context.getString(R.string.left)) "tiled-left" else "tiled-right"
                    host.resizeTask(app.tasks[0].id, AppUtils.makeLaunchBounds(context, side, host.dockHeight))
                    close()
                    return@setOnItemClickListener
                }
                snapMenuOpen = action.text == context.getString(R.string.snap)
                if (action.text == context.getString(R.string.pin) || action.text == context.getString(R.string.unpin)) {
                    if (AppUtils.isPinned(context, app, AppUtils.DOCK_PINNED_LIST))
                        AppUtils.unpinApp(
                            context,
                            app.packageName,
                            AppUtils.DOCK_PINNED_LIST
                        ) else
                        AppUtils.pinApp(context, app, AppUtils.DOCK_PINNED_LIST)
                    host.loadPinnedApps()
                    if (host.dockPinned)
                        host.updateRunningTasks()
                    close()
                } else if (action.text == context.getString(R.string.left)) {
                    AppUtils.moveApp(context, app, AppUtils.DOCK_PINNED_LIST, 0)
                    host.loadPinnedApps()
                    host.updateRunningTasks()
                } else if (action.text == context.getString(R.string.right)) {
                    AppUtils.moveApp(context, app, AppUtils.DOCK_PINNED_LIST, 1)
                    host.loadPinnedApps()
                    host.updateRunningTasks()
                } else if (action.text == context.getString(R.string.move)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_arrow_back, context.getString(R.string.left)))
                    actions.add(Action(R.drawable.ic_arrow_right, context.getString(R.string.right)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == context.getString(R.string.resize)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_standard, context.getString(R.string.standard)))
                    actions.add(Action(R.drawable.ic_maximized, context.getString(R.string.maximized)))
                    actions.add(Action(R.drawable.ic_portrait, context.getString(R.string.portrait)))
                    actions.add(Action(R.drawable.ic_fullscreen, context.getString(R.string.fullscreen)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == context.getString(R.string.snap)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_snap_top, context.getString(R.string.top)))
                    actions.add(Action(R.drawable.ic_snap_bottom, context.getString(R.string.bottom)))
                    actions.add(Action(R.drawable.ic_snap_left, context.getString(R.string.left)))
                    actions.add(Action(R.drawable.ic_snap_right, context.getString(R.string.right)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == context.getString(R.string.standard)) {
                    host.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(context, "standard", host.dockHeight)
                    )
                    close()
                } else if (action.text == context.getString(R.string.maximized)) {
                    host.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(context, "maximized", host.dockHeight)
                    )
                    close()
                } else if (action.text == context.getString(R.string.portrait)) {
                    host.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(context, "portrait", host.dockHeight)
                    )
                    close()
                } else if (action.text == context.getString(R.string.fullscreen)) {
                    host.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(context, "fullscreen", host.dockHeight)
                    )
                    close()
                } else if (action.text == context.getString(R.string.top)) {
                    host.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(context, "tiled-top", host.dockHeight)
                    )
                    close()
                } else if (action.text == context.getString(R.string.bottom)) {
                    host.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(context, "tiled-bottom", host.dockHeight)
                    )
                    close()
                } else if (action.text == context.getString(R.string.close)) {
                    host.removeTask(app.tasks[0].id)
                    close()
                } else if (action.text.isBlank()) {
                    actionsLv.adapter = AppActionsAdapter(context, dockAppActions(app))
                }
            }
        }
        open(view, layoutParams)
    }

    fun showApp(app: App, anchor: View) {
        val view = LayoutInflater.from(context).inflate(R.layout.task_list, null)
        val layoutParams = Utils.makeWindowParams(-2, -2, context, host.preferSecondaryDisplay)
        ColorUtils.applyMainColor(context, prefs, view)
        layoutParams.gravity = Gravity.START or Gravity.TOP
        layoutParams.flags =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        layoutParams.x = location[0]
        layoutParams.y = location[1] + Utils.dpToPx(context, anchor.measuredHeight / 2)
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE)
                close()

            false
        }
        val actionsLv = view.findViewById<ListView>(R.id.tasks_lv)
        actionsLv.adapter = AppActionsAdapter(context, appActions(app))
        var pickingFolder = false
        actionsLv.setOnItemClickListener { adapterView, _, position, _ ->
            if (adapterView.getItemAtPosition(position) is Action) {
                val action = adapterView.getItemAtPosition(position) as Action
                val pickedFolder = if (pickingFolder)
                    AppFolder.values().firstOrNull { context.getString(it.titleRes) == action.text } else null
                pickingFolder = false
                if (pickedFolder != null) {
                    AppFolders.setFolder(prefs, app.packageName, pickedFolder)
                    host.updateAppMenu()
                    close()
                } else if (action.text == context.getString(R.string.move_to_folder)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    for (folder in AppFolder.values())
                        actions.add(Action(R.drawable.ic_folder, context.getString(folder.titleRes)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                    pickingFolder = true
                } else if (action.text == context.getString(R.string.manage)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_info, context.getString(R.string.app_info)))
                    if (prefs.getBoolean("enable_app_hiding_grid", false))
                        actions.add(
                            Action(
                                R.drawable.ic_hide,
                                context.getString(R.string.hide)
                            )
                        )
                    if (!AppUtils.isSystemApp(
                            context,
                            app.packageName
                        ) || prefs.getBoolean("allow_sysapp_uninstall", false)
                    ) actions.add(Action(R.drawable.ic_uninstall, context.getString(R.string.uninstall)))
                    if (prefs.getBoolean("allow_app_freeze", false))
                        actions.add(
                            Action(
                                R.drawable.ic_freeze,
                                context.getString(R.string.freeze)
                            )
                        )
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == context.getString(R.string.shortcuts)) {
                    actionsLv.adapter = AppShortcutAdapter(
                        context,
                        DeepShortcutManager.getShortcuts(app.packageName, context)!!
                    )
                } else if (action.text == "") {
                    actionsLv.adapter = AppActionsAdapter(context, appActions(app))
                } else if (action.text == context.getString(R.string.open_as)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_standard, context.getString(R.string.standard)))
                    actions.add(Action(R.drawable.ic_maximized, context.getString(R.string.maximized)))
                    actions.add(Action(R.drawable.ic_portrait, context.getString(R.string.portrait)))
                    actions.add(Action(R.drawable.ic_fullscreen, context.getString(R.string.fullscreen)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == context.getString(R.string.add_to)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.addAll(pinActions(app))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == context.getString(R.string.launch_in)) {
                    actionsLv.adapter = DisplaysAdapter(context, DeviceUtils.getDisplays(context))
                } else if (action.text == context.getString(R.string.app_info)) {
                    host.launchApp(
                        null, null, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData("package:${app.packageName}".toUri())
                    )
                    close()
                } else if (action.text == context.getString(R.string.hide)) {
                    val savedApps = prefs.getStringSet(
                        "hidden_apps_grid",
                        setOf()
                    )!!
                    val hiddenApps = mutableSetOf<String>()
                    hiddenApps.addAll(savedApps)
                    hiddenApps.add(app.packageName)

                    prefs.edit {
                        putStringSet("hidden_apps_grid", hiddenApps)
                    }

                    if (AppUtils.isPinned(context, app, AppUtils.PINNED_LIST))
                        AppUtils.unpinApp(context, app.packageName, AppUtils.PINNED_LIST)
                    if (AppUtils.isPinned(context, app, AppUtils.DOCK_PINNED_LIST))
                        AppUtils.unpinApp(context, app.packageName, AppUtils.DOCK_PINNED_LIST)
                    if (AppUtils.isPinned(context, app, AppUtils.DESKTOP_LIST))
                        AppUtils.unpinApp(context, app.packageName, AppUtils.DESKTOP_LIST)
                    host.updateAppMenu()
                    host.loadFavoriteApps()
                    close()
                } else if (action.text == context.getString(R.string.uninstall)) {
                    AppUtils.uninstallApp(context, app.packageName)
                    if (host.appMenuVisible)
                        host.hideAppMenu()
                    close()
                } else if (action.text == context.getString(R.string.freeze)) {
                    val status = DeviceUtils.runAsRoot("pm disable ${app.packageName}")
                    if (status != "error") Toast.makeText(
                        context,
                        R.string.app_frozen,
                        Toast.LENGTH_SHORT
                    ).show() else Toast.makeText(
                        context,
                        R.string.something_wrong,
                        Toast.LENGTH_SHORT
                    ).show()
                    close()
                    if (host.appMenuVisible) host.hideAppMenu()
                } else if (action.text == context.getString(R.string.favorites)) {
                    AppUtils.pinApp(context, app, AppUtils.PINNED_LIST)
                    close()
                    host.loadFavoriteApps()
                } else if (action.text == context.getString(R.string.remove)) {
                    AppUtils.unpinApp(context, app.packageName, AppUtils.PINNED_LIST)
                    close()
                    host.loadFavoriteApps()
                } else if (action.text == context.getString(R.string.desktop)) {
                    AppUtils.pinApp(context, app, AppUtils.DESKTOP_LIST)
                    host.desktopAppPinned()
                    close()
                } else if (action.text == context.getString(R.string.dock)) {
                    AppUtils.pinApp(context, app, AppUtils.DOCK_PINNED_LIST)
                    host.loadPinnedApps()
                    host.updateRunningTasks()
                    close()
                } else if (action.text == context.getString(R.string.standard)) {
                    close()
                    host.launchApp("standard", app.packageName, null, app, newInstance = true)
                } else if (action.text == context.getString(R.string.maximized)) {
                    close()
                    host.launchApp("maximized", app.packageName, null, app, newInstance = true)
                } else if (action.text == context.getString(R.string.portrait)) {
                    close()
                    host.launchApp("portrait", app.packageName, null, app, newInstance = true)
                } else if (action.text == context.getString(R.string.fullscreen)) {
                    close()
                    host.launchApp("fullscreen", app.packageName, null, app, newInstance = true)
                }
            } else if (adapterView.getItemAtPosition(position) is ShortcutInfo) {
                val shortcut = adapterView.getItemAtPosition(position) as ShortcutInfo
                close()
                DeepShortcutManager.startShortcut(shortcut, context)
            } else if (adapterView.getItemAtPosition(position) is Display) {
                val display = adapterView.getItemAtPosition(position) as Display
                close()
                host.launchApp(
                    null,
                    app.packageName,
                    null,
                    app,
                    display.displayId,
                    prefs.getBoolean("launch_new_instance_secondary", true)
                )
            }
        }
        open(view, layoutParams)
    }
}
