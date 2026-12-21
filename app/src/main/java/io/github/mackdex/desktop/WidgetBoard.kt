package io.github.mackdex.desktop

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import io.github.mackdex.utils.Utils

/**
 * The Windows 11 widgets board: slides up from the bottom-left of the taskbar with the cards people
 * check during a working day (weather, what is next in the calendar, the month, reminders, battery).
 */
class WidgetBoard(
    private val context: Context,
    private val windowManager: WindowManager,
    private val layout: () -> ShellLayout
) {
    private var root: LinearLayout? = null
    val isShowing get() = root != null

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    fun toggle(bottomInset: Int, screenHeight: Int) = if (isShowing) hide() else show(bottomInset, screenHeight)

    fun show(bottomInset: Int, screenHeight: Int) {
        if (isShowing) return
        val style = WinStyle(layout())
        val cards = WidgetCards(context, style.accent)
        val width = dp(400)
        val height = (screenHeight - bottomInset - dp(40)).coerceAtMost(dp(720))
        val params = Utils.makeWindowParams(width, height, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = Gravity.BOTTOM or Gravity.START
        params.x = dp(12); params.y = bottomInset + dp(12)

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(style.panel)
            clipToOutline = true
            elevation = dp(10).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(10))
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hide(); false }
        }
        val head = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextClock(context).apply {
            format12Hour = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEdMMMM"); format24Hour = format12Hour
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(head)

        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        listOf(
            WidgetCards.Kind.WEATHER to 150, WidgetCards.Kind.UP_NEXT to 185, WidgetCards.Kind.CALENDAR to 230,
            WidgetCards.Kind.REMINDERS to 250, WidgetCards.Kind.BATTERY to 150, WidgetCards.Kind.STORAGE to 150
        ).forEachIndexed { i, (kind, h) ->
            // Negative ids keep the board's reminders apart from those of desktop widgets.
            list.addView(cards.create(kind, -1000 - i), LinearLayout.LayoutParams(-1, dp(h)).apply { topMargin = dp(10) })
        }
        panel.addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) },
            LinearLayout.LayoutParams(-1, 0, 1f))
        root = panel
        windowManager.addView(panel, params)
        panel.translationY = dp(40).toFloat(); panel.alpha = 0f
        panel.animate().translationY(0f).alpha(1f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
    }

    fun hide() {
        val panel = root ?: return
        root = null
        try { windowManager.removeView(panel) } catch (_: IllegalArgumentException) {}
    }
}
