package io.github.mackdex.services

import android.content.Context
import android.content.SharedPreferences
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.isVisible
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.utils.Utils

private const val SEARCH_SMALL_PREF = "win11_search_small"

/**
 * Dresses the bottom bar for the layout it stands in for (Windows 11, Windows 10, ChromeOS). The
 * parts are the same in every layout; what changes is which of them show and how they are drawn:
 * the buttons, the support heart, the start button's logo, the search pill or box, the weather,
 * Show Desktop, and the clock's look.
 */
class TaskbarStyle(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val host: Host
) {
    interface Host {
        val layout: ShellLayout
        val dock: View?
        val backBtn: ImageView
        val homeBtn: ImageView
        val pinBtn: ImageView
        val appsBtn: ImageView
        val assistBtn: ImageView
        val recentBtn: ImageView
        val statusArea: LinearLayout
        val dateTv: TextClock
        val weather: TaskbarWeather
        fun showTaskbarPopup(anchor: View, widthDp: Int, content: ShellMenus.TaskbarMenu.() -> Unit)
        fun openAccount(page: Int)
        fun toggleAppMenu()
        fun toggleWidgetBoard()
        fun goHome()
    }

    fun searchIsSmall() = host.layout == ShellLayout.CENTERED && prefs.getBoolean(SEARCH_SMALL_PREF, false)

    /** Windows 11: the search as a pill with a label (large) or as the magnifier alone (small). */
    fun applySearchSize() {
        val bar = host.dock ?: return
        val small = searchIsSmall()
        bar.findViewById<View>(R.id.dock_search_btn).isVisible = small
        bar.findViewById<View>(R.id.dock_search_box).isVisible = host.layout.isWindows && !small
    }

    private fun showSearchSizeMenu(anchor: View) {
        val small = searchIsSmall()
        host.showTaskbarPopup(anchor, 200) {
            entry(context.getString(R.string.search_large), !small) { prefs.edit { putBoolean(SEARCH_SMALL_PREF, false) } }
            entry(context.getString(R.string.search_small), small) { prefs.edit { putBoolean(SEARCH_SMALL_PREF, true) } }
        }
    }

    fun apply() {
        val layout = host.layout
        if (layout == ShellLayout.BAR_DOCK) return
        val bar = host.dock ?: return
        val windows = layout == ShellLayout.CENTERED || layout == ShellLayout.CLASSIC
        val searchBtn = bar.findViewById<View>(R.id.dock_search_btn)
        val searchBox = bar.findViewById<View>(R.id.dock_search_box)
        val showDesktop = bar.findViewById<View>(R.id.dock_show_desktop)

        // None of these desktops has Back and Home buttons in its bar; the title bar and
        // the launcher button cover them. The pin button has no job in a reserved strip.
        listOf(host.backBtn, host.homeBtn, host.pinBtn).forEach { it.isVisible = false }
        // The support heart: before the start button on Windows 11, after it on Windows 10, and in
        // ChromeOS it takes the place of the assistant button.
        val navPanel = bar.findViewById<LinearLayout>(R.id.nav_panel)
        val heart = bar.findViewById<ImageView>(R.id.dock_heart_btn)
        navPanel.removeView(heart)
        navPanel.addView(heart, if (layout == ShellLayout.CLASSIC) navPanel.indexOfChild(host.appsBtn) + 1 else 0)
        heart.isVisible = layout != ShellLayout.SHELF
        // A white app tile with a red heart, like the icons next to it, so it stands out in every layout.
        heart.setBackgroundResource(R.drawable.support_tile_bg)
        Utils.dpToPx(context, 6).let { heart.setPadding(it, it, it, it) }
        heart.contentDescription = context.getString(R.string.support_mackdex)
        heart.setOnClickListener { host.openAccount(4) }
        // The slot that held the assistant button: the support heart on ChromeOS, empty elsewhere.
        // (The assistant itself is still on Ctrl+Alt+G and Win+C.)
        host.assistBtn.isVisible = layout == ShellLayout.SHELF
        if (layout == ShellLayout.SHELF) {
            host.assistBtn.setImageResource(R.drawable.ic_support_heart)
            host.assistBtn.contentDescription = context.getString(R.string.support_mackdex)
            host.assistBtn.clearColorFilter()
            host.assistBtn.setBackgroundResource(R.drawable.support_circle_bg)
            Utils.dpToPx(context, 8).let { host.assistBtn.setPadding(it, it, it, it) }
        }
        host.recentBtn.isVisible = windows
        if (prefs.getString("menu_icon_uri", "default") == "default") {
            host.appsBtn.setImageResource(
                if (windows) R.drawable.ic_start_tiles else R.drawable.ic_launcher_circle
            )
            if (layout.isWindows || layout == ShellLayout.SHELF) {
                // Windows and ChromeOS: the MackDex M in place of the four-pane logo.
                host.appsBtn.setImageResource(R.drawable.ic_mackdex_logo)
                host.appsBtn.clearColorFilter()
                host.appsBtn.setPadding(0, 0, 0, 0)
                host.appsBtn.scaleType = ImageView.ScaleType.FIT_CENTER
            } else host.appsBtn.clearColorFilter()
        }
        // Windows 11 shows a rounded search pill (or, if the user chose it, just the magnifier), Windows 10
        // a wide box; the shelf and macOS have neither.
        applySearchSize()
        (searchBox as TextView).apply {
            val pill = layout == ShellLayout.CENTERED
            setBackgroundResource(if (pill) R.drawable.search_pill_win11 else R.drawable.search_box_bg)
            text = context.getString(if (pill) R.string.search else R.string.taskbar_search_hint)
            layoutParams = layoutParams.apply { width = Utils.dpToPx(context, if (pill) 176 else 230); height = Utils.dpToPx(context, if (pill) 36 else 32) }
            val icon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_search)?.mutate()
            icon?.setTint(0xFFFFFFFF.toInt())
            val size = Utils.dpToPx(context, 16)
            icon?.setBounds(0, 0, size, size)
            setCompoundDrawablesRelative(if (pill) icon else null, null, null, null)
            compoundDrawablePadding = Utils.dpToPx(context, 10)
        }
        searchBtn.setOnClickListener { host.toggleAppMenu() }
        searchBox.setOnClickListener { host.toggleAppMenu() }
        // Windows 11 lets the search be small or large: press and hold, or right-click, to switch.
        for (view in listOf(searchBtn, searchBox)) {
            view.setOnLongClickListener { if (layout == ShellLayout.CENTERED) { showSearchSizeMenu(it); true } else false }
            view.setOnContextClickListener { if (layout == ShellLayout.CENTERED) { showSearchSizeMenu(it); true } else false }
        }
        val weatherBtn = bar.findViewById<View>(R.id.dock_weather)
        weatherBtn.isVisible = layout == ShellLayout.CENTERED
        weatherBtn.setOnClickListener { host.toggleWidgetBoard() }
        if (layout == ShellLayout.CENTERED) host.weather.attach(bar) else host.weather.release()
        showDesktop.isVisible = windows
        showDesktop.setOnClickListener { host.goHome() }

        if (windows) {
            // Task View in place of Recents, a flat tray, and a two-line clock.
            host.recentBtn.setImageResource(R.drawable.ic_task_view)
            host.recentBtn.setBackgroundResource(R.drawable.win_btn_bg)
            val inset = Utils.dpToPx(context, 4)
            host.recentBtn.setPadding(inset, inset, inset, inset)
            host.statusArea.background = null
            // The date is written in the order and style of the device's language, not one fixed pattern.
            val localDate = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "yMd")
            host.dateTv.format12Hour = "h:mm a\n$localDate"
            host.dateTv.format24Hour = "HH:mm\n$localDate"
            host.dateTv.isSingleLine = false
            host.dateTv.setLines(2)
            host.dateTv.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            host.dateTv.textSize = 11f
        } else {
            // The shelf keeps its status in pills at the right.
            host.dateTv.format12Hour = "h:mm"
            host.dateTv.format24Hour = "HH:mm"
            host.dateTv.setBackgroundResource(R.drawable.search_background)
            val side = Utils.dpToPx(context, 12)
            val edge = Utils.dpToPx(context, 6)
            host.dateTv.setPadding(side, edge, side, edge)
        }
    }
}
