package io.github.mackdex.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mackdex.utils.Utils

/**
 * The macOS app switcher (Cmd+Tab): a translucent rounded bar of app icons in the middle of the
 * screen, most recent first, with the chosen one highlighted and named. Tab or the arrows move the
 * choice, Q quits that app, H hides it, Esc leaves; letting go of Cmd (or tapping an icon) switches.
 */
class AppSwitcher(
    private val context: Context,
    private val windowManager: WindowManager,
    private val host: TaskView.Host
) {
    private var root: FrameLayout? = null
    private var windows: MutableList<TaskView.Window> = mutableListOf()
    private var selected = 0
    private val tiles = mutableListOf<FrameLayout>()
    private var nameView: TextView? = null

    val isShowing get() = root != null

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    /** Opens with the second-most-recent app chosen, as Cmd+Tab does; [backwards] starts from the last. */
    @SuppressLint("ClickableViewAccessibility")
    fun show(screenWidth: Int, screenHeight: Int, backwards: Boolean = false) {
        if (isShowing) return
        windows = host.windows().toMutableList()
        if (windows.isEmpty()) return
        selected = when {
            windows.size == 1 -> 0
            backwards -> windows.size - 1
            else -> 1
        }
        val params = Utils.makeWindowParams(screenWidth, screenHeight, context)
        params.gravity = Gravity.TOP or Gravity.START
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        params.fitInsetsTypes = 0

        val frame = FrameLayout(context).apply { alpha = 0f }
        frame.setOnClickListener { hide() }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(14), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(0xD92B2B2E.toInt()); cornerRadius = dp(26).toFloat(); setStroke(dp(1), 0x33FFFFFF)
            }
            elevation = dp(16).toFloat()
            isClickable = true
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tiles.clear()
        windows.forEachIndexed { index, window ->
            val tile = FrameLayout(context).apply {
                setPadding(dp(8), dp(8), dp(8), dp(8))
                addView(ImageView(context).apply { setImageDrawable(window.icon) }, FrameLayout.LayoutParams(dp(68), dp(68)))
                setOnClickListener { commit(index) }
            }
            tiles.add(tile)
            row.addView(tile, LinearLayout.LayoutParams(dp(84), dp(84)).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        panel.addView(row)
        nameView = TextView(context).apply {
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        panel.addView(nameView)
        // Never wider than the screen: a long list scrolls its labels off rather than the bar.
        frame.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        paint()
        windowManager.addView(frame, params)
        frame.animate().alpha(1f).setDuration(110).setInterpolator(DecelerateInterpolator()).start()
        root = frame
    }

    private fun paint() {
        tiles.forEachIndexed { i, tile ->
            tile.background = if (i == selected) GradientDrawable().apply { setColor(0x55FFFFFF); cornerRadius = dp(16).toFloat() } else null
        }
        nameView?.text = windows.getOrNull(selected)?.title.orEmpty()
    }

    fun next() = move(1)
    fun previous() = move(-1)

    private fun move(delta: Int) {
        if (windows.isEmpty()) return
        selected = (selected + delta + windows.size) % windows.size
        paint()
    }

    /** Q: quits the chosen app and keeps the switcher open on the next one. */
    fun quitSelected() {
        val window = windows.getOrNull(selected) ?: return
        host.close(window)
        windows.removeAt(selected)
        if (windows.isEmpty()) { hide(); return }
        selected = selected.coerceAtMost(windows.size - 1)
        rebuild()
    }

    private fun rebuild() {
        val frame = root ?: return
        val width = frame.width
        val height = frame.height
        hide()
        val keep = windows.toList()
        show(width, height)
        windows = keep.toMutableList()
    }

    /** Lets go of Cmd: switches to the chosen app. */
    fun commit(index: Int = selected) {
        val window = windows.getOrNull(index)
        hide()
        if (window != null) host.switchTo(window)
    }

    fun hide() {
        val frame = root ?: return
        root = null
        try { windowManager.removeView(frame) } catch (_: IllegalArgumentException) {}
    }
}
