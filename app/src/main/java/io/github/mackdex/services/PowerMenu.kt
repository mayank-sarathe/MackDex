package io.github.mackdex.services

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import io.github.mackdex.R
import io.github.mackdex.utils.ColorUtils
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.Utils

/** The power menu: power off, restart, soft restart and lock, in a card in the middle of the screen. */
class PowerMenu(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefs: SharedPreferences,
    private val preferSecondaryDisplay: Boolean,
    private val lockScreen: () -> Unit
) {
    private var menu: LinearLayout? = null

    val isShowing get() = menu != null

    fun toggle() = if (isShowing) hide() else show()

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        // Showing it again must not stack a second card on top of the first.
        if (isShowing) return
        val params = Utils.makeWindowParams(Utils.dpToPx(context, 400), Utils.dpToPx(context, 120), context, preferSecondaryDisplay)
        params.gravity = Gravity.CENTER
        params.x = Utils.dpToPx(context, 10)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val card = LayoutInflater.from(context).inflate(R.layout.power_menu, null) as LinearLayout
        card.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) hide()
            false
        }
        fun button(id: Int, action: () -> Unit) = card.findViewById<ImageButton>(id).apply {
            ColorUtils.applySecondaryColor(context, prefs, this)
            setOnClickListener { hide(); action() }
        }
        button(R.id.power_off_btn) { DeviceUtils.shutdown() }
        button(R.id.restart_btn) { DeviceUtils.reboot() }
        button(R.id.soft_restart_btn) { DeviceUtils.softReboot() }
        button(R.id.lock_btn) { lockScreen() }
        ColorUtils.applyMainColor(context, prefs, card)
        windowManager.addView(card, params)
        menu = card
    }

    fun hide() {
        val card = menu ?: return
        menu = null
        if (card.isAttachedToWindow) try { windowManager.removeViewImmediate(card) } catch (_: IllegalArgumentException) {}
    }
}
