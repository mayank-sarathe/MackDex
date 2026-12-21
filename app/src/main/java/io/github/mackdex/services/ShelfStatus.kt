package io.github.mackdex.services

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import io.github.mackdex.R
import io.github.mackdex.utils.Utils

/**
 * ChromeOS only: the right end of the shelf as separate rounded pills, after the ChromeOS status
 * tray: the files button, the notification count, the date, and one pill with the time and the
 * state icons (Wi-Fi, battery and the rest). The time pill opens the control panel, the count and
 * date pills open the notifications, the files button the pinned files and captures.
 */
object ShelfStatus {

    /** The views of the dock that are rearranged, and what tapping the pills does. */
    class Parts(
        val dock: View,
        val notificationBtn: TextView,
        val clock: TextClock,
        val statusArea: LinearLayout,
        val openNotifications: () -> Unit
    )

    fun apply(context: Context, parts: Parts) {
        val tray = parts.dock.findViewById<LinearLayout>(R.id.system_tray)
        fun dp(v: Int) = Utils.dpToPx(context, v)
        fun pill(radius: Int = 18) = GradientDrawable().apply { setColor(0x2EFFFFFF); cornerRadius = dp(radius).toFloat() }
        fun gap() = LinearLayout.LayoutParams(-2, dp(38)).apply { marginStart = dp(4); marginEnd = dp(2); gravity = Gravity.CENTER_VERTICAL }

        // The files button: a pill of its own.
        val holding = parts.dock.findViewById<ImageView>(R.id.tray_holding)
        holding.background = pill(); holding.setPadding(dp(11), dp(9), dp(11), dp(9))
        holding.layoutParams = gap().apply { width = dp(44) }

        // The notification count in a pill: the round arrow button with the number in it.
        val notifPill = LinearLayout(context).apply {
            gravity = Gravity.CENTER; background = pill(); setPadding(dp(8), 0, dp(8), 0)
            isClickable = true; setOnClickListener { parts.openNotifications() }
        }
        (parts.notificationBtn.parent as? ViewGroup)?.removeView(parts.notificationBtn)
        parts.notificationBtn.visibility = View.VISIBLE
        parts.notificationBtn.layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
        notifPill.addView(parts.notificationBtn)

        // The date in a pill: it opens the notifications too, where ChromeOS shows its calendar.
        val datePill = TextClock(context).apply {
            format12Hour = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "MMMd"); format24Hour = format12Hour
            setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER
            background = pill(); setPadding(dp(14), 0, dp(14), 0)
            isClickable = true; setOnClickListener { parts.openNotifications() }
        }

        // The time moves into the status pill, ahead of the state icons.
        (parts.clock.parent as? ViewGroup)?.removeView(parts.clock)
        parts.clock.background = null
        parts.clock.setPadding(dp(6), 0, dp(8), 0)
        parts.clock.textSize = 13f
        parts.clock.setOnClickListener { parts.statusArea.performClick() }
        parts.statusArea.addView(parts.clock, 0, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_VERTICAL })
        parts.statusArea.background = pill()
        parts.statusArea.setPadding(dp(8), 0, dp(10), 0)
        parts.statusArea.layoutParams = gap().apply { marginEnd = dp(6) }

        // Order: files, notifications, date, then the status pill.
        val at = tray.indexOfChild(parts.statusArea)
        tray.addView(notifPill, at, gap())
        tray.addView(datePill, at + 1, gap())
    }
}
