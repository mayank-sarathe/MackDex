package io.github.mackdex.services

import android.content.Context
import android.content.SharedPreferences
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.isGone
import androidx.core.view.isVisible
import io.github.mackdex.R
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.OnSwipeListener
import io.github.mackdex.utils.Utils

private const val TOP_BAR_MIN_HEIGHT_DP = 30

/**
 * Builds the bar across the top of the screen. In Bar + Dock it is the full system bar: logo menu,
 * menus, tray and clock. In the taskbar layouts it is only the title bar of a maximised app. It
 * also keeps the menus from running into the clock on a narrow screen.
 */
class TopBar(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val host: Host
) {
    interface Host {
        val barDockLayout: Boolean
        val windowActions: WindowActions
        val menus: GlobalMenus
        val keyguardLocked: Boolean
        fun showBarMenu(anchor: View, entries: List<MenuEntry>)
        fun back()
        fun toggleSpotlight()
        fun toggleClipboard()
        fun toggleMissionControl()
        fun openShellSettings()
        fun openShade()
        fun refreshFront()
        fun startTray(bar: View)
        fun addTopBar(bar: View, params: WindowManager.LayoutParams)
    }

    /** The bar and the parts of it the shell keeps hold of. */
    class Built(val bar: View, val title: TextView, val windowControls: List<View>, val height: Int)

    /** Makes the next fitting start over, as when the window buttons come or go. */
    fun resetFit() { fittedBarWidth = -1 }

    /**
     * Builds the bar across the top of the screen. In Bar + Dock it is the full system bar.
     * In the taskbar layouts ([titleOnly]) it is only the title bar of a maximised app:
     * its name and window buttons, shown while such an app is in front.
     */
    fun build(titleOnly: Boolean = false): Built {
        val bar = LayoutInflater.from(ContextThemeWrapper(context, R.style.AppTheme_Dock))
            .inflate(R.layout.top_bar, null)
        val height = maxOf(
            DeviceUtils.getStatusBarHeight(context),
            Utils.dpToPx(context, TOP_BAR_MIN_HEIGHT_DP)
        )
        val params = Utils.makeWindowParams(
            -1, height, context, accessibilityWindow = true
        )
        params.gravity = Gravity.TOP
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        params.fitInsetsTypes = 0
        params.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS

        val title = bar.findViewById<TextView>(R.id.top_app_title)
        // The macOS layout wears macOS buttons: traffic lights ahead of the logo and only
        // back and forward at the other end. The other layouts keep the Windows-style set.
        val mac = host.barDockLayout && prefs.getBoolean("mac_window_buttons", true)
        val controls = listOf<View>(
            bar.findViewById(R.id.top_nav_controls),
            bar.findViewById(if (mac) R.id.top_traffic_lights else R.id.top_window_controls)
        )
        if (mac) {
            bar.findViewById<View>(R.id.top_recents_btn).isGone = true
            val close = bar.findViewById<ImageView>(R.id.top_tl_close)
            val minimize = bar.findViewById<ImageView>(R.id.top_tl_minimize)
            val zoom = bar.findViewById<ImageView>(R.id.top_tl_zoom)
            close.setOnClickListener { host.windowActions.closeFront() }
            minimize.setOnClickListener { host.windowActions.minimizeFront() }
            zoom.setOnClickListener { host.windowActions.toggleMaximize() }
            zoom.setOnLongClickListener { host.showBarMenu(it, host.menus.windowTileEntries()); true }
            FloatingTitleBar.bindTrafficLights(listOf(close, minimize, zoom))
        }
        bar.findViewById<View>(R.id.top_back_btn).setOnClickListener {
            host.back()
        }
        bar.findViewById<View>(R.id.top_forward_btn).setOnClickListener { host.windowActions.goForward() }
        bar.findViewById<View>(R.id.top_spotlight_btn).setOnClickListener { host.toggleSpotlight() }
        bar.findViewById<View>(R.id.tray_clipboard).setOnClickListener { host.toggleClipboard() }
        bar.findViewById<View>(R.id.tray_clipboard).alpha = if (prefs.getBoolean("clipboard_private", false)) 0.35f else 1f
        bar.findViewById<View>(R.id.top_recents_btn).setOnClickListener { host.toggleMissionControl() }
        bar.findViewById<View>(R.id.top_minimize_btn).setOnClickListener { host.windowActions.minimizeFront() }
        bar.findViewById<View>(R.id.top_maximize_btn).setOnClickListener { host.windowActions.toggleMaximize() }
        bar.findViewById<View>(R.id.top_maximize_btn).setOnLongClickListener { host.showBarMenu(it, host.menus.windowTileEntries()); true }
        bar.findViewById<View>(R.id.top_close_btn).setOnClickListener { host.windowActions.closeFront() }
        // An app may already be in front when the bar is built, for example after a restart.
        host.refreshFront()
        bar.findViewById<View>(R.id.top_menu_btn).apply {
            setOnClickListener { host.showBarMenu(it, host.menus.systemMenuEntries()) }
            setOnLongClickListener {
                host.openShellSettings()
                true
            }
        }
        // The bar covers the system status bar, so a swipe down on it opens the system shade.
        val swipe = GestureDetector(context, object : OnSwipeListener() {
            override fun onSwipe(direction: Direction): Boolean {
                if (direction == Direction.DOWN) host.openShade()
                return direction == Direction.DOWN
            }
        })
        bar.setOnTouchListener { _, event -> swipe.onTouchEvent(event) }

        fitting = false   // a post on a bar that was torn down never ran; start clean
        if (!titleOnly) {
            host.menus.build(bar)
            bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (!fitting) {
                    fitting = true
                    bar.post {
                        try { fitBarMenus(bar) } finally { fitting = false }
                    }
                }
            }
        }
        if (titleOnly) {
            listOf(R.id.top_menu_btn, R.id.top_menus, R.id.date_btn, R.id.status_area)
                .forEach { bar.findViewById<View>(it).isVisible = false }
        }
        if (!titleOnly) host.startTray(bar)
        bar.isVisible = !titleOnly && !host.keyguardLocked
        host.addTopBar(bar, params)
        return Built(bar, title, controls, height)
    }

    private var fitting = false
    private var fittedBarWidth = -1

    /**
     * On a narrow screen the menus would run into the centred clock. Menus drop out from the
     * right (Help first) until what is left fits; a new screen width starts over.
     */
    private fun fitBarMenus(bar: View) {
        val row = bar.findViewById<LinearLayout>(R.id.top_menus)
        val clock = bar.findViewById<View>(R.id.date_btn)
        val cluster = row.parent as? View ?: return
        val labels = (0 until row.childCount).map { row.getChildAt(it) }
        if (bar.width != fittedBarWidth) {
            fittedBarWidth = bar.width
            labels.forEach { it.visibility = View.VISIBLE }
            return
        }
        // The clock sits in a group (clock + notification dot) that is centred in the bar.
        val limit = ((clock.parent as? View) ?: clock).left - Utils.dpToPx(context, 8)
        if (cluster.right > limit) labels.lastOrNull { it.isVisible }?.visibility = View.GONE
    }
}
