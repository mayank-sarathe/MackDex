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
        if (host.layout.hasPanels) card.setBackgroundResource(WinStyle(host.layout).panel)
        host.windowManager.addView(card, params)
        card.animate().translationX(0f).setDuration(280).setInterpolator(AccelerateDecelerateInterpolator()).start()
        banner = card
        handler.postDelayed(hideRunnable, 5000)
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
