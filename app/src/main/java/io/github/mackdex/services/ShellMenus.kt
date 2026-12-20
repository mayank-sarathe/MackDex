package io.github.mackdex.services

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.utils.Utils

/** A tap that closes an open menu as an outside touch must not reopen the same menu. */
private const val REOPEN_GUARD_MS = 250L
private const val BAR_MENU_WIDTH_DP = 250

/**
 * The drop-down menus of the bars: the top bar's menus (macOS) and the popup above the taskbar
 * (Windows and ChromeOS), drawn in the style of the layout in use. One menu is open at a time.
 * What goes in a menu is decided by the caller; this draws it, places it and takes it down.
 */
class ShellMenus(private val host: Host) {

    /** What the menus need to know about the shell they are drawn in. */
    interface Host {
        val context: Context
        val windowManager: WindowManager
        val preferSecondaryDisplay: Boolean
        val topBarHeight: Int
        val dockHeight: Int
        val layout: ShellLayout
        val screenWidth: Int
    }

    private val context get() = host.context
    private var menuAnchor: View? = null
    private var systemMenu: View? = null
    private var systemMenuHiddenAt = 0L

    /**
     * Drops a menu from the top bar, under the item that was tapped: rows of text with an
     * optional shortcut hint at the right, thin separators, and greyed section headers.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun showBarMenu(anchor: View, entries: List<MenuEntry>) {
        // The tap that closes an open menu as an outside touch must not reopen the same
        // menu, but it may open a different one.
        val reopening = menuAnchor === anchor &&
                SystemClock.uptimeMillis() - systemMenuHiddenAt < REOPEN_GUARD_MS
        hide()
        if (reopening) return
        menuAnchor = anchor
        fun dp(value: Int) = Utils.dpToPx(context, value)
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.menu_glass)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            minimumWidth = dp(230)
            elevation = dp(8).toFloat()
        }
        for (entry in entries) {
            if (entry.label == null) {
                menu.addView(View(context).apply { setBackgroundColor(0x26FFFFFF) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                        setMargins(dp(9), dp(4), dp(9), dp(4))
                    })
                continue
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), 0, dp(11), 0)
                if (entry.enabled) {
                    setBackgroundResource(R.drawable.menu_item_bg)
                    isClickable = true
                    setOnClickListener {
                        hide()
                        entry.action?.invoke()
                    }
                }
            }
            row.addView(TextView(context).apply {
                text = entry.label
                textSize = if (entry.enabled) 13.5f else 11.5f
                setTextColor(if (entry.enabled) 0xF2FFFFFF.toInt() else 0x80FFFFFF.toInt())
                isSingleLine = true
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (entry.shortcut != null) row.addView(TextView(context).apply {
                text = entry.shortcut
                textSize = 12.5f
                setTextColor(0x80FFFFFF.toInt())
                setPadding(dp(24), 0, 0, 0)
            })
            menu.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(if (entry.enabled) 30 else 22)
            ))
        }
        // A fixed width: the rows stretch their label, so the menu cannot size itself.
        val layoutParams = Utils.makeWindowParams(dp(BAR_MENU_WIDTH_DP), -2, context, host.preferSecondaryDisplay)
        layoutParams.gravity = Gravity.TOP or Gravity.START
        layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        layoutParams.x = location[0]
        layoutParams.y = host.topBarHeight + dp(3)
        menu.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) hide()
            false
        }
        host.windowManager.addView(menu, layoutParams)
        systemMenu = menu
    }

    /** What a taskbar popup is filled with: rows, rules and headings, drawn in the layout's style. */
    inner class TaskbarMenu(val menu: LinearLayout, val rowHeight: Int) {
        private fun dp(v: Int) = Utils.dpToPx(context, v)
        fun heading(text: String) = menu.addView(TextView(context).apply {
            this.text = text; textSize = 11.5f; setTextColor(0x99FFFFFF.toInt()); setPadding(dp(12), dp(8), dp(12), dp(4))
        })
        fun rule() = menu.addView(View(context).apply { setBackgroundColor(0x22FFFFFF) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) })
        fun entry(label: String, mark: Boolean = false, action: () -> Unit) {
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(12), 0)
                setBackgroundResource(R.drawable.menu_item_bg); isClickable = true
                setOnClickListener { hide(); action() }
            }
            row.addView(TextView(context).apply { text = label; textSize = 14f; setTextColor(0xF2FFFFFF.toInt()); isSingleLine = true },
                LinearLayout.LayoutParams(0, -2, 1f))
            if (mark) row.addView(TextView(context).apply { text = "✓"; textSize = 14f; setTextColor(0xFF4CC2FF.toInt()) })
            menu.addView(row, LinearLayout.LayoutParams(-1, dp(rowHeight)))
        }
    }

    fun showTaskbarPopup(anchor: View, widthDp: Int, content: TaskbarMenu.() -> Unit) {
        val reopening = menuAnchor === anchor && SystemClock.uptimeMillis() - systemMenuHiddenAt < REOPEN_GUARD_MS
        hide()
        if (reopening) return
        menuAnchor = anchor
        fun dp(v: Int) = Utils.dpToPx(context, v)
        val layout = host.layout
        val chrome = layout == ShellLayout.SHELF
        val win10 = layout == ShellLayout.CLASSIC
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (chrome) 0xF2303134.toInt() else if (win10) 0xF21F1F1F.toInt() else 0xF22C2C2C.toInt())
                cornerRadius = dp(if (chrome) 20 else if (win10) 0 else 8).toFloat()
                if (!chrome && !win10) setStroke(dp(1), 0x33FFFFFF)
            }
            setPadding(dp(6), dp(6), dp(6), dp(6)); elevation = dp(10).toFloat()
        }
        TaskbarMenu(menu, if (chrome) 44 else if (win10) 38 else 40).content()
        val lp = Utils.makeWindowParams(dp(widthDp), -2, context, host.preferSecondaryDisplay)
        lp.gravity = Gravity.BOTTOM or Gravity.START
        lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val at = IntArray(2); anchor.getLocationOnScreen(at)
        // Kept on screen: the readout it opens from sits at the right-hand end of the bar.
        lp.x = at[0].coerceAtMost(host.screenWidth - dp(widthDp) - dp(8)).coerceAtLeast(0); lp.y = host.dockHeight + dp(8)
        menu.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hide(); false }
        host.windowManager.addView(menu, lp)
        systemMenu = menu
    }

    fun hide() {
        val menu = systemMenu ?: return
        systemMenu = null
        systemMenuHiddenAt = SystemClock.uptimeMillis()
        try {
            host.windowManager.removeViewImmediate(menu)
        } catch (e: IllegalArgumentException) {
            Log.w("MackDex/Menu", "System menu window was already gone", e)
        }
    }
}

/** One row of a top bar menu. A null [label] is a separator; a disabled entry is a section header. */
class MenuEntry(
    val label: String?,
    val shortcut: String? = null,
    val enabled: Boolean = true,
    val action: (() -> Unit)? = null
)
