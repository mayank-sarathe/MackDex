package io.github.mackdex.activities

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import android.content.pm.ShortcutInfo
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import io.github.mackdex.R
import io.github.mackdex.adapters.AppActionsAdapter
import io.github.mackdex.adapters.AppAdapter
import io.github.mackdex.adapters.AppAdapter.OnAppClickListener
import io.github.mackdex.adapters.AppShortcutAdapter
import io.github.mackdex.models.Action
import io.github.mackdex.models.App
import io.github.mackdex.services.ACTION_LAUNCH_APP
import io.github.mackdex.services.DESKTOP_APP_PINNED
import io.github.mackdex.services.DOCK_SERVICE_ACTION
import io.github.mackdex.services.DOCK_SERVICE_CONNECTED
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.ColorUtils
import io.github.mackdex.utils.DeepShortcutManager
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.IconPackUtils
import io.github.mackdex.utils.Utils
import java.io.BufferedReader
import java.io.File
import java.io.FileReader
import java.io.FileWriter
import java.io.IOException

const val LAUNCHER_ACTION = "launcher_action"
const val LAUNCHER_RESUMED = "launcher_resumed"
const val LAUNCHER_HOME = "launcher_home"

open class LauncherActivity : AppCompatActivity(), OnAppClickListener,
    OnSharedPreferenceChangeListener {
    private var iconPackUtils: IconPackUtils? = null
    private lateinit var serviceBtn: MaterialButton
    private lateinit var appsGv: RecyclerView
    private lateinit var notesEt: EditText
    private lateinit var sharedPreferences: SharedPreferences
    private var contextMenu: View? = null
    private var menuShownAt = 0L
    private lateinit var widgets: io.github.mackdex.desktop.DesktopWidgets
    private var x = 0f
    private var y = 0f
    private fun dismissDesktopMenu() {
        val menu = contextMenu ?: return
        contextMenu = null
        try {
            (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(menu)
        } catch (_: IllegalArgumentException) {
        }
    }

    /** The desktop menu (wallpaper, display, widgets, terminal, settings), opened by a long press or a mouse right-click. */
    private fun showDesktopMenu() {
        val view = LayoutInflater.from(this).inflate(R.layout.task_list, null)
        val layoutParams = Utils.makeWindowParams(-2, -2, this)
        ColorUtils.applyMainColor(this, sharedPreferences, view)
        layoutParams.gravity = Gravity.TOP or Gravity.START
        layoutParams.flags = (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        layoutParams.x = x.toInt()
        layoutParams.y = y.toInt()
        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        dismissDesktopMenu()
        contextMenu = view
        menuShownAt = SystemClock.uptimeMillis()
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) dismissDesktopMenu()
            false
        }
        val actionsLv = view.findViewById<ListView>(R.id.tasks_lv)
        val actions = ArrayList<Action>()
        val windows = io.github.mackdex.desktop.ShellLayout.from(sharedPreferences).let {
            it == io.github.mackdex.desktop.ShellLayout.CENTERED || it == io.github.mackdex.desktop.ShellLayout.CLASSIC
        }
        val chrome = io.github.mackdex.desktop.ShellLayout.from(sharedPreferences) == io.github.mackdex.desktop.ShellLayout.SHELF
        val wallpaperText = getString(if (windows) R.string.win_personalise else if (chrome) R.string.chrome_wallpaper_style else R.string.change_wallpaper)
        val displayText = getString(if (windows || chrome) R.string.win_display_settings else R.string.display_settings)
        actions.add(Action(R.drawable.ic_wallpaper, wallpaperText))
        actions.add(Action(R.drawable.ic_fullscreen, displayText))
        actions.add(Action(R.drawable.ic_widgets, getString(R.string.widget_add)))
        if (widgets.hasWidgets()) actions.add(Action(R.drawable.ic_widgets, getString(R.string.widget_remove_all)))
        actions.add(Action(R.drawable.ic_adb, getString(R.string.terminal)))
        actions.add(Action(R.drawable.ic_widgets, getString(R.string.meet_title)))
        actions.add(Action(R.drawable.ic_fullscreen, getString(R.string.mackdex_settings_entry)))
        actionsLv.adapter = AppActionsAdapter(this, actions)
        actionsLv.setOnItemClickListener { adapterView, _, position, _ ->
            val action = adapterView.getItemAtPosition(position) as Action
            if (action.text == getString(R.string.widget_add)) widgets.showPicker()
            else if (action.text == getString(R.string.widget_remove_all)) widgets.removeAll()
            else if (action.text == getString(R.string.meet_title)) startActivity(Intent(this, MeetingActivity::class.java))
            else if (action.text == getString(R.string.terminal)) startActivity(Intent(this, TerminalActivity::class.java))
            else if (action.text == getString(R.string.mackdex_settings_entry)) startActivity(
                Intent(this, MainActivity::class.java)
            ) else if (action.text == wallpaperText) startActivityForResult(
                Intent.createChooser(
                    Intent(Intent.ACTION_SET_WALLPAPER),
                    getString(R.string.change_wallpaper)
                ), 18
            ) else if (action.text == displayText) startActivity(
                Intent(
                    Settings.ACTION_DISPLAY_SETTINGS
                )
            )
            dismissDesktopMenu()
        }
        windowManager.addView(view, layoutParams)
    }

    /**
     * Some mice and Bluetooth stacks report a right-click only as a button-press event (no touch event with the
     * secondary button set), so the desktop menu also opens from that. Skipped when the menu has just opened.
     */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_BUTTON_PRESS && ev.actionButton == MotionEvent.BUTTON_SECONDARY
            && SystemClock.uptimeMillis() - menuShownAt > 500 && ev.isFromSource(android.view.InputDevice.SOURCE_MOUSE)
        ) {
            val over = (window.decorView.findViewById<View>(android.R.id.content) as? android.view.ViewGroup)
            // Not over a widget or a desktop icon: those have menus of their own.
            if (over == null || !isOverDesktopItem(over, ev.rawX, ev.rawY)) {
                x = ev.rawX; y = ev.rawY
                showDesktopMenu()
                return true
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun isOverDesktopItem(root: android.view.ViewGroup, rx: Float, ry: Float): Boolean {
        val loc = IntArray(2)
        fun hit(v: View): Boolean {
            v.getLocationOnScreen(loc)
            return rx >= loc[0] && rx <= loc[0] + v.width && ry >= loc[1] && ry <= loc[1] + v.height
        }
        // The widget layer is the last child of the content frame; its children are the widgets.
        val layer = root.getChildAt(root.childCount - 1) as? android.view.ViewGroup ?: return false
        for (i in 0 until layer.childCount) if (hit(layer.getChildAt(i))) return true
        return false
    }

    /** The Menu key (or Shift+F10 on a keyboard) opens the desktop menu where the pointer last was. */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_MENU || (keyCode == android.view.KeyEvent.KEYCODE_F10 && event.isShiftPressed)) {
            showDesktopMenu(); return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The dock service tells the desktop apart from MackDex's app windows by this window title.
        title = DESKTOP_WINDOW_TITLE
        setContentView(R.layout.activity_launcher)
        val backgroundLayout = findViewById<LinearLayout>(R.id.ll_background)
        serviceBtn = findViewById(R.id.service_btn)
        appsGv = findViewById(R.id.desktop_apps_gv)
        appsGv.layoutManager = GridLayoutManager(this, 2)
        notesEt = findViewById(R.id.notes_et)
        val widgetLayer = android.widget.FrameLayout(this)
        addContentView(widgetLayer, android.view.ViewGroup.LayoutParams(-1, -1))
        widgets = io.github.mackdex.desktop.DesktopWidgets(this, widgetLayer)
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this)
        serviceBtn
            .setOnClickListener { startActivity(Intent(this, MainActivity::class.java)) }
        backgroundLayout.setOnLongClickListener { showDesktopMenu(); true }
        backgroundLayout.setOnContextClickListener { showDesktopMenu(); true }
        backgroundLayout.setOnTouchListener { _, event ->
            x = event.x
            y = event.y
            if (event.actionMasked == MotionEvent.ACTION_DOWN && contextMenu != null && SystemClock.uptimeMillis() - menuShownAt > 300) dismissDesktopMenu()
            // A mouse right-click opens the menu at once (a press-and-hold is only for touch).
            if (event.actionMasked == MotionEvent.ACTION_DOWN && event.buttonState and MotionEvent.BUTTON_SECONDARY != 0) {
                showDesktopMenu()
                return@setOnTouchListener true
            }
            false
        }
        ContextCompat.registerReceiver(
            this, object : BroadcastReceiver() {
                init { dockReceiver = this }
                override fun onReceive(p1: Context, intent: Intent) {
                    when (intent.getStringExtra("action")) {
                        DOCK_SERVICE_CONNECTED -> serviceBtn.visibility = View.GONE
                        DESKTOP_APP_PINNED -> loadDesktopApps()
                        io.github.mackdex.services.DOCK_SERVICE_WINDOW_ADDED ->
                            if (SystemClock.uptimeMillis() - menuShownAt > 600) dismissDesktopMenu()
                    }
                }
            }, IntentFilter(DOCK_SERVICE_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        if (sharedPreferences.getString("icon_pack", "")!!.isNotEmpty()) {
            iconPackUtils = IconPackUtils(this)
        }

        onBackPressedDispatcher.addCallback(object : OnBackPressedCallback(
            true
        ) {
            override fun handleOnBackPressed() {

            }
        })
    }

    fun loadDesktopApps() {
        appsGv.adapter = AppAdapter(
            this,
            AppUtils.getPinnedApps(this, AppUtils.DESKTOP_LIST), this, true, iconPackUtils
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        widgets.onActivityResult(requestCode, resultCode)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // The Home key brings the desktop forward again even when it is already in front.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) sendBroadcast(
            Intent(LAUNCHER_ACTION).setPackage(packageName).putExtra("action", LAUNCHER_HOME)
        )
        if ((intent.getBooleanExtra("choose_layout", false) && DeviceUtils.startedByMackDex(this))) askForLayout(true)
    }

    private var layoutDialog: android.app.AlertDialog? = null

    /**
     * The first time the desktop opens, ask which style to use. People who already picked one
     * (the preference exists) are never asked; closing the dialog keeps the macOS default.
     */
    private fun askForLayout(force: Boolean) {
        val key = "layout_chosen"
        if (!force) {
            // The Support and welcome pages come first; the layout question follows once they are closed.
            if (io.github.mackdex.privileged.ShizukuManager.hasPermission &&
                !sharedPreferences.getBoolean(AccountActivity.WELCOME_SHOWN, false)) return
            if (sharedPreferences.getBoolean(key, false)) return
            if (sharedPreferences.contains(io.github.mackdex.desktop.ShellLayout.PREFERENCE)) {
                sharedPreferences.edit().putBoolean(key, true).apply()
                return
            }
        }
        if (layoutDialog?.isShowing == true) return
        intent.removeExtra("choose_layout")
        val density = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), 0)
        }
        val inflater = layoutInflater
        lateinit var dialog: android.app.AlertDialog
        for (layout in io.github.mackdex.desktop.ShellLayout.values()) {
            val card = inflater.inflate(R.layout.layout_picker_card, row, false) as LinearLayout
            card.addView(
                io.github.mackdex.preferences.LayoutThumbnailView(this, layout), 0,
                LinearLayout.LayoutParams(-1, -2)
            )
            val (name, style) = when (layout) {
                io.github.mackdex.desktop.ShellLayout.BAR_DOCK -> R.string.layout_name_bar_dock to R.string.layout_style_bar_dock
                io.github.mackdex.desktop.ShellLayout.CENTERED -> R.string.layout_name_centered to R.string.layout_style_centered
                io.github.mackdex.desktop.ShellLayout.CLASSIC -> R.string.layout_name_classic to R.string.layout_style_classic
                io.github.mackdex.desktop.ShellLayout.SHELF -> R.string.layout_name_shelf to R.string.layout_style_shelf
            }
            card.findViewById<android.widget.TextView>(R.id.layout_name).apply { setText(name); setTextColor(0xFFFFFFFF.toInt()) }
            card.findViewById<android.widget.TextView>(R.id.layout_style).apply { setText(style); setTextColor(0xFFB0B0B0.toInt()) }
            card.gravity = android.view.Gravity.CENTER_HORIZONTAL
            card.setOnClickListener {
                sharedPreferences.edit()
                    .putString(io.github.mackdex.desktop.ShellLayout.PREFERENCE, layout.id)
                    .putBoolean(key, true).apply()
                dialog.dismiss()
            }
            row.addView(card)
        }
        dialog = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.choose_layout_title)
            .setMessage(R.string.choose_layout_message)
            .setView(row)
            .setOnCancelListener { sharedPreferences.edit().putBoolean(key, true).apply() }
            .create()
        layoutDialog = dialog
        dialog.show()
        dialog.window?.setLayout((860 * density).toInt().coerceAtMost(resources.displayMetrics.widthPixels - (32 * density).toInt()), android.view.WindowManager.LayoutParams.WRAP_CONTENT)
    }

    /**
     * Android switches an accessibility service off when its app is force-stopped, which several
     * makers do when apps are cleared from recents or the battery manager runs. The desktop would
     * then show only the wallpaper, with no bar or dock. When this screen is the home screen and
     * MackDex may change secure settings, turn the dock service back on by itself.
     */
    private fun restoreDockService() {
        io.github.mackdex.utils.DesktopGuard.ensureService(this)
    }

    override fun onResume() {
        isShowing = true
        super.onResume()
        // First time the desktop is up after setup: show who made MackDex and a short guide, once.
        if (io.github.mackdex.privileged.ShizukuManager.hasPermission) AccountActivity.showWelcomeOnce(this)
        sendBroadcast(
            Intent(LAUNCHER_ACTION)
                .setPackage(packageName)
                .putExtra("action", LAUNCHER_RESUMED)
        )

        restoreDockService()
        // The service can be on and still hear nothing after the app was killed; check and restart it.
        window.decorView.post { io.github.mackdex.utils.ServiceHealth.check(window.decorView) }
        serviceBtn.visibility =
            if (DeviceUtils.isAccessibilityServiceEnabled(this)) View.GONE else View.VISIBLE
        askForLayout((intent.getBooleanExtra("choose_layout", false) && DeviceUtils.startedByMackDex(this)))

        loadDesktopApps()
        widgets.onStart()
        widgets.load()

        if (sharedPreferences.getBoolean("show_notes", false)) {
            notesEt.visibility = View.VISIBLE
            loadNotes()
        } else
            notesEt.visibility = View.GONE

        appsGv.requestFocus()
    }

    override fun onPause() {
        widgets.onStop()
        dismissDesktopMenu()
        isShowing = false
        super.onPause()
        if (sharedPreferences.getBoolean("show_notes", false))
            saveNotes()
    }

    private fun loadNotes() {
        val notes = File(getExternalFilesDir(null), "notes.txt")
        try {
            val bufferedReader = BufferedReader(FileReader(notes))
            var line: String?
            val noteContent = StringBuilder()
            while (bufferedReader.readLine().also { line = it } != null) {
                noteContent.append(line).append("\n")
            }
            bufferedReader.close()
            notesEt.setText(noteContent.toString())
        } catch (_: IOException) {
        }
    }

    /** What is on disk, so an unchanged note is not rewritten every time the desktop is left. */
    private var savedNote: String? = null
    private var dockReceiver: BroadcastReceiver? = null

    override fun onDestroy() {
        dockReceiver?.let { try { unregisterReceiver(it) } catch (_: IllegalArgumentException) {} }
        dockReceiver = null
        super.onDestroy()
    }

    private fun saveNotes() {
        // Written even when empty: a note the user cleared must stay cleared.
        val noteContent = notesEt.text.toString()
        if (noteContent == savedNote) return
        try {
            FileWriter(File(getExternalFilesDir(null), "notes.txt")).use { it.write(noteContent) }
            savedNote = noteContent
        } catch (_: IOException) {
        }
    }

    private fun launchApp(mode: String?, app: String) {
        sendBroadcast(
            Intent(LAUNCHER_ACTION)
                .setPackage(packageName)
                .putExtra("action", ACTION_LAUNCH_APP)
                .putExtra("mode", mode)
                .putExtra("app", app)
        )
    }

    private fun getAppActions(app: String): ArrayList<Action> {
        val actions = ArrayList<Action>()
        if (DeepShortcutManager.hasHostPermission(this)) {
            if (DeepShortcutManager.getShortcuts(app, this)!!
                    .isNotEmpty()
            ) actions.add(Action(R.drawable.ic_shortcuts, getString(R.string.shortcuts)))
        }
        actions.add(Action(R.drawable.ic_manage, getString(R.string.manage)))
        actions.add(Action(R.drawable.ic_launch_mode, getString(R.string.open_as)))
        actions.add(Action(R.drawable.ic_remove_from_desktop, getString(R.string.remove)))
        return actions
    }

    @SuppressLint("NewApi")
    private fun showAppContextMenu(app: App, anchor: View) {
        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = LayoutInflater.from(this).inflate(R.layout.task_list, null)
        val layoutParams = Utils.makeWindowParams(-2, -2, this)
        ColorUtils.applyMainColor(this, sharedPreferences, view)
        layoutParams.gravity = Gravity.TOP or Gravity.START
        layoutParams.flags =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        layoutParams.x = location[0]
        layoutParams.y = location[1] + Utils.dpToPx(this, anchor.measuredHeight / 2)
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                windowManager.removeView(view)
            }
            false
        }
        val actionsLv = view.findViewById<ListView>(R.id.tasks_lv)
        actionsLv.adapter = AppActionsAdapter(this, getAppActions(app.packageName))
        actionsLv.setOnItemClickListener { adapterView, _, position, _ ->
            if (adapterView.getItemAtPosition(position) is Action) {
                val action = adapterView.getItemAtPosition(position) as Action
                when (action.text) {
                    getString(R.string.manage) -> {
                        val actions = ArrayList<Action>()
                        actions.add(Action(R.drawable.ic_arrow_back, ""))
                        actions.add(Action(R.drawable.ic_info, getString(R.string.app_info)))
                        if (!AppUtils.isSystemApp(this, app.packageName)
                            || sharedPreferences.getBoolean("allow_sysapp_uninstall", false)
                        ) actions.add(
                            Action(
                                R.drawable.ic_uninstall,
                                getString(R.string.uninstall)
                            )
                        )
                        if (sharedPreferences.getBoolean("allow_app_freeze", false)) actions.add(
                            Action(R.drawable.ic_freeze, getString(R.string.freeze))
                        )
                        actionsLv.adapter = AppActionsAdapter(this, actions)
                    }

                    getString(R.string.shortcuts) -> {
                        actionsLv.adapter = AppShortcutAdapter(
                            this,
                            DeepShortcutManager.getShortcuts(app.packageName, this)!!
                        )
                    }

                    "" -> {
                        actionsLv.adapter = AppActionsAdapter(this, getAppActions(app.packageName))
                    }

                    getString(R.string.open_as) -> {
                        val actions = ArrayList<Action>()
                        actions.add(Action(R.drawable.ic_arrow_back, ""))
                        actions.add(Action(R.drawable.ic_standard, getString(R.string.standard)))
                        actions.add(Action(R.drawable.ic_maximized, getString(R.string.maximized)))
                        actions.add(Action(R.drawable.ic_portrait, getString(R.string.portrait)))
                        actions.add(
                            Action(
                                R.drawable.ic_fullscreen,
                                getString(R.string.fullscreen)
                            )
                        )
                        actionsLv.adapter = AppActionsAdapter(this, actions)
                    }

                    getString(R.string.app_info) -> {
                        startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData("package:${app.packageName}".toUri())
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        windowManager.removeView(view)
                    }

                    getString(R.string.uninstall) -> {
                        @Suppress("DEPRECATION")
                        if (AppUtils.isSystemApp(
                                this,
                                app.packageName
                            )
                        ) DeviceUtils.runAsRoot("pm uninstall --user 0 ${app.packageName}") else startActivity(
                            Intent(Intent.ACTION_UNINSTALL_PACKAGE, "package:${app.packageName}".toUri())
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        windowManager.removeView(view)
                    }

                    getString(R.string.freeze) -> {
                        val status = DeviceUtils.runAsRoot("pm disable ${app.packageName}")
                        if (status != "error")
                            Toast.makeText(this, R.string.app_frozen, Toast.LENGTH_SHORT).show()
                        else
                            Toast.makeText(this, R.string.something_wrong, Toast.LENGTH_SHORT)
                                .show()
                        windowManager.removeView(view)
                        loadDesktopApps()
                    }

                    getString(R.string.remove) -> {
                        AppUtils.unpinApp(this, app.packageName, AppUtils.DESKTOP_LIST)
                        windowManager.removeView(view)
                        loadDesktopApps()
                    }

                    getString(R.string.standard) -> {
                        windowManager.removeView(view)
                        launchApp("standard", app.packageName)
                    }

                    getString(R.string.maximized) -> {
                        windowManager.removeView(view)
                        launchApp("maximized", app.packageName)
                    }

                    getString(R.string.portrait) -> {
                        windowManager.removeView(view)
                        launchApp("portrait", app.packageName)
                    }

                    getString(R.string.fullscreen) -> {
                        windowManager.removeView(view)
                        launchApp("fullscreen", app.packageName)
                    }
                }
            } else if (adapterView.getItemAtPosition(position) is ShortcutInfo) {
                val shortcut = adapterView.getItemAtPosition(position) as ShortcutInfo
                windowManager.removeView(view)
                DeepShortcutManager.startShortcut(shortcut, this)
            }
        }
        windowManager.addView(view, layoutParams)
    }

    override fun onAppClicked(app: App, item: View) {
        launchApp(null, app.packageName)
    }

    override fun onAppLongClicked(app: App, item: View) {
        showAppContextMenu(app, item)
    }

    override fun onSharedPreferenceChanged(
        sharedPreferences: SharedPreferences,
        preference: String?
    ) {
        if (preference == null)
            return
        if (preference == "icon_pack") {
            val iconPack = sharedPreferences.getString("icon_pack", "")!!
            iconPackUtils = if (iconPack.isNotEmpty()) {
                IconPackUtils(this)
            } else
                null
        }
    }

    companion object {
        /** Names the desktop's window so the dock service never mistakes it for an app window. */
        const val DESKTOP_WINDOW_TITLE = "MackDex Desktop"
        /** Whether the desktop itself is on screen, as opposed to MackDex's settings. */
        @Volatile
        var isShowing = false
            private set
    }
}
