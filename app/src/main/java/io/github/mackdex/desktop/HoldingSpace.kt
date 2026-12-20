package io.github.mackdex.desktop

import android.content.Context
import android.content.Intent
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.mackdex.utils.Utils

/**
 * The ChromeOS shelf's files tray: a panel above the right end of the shelf with the pinned files
 * (and suggestions) and the latest screen captures, opened from the folder button beside the status area.
 */
class HoldingSpace(
    private val context: Context,
    private val windowManager: WindowManager,
    private val layout: () -> ShellLayout,
    private val open: (Intent) -> Unit
) {
    private var root: ScrollView? = null
    private var shelf: FilesShelf? = null

    val isShowing get() = root != null

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    fun toggle(shelfHeight: Int, screenWidth: Int, screenHeight: Int) =
        if (isShowing) hide() else show(shelfHeight, screenWidth, screenHeight)

    fun show(shelfHeight: Int, screenWidth: Int, screenHeight: Int) {
        if (isShowing) return
        val files = FilesShelf(context, layout, open)
        shelf = files
        val width = dp(330).coerceAtMost(screenWidth - dp(24))
        val params = Utils.makeWindowParams(width, -2, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = Gravity.BOTTOM or Gravity.END
        params.x = dp(10); params.y = shelfHeight + dp(10)
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            addView(files.build())
        }
        val panel = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundResource(WinStyle(layout()).panel)
            clipToOutline = true
            elevation = dp(10).toFloat()
            addView(body)
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hide(); false }
        }
        // Never taller than the screen above the shelf.
        params.height = -2
        root = panel
        windowManager.addView(panel, params)
        panel.post {
            val limit = screenHeight - shelfHeight - dp(30)
            if (panel.height > limit) { params.height = limit; try { windowManager.updateViewLayout(panel, params) } catch (_: Exception) {} }
        }
        panel.alpha = 0f
        panel.animate().alpha(1f).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
    }

    fun hide() {
        val panel = root ?: return
        root = null
        shelf?.release(); shelf = null
        try { windowManager.removeView(panel) } catch (_: IllegalArgumentException) {}
    }
}
