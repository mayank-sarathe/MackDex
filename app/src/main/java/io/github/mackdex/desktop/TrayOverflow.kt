package io.github.mackdex.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.GridLayout
import android.widget.ImageView
import io.github.mackdex.panel.SystemToggle
import io.github.mackdex.panel.SystemToggles
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The Windows 11 "hidden icons" flyout: one small button per system switch, lit while it is on. */
class TrayOverflow(private val context: Context, private val windowManager: WindowManager, private val layout: () -> ShellLayout) {
    private var view: GridLayout? = null
    val isShowing get() = view != null

    @SuppressLint("ClickableViewAccessibility")
    fun show(taskbarHeight: Int) {
        if (view != null) return
        val style = WinStyle(layout())
        val dp = { v: Int -> Utils.dpToPx(context, v) }
        val grid = GridLayout(context).apply {
            columnCount = 4
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(0xF2202020.toInt()); cornerRadius = if (layout() == ShellLayout.CLASSIC) 0f else dp(8).toFloat(); setStroke(dp(1).coerceAtLeast(1), 0xFF3A3A3A.toInt())
            }
        }
        fun paint(button: ImageView, toggle: SystemToggle) {
            val on = SystemToggles.isOn(context, toggle)
            button.setColorFilter(if (on) style.onTile else Color.WHITE)
            button.background = GradientDrawable().apply {
                setColor(if (on) style.accent else 0xFF3B3B3B.toInt()); cornerRadius = if (layout() == ShellLayout.CLASSIC) 0f else dp(6).toFloat()
            }
        }
        SystemToggle.values().forEach { toggle ->
            val button = ImageView(context).apply {
                setImageResource(toggle.icon)
                contentDescription = context.getString(toggle.title)
                setPadding(dp(11), dp(11), dp(11), dp(11))
                layoutParams = GridLayout.LayoutParams().apply { width = dp(46); height = dp(46); setMargins(dp(3), dp(3), dp(3), dp(3)) }
            }
            paint(button, toggle)
            button.setOnClickListener {
                CoroutineScope(Dispatchers.Main).launch {
                    SystemToggles.set(context, toggle, !SystemToggles.isOn(context, toggle))
                    paint(button, toggle)
                }
            }
            grid.addView(button)
        }
        grid.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hide(); false }
        val params = Utils.makeWindowParams(-2, -2, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = Gravity.BOTTOM or Gravity.END
        params.x = dp(150)
        params.y = taskbarHeight + dp(8)
        windowManager.addView(grid, params)
        view = grid
    }

    fun hide() {
        val v = view ?: return
        view = null
        try { windowManager.removeView(v) } catch (_: IllegalArgumentException) {}
    }
}
