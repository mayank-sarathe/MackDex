package io.github.mackdex.services

import android.app.Notification
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.desktop.WinStyle
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.Utils

/**
 * The banner that slides in when a notification arrives: under the top bar at the right on the
 * Mac layout, above the taskbar on the others, gone again after five seconds or a tap.
 */
private const val REPEAT_QUIET_MS = 4_000L

class NotificationBanner(private val host: Host, private val prefs: SharedPreferences) {

    interface Host {
        val context: Context
        val windowManager: WindowManager
        val preferSecondaryDisplay: Boolean
        val barDockLayout: Boolean
        val topBarHeight: Int
        val dockHeight: Int
        val layout: ShellLayout
        val stopped: Boolean
        val keyguardLocked: Boolean
        fun appLabel(packageName: String): CharSequence
    }

    private val context get() = host.context
    private var banner: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable { hide(true) }
    // The same notification posted again with nothing new (a progress update, a re-post after an
    // app restart) must not bring its card up a second time.
    private var lastKey: String? = null
    private var lastText = ""
    private var lastAt = 0L

    /** Shows [sbn] unless it is one that should not interrupt (ongoing, a group summary, empty, MackDex's own, or the screen is locked). */
    fun show(sbn: StatusBarNotification) {
        if (host.stopped) return
        if (!prefs.getBoolean("notification_banners", true)) return
        val n = sbn.notification
        if (sbn.packageName == context.packageName || host.keyguardLocked) return
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY) != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        val now = android.os.SystemClock.uptimeMillis()
        val same = sbn.key == lastKey && "$title\n$text" == lastText
        lastKey = sbn.key; lastText = "$title\n$text"
        if (same && now - lastAt < REPEAT_QUIET_MS) { lastAt = now; return }
        lastAt = now
        hide(false)
        val card = LayoutInflater.from(context).inflate(R.layout.notification_card, null)
        card.findViewById<TextView>(R.id.notification_app_tv).text = host.appLabel(sbn.packageName)
        card.findViewById<TextView>(R.id.notification_title_tv).text = title
        card.findViewById<TextView>(R.id.notification_text_tv).text = text
        card.findViewById<ImageView>(R.id.notification_icon_iv).setImageDrawable(AppUtils.getAppIcon(context, sbn.packageName))
        card.findViewById<View>(R.id.notification_actions_layout).visibility = View.GONE
        card.setOnClickListener {
            hide(false)
            try {
                n.contentIntent?.send()
            } catch (_: Exception) {
            }
        }
        val params = Utils.makeWindowParams(Utils.dpToPx(context, 360), -2, context, host.preferSecondaryDisplay)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        // A Mac slides it in under the top bar; Windows and ChromeOS toast it above the taskbar.
        params.gravity = (if (host.barDockLayout) Gravity.TOP else Gravity.BOTTOM) or Gravity.END
        params.x = Utils.dpToPx(context, 12)
        params.y = (if (host.barDockLayout) host.topBarHeight else host.dockHeight) + Utils.dpToPx(context, 8)
        card.translationX = Utils.dpToPx(context, 380).toFloat()
        card.elevation = Utils.dpToPx(context, 6).toFloat()
        card.background = cardBackground()
        host.windowManager.addView(card, params)
        card.animate().translationX(0f).setDuration(280).setInterpolator(AccelerateDecelerateInterpolator()).start()
        banner = card
        handler.postDelayed(hideRunnable, 5000)
    }

    /** The card wears the desktop in use: glass and soft corners on macOS, acrylic on Windows 11, flat and square on Windows 10, round on ChromeOS. */
    private fun cardBackground() = android.graphics.drawable.GradientDrawable().apply {
        fun dp(v: Int) = Utils.dpToPx(context, v).toFloat()
        when (host.layout) {
            ShellLayout.BAR_DOCK -> { setColor(0xE61E1E1E.toInt()); cornerRadius = dp(18); setStroke(Utils.dpToPx(context, 1), 0x26FFFFFF) }
            ShellLayout.CENTERED -> { setColor(0xF22C2C2C.toInt()); cornerRadius = dp(8); setStroke(Utils.dpToPx(context, 1), 0x33FFFFFF) }
            ShellLayout.CLASSIC -> { setColor(0xF21F1F1F.toInt()); cornerRadius = 0f; setStroke(Utils.dpToPx(context, 1), WinStyle(host.layout).accent) }
            ShellLayout.SHELF -> { setColor(0xF2303134.toInt()); cornerRadius = dp(24) }
        }
    }

    fun hide(animate: Boolean) {
        handler.removeCallbacks(hideRunnable)
        val card = banner ?: return
        banner = null
        fun remove() {
            try {
                host.windowManager.removeViewImmediate(card)
            } catch (_: IllegalArgumentException) {
            }
        }
        if (animate) card.animate().translationX(Utils.dpToPx(context, 380).toFloat()).setDuration(260)
            .withEndAction { remove() }.start()
        else remove()
    }

    /** Takes the banner down at once and forgets any pending hide (the service is going away). */
    fun release() { handler.removeCallbacksAndMessages(null); hide(false) }
}
