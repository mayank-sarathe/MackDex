package io.github.mackdex.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.mackdex.R
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Windows Task View: every open window as a card with its picture, name and a close button,
 * over a dimmed desktop. Tap a card to switch to it; tap the empty area or press Esc to leave.
 */
class TaskView(
    private val context: Context,
    private val windowManager: WindowManager,
    private val host: Host
) {
    class Window(val taskId: Int, val packageName: String, val title: String, val icon: Drawable?)

    interface Host {
        fun windows(): List<Window>
        fun snapshot(taskId: Int): Bitmap?
        fun switchTo(window: Window)
        fun close(window: Window)
    }

    private var root: FrameLayout? = null
    val isShowing get() = root != null

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    fun toggle(taskbarHeight: Int, screenWidth: Int, screenHeight: Int, rounded: Boolean, accent: Int) {
        if (isShowing) hide() else show(taskbarHeight, screenWidth, screenHeight, rounded, accent)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(taskbarHeight: Int, screenWidth: Int, screenHeight: Int, rounded: Boolean, accent: Int) {
        if (isShowing) return
        val params = Utils.makeWindowParams(screenWidth, screenHeight - taskbarHeight, context)
        params.gravity = Gravity.TOP or Gravity.START
        params.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        params.fitInsetsTypes = 0

        val frame = FrameLayout(context).apply { setBackgroundColor(0xE6101010.toInt()); alpha = 0f }
        val windows = host.windows()
        if (windows.isEmpty()) {
            frame.addView(TextView(context).apply {
                text = context.getString(R.string.task_view_empty)
                setTextColor(0xFFBBBBBB.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f); gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
        } else {
            val columns = if (screenWidth > dp(1000)) 3 else 2
            val gap = dp(20)
            val cardWidth = ((screenWidth - dp(120) - gap * (columns - 1)) / columns).coerceAtMost(dp(420))
            val cardHeight = cardWidth * 10 / 16
            val grid = GridLayout(context).apply { columnCount = columns }
            windows.forEach { window ->
                val card = card(window, cardWidth, cardHeight, rounded, accent)
                grid.addView(card, GridLayout.LayoutParams().apply { width = cardWidth; height = ViewGroup.LayoutParams.WRAP_CONTENT; setMargins(gap / 2, gap / 2, gap / 2, gap / 2) })
            }
            val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; setOnClickListener { hide() } }
            val holder = FrameLayout(context)
            holder.addView(grid, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(48) })
            scroll.addView(holder, FrameLayout.LayoutParams(-1, -2))
            frame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
            // A tap on the dim area between cards closes Task View.
            holder.setOnClickListener { hide() }
        }
        frame.isFocusableInTouchMode = true
        frame.setOnKeyListener { _, code, e ->
            if (code == KeyEvent.KEYCODE_ESCAPE && e.action == KeyEvent.ACTION_UP) { hide(); true } else false
        }
        frame.setOnClickListener { hide() }
        windowManager.addView(frame, params)
        frame.animate().alpha(1f).setDuration(160).setInterpolator(DecelerateInterpolator()).start()
        root = frame
        frame.requestFocus()
    }

    fun hide() {
        val frame = root ?: return
        root = null
        try { windowManager.removeView(frame) } catch (_: IllegalArgumentException) {}
    }

    private fun card(window: Window, width: Int, height: Int, rounded: Boolean, accent: Int): View {
        val radius = if (rounded) dp(8).toFloat() else 0f
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xFF2B2B2B.toInt()); cornerRadius = radius }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            isClickable = true
            setOnClickListener { hide(); host.switchTo(window) }
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, 0, 0) }
        header.addView(ImageView(context).apply { setImageDrawable(window.icon) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        header.addView(TextView(context).apply {
            text = window.title
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val close = ImageView(context).apply {
            setImageResource(R.drawable.ic_win_close)
            setPadding(dp(11), dp(11), dp(11), dp(11))
            background = context.getDrawable(R.drawable.win_close_bg)
            setOnClickListener {
                host.close(window)
                (column.parent as? GridLayout)?.removeView(column)
            }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(40), dp(40)))
        column.addView(header, LinearLayout.LayoutParams(-1, dp(40)))

        val picture = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF1E1E1E.toInt())
            setImageDrawable(window.icon)
            setPadding(width / 3, height / 5, width / 3, height / 5)
        }
        column.addView(picture, LinearLayout.LayoutParams(-1, height))
        CoroutineScope(Dispatchers.Main).launch {
            val bitmap = withContext(Dispatchers.IO) { host.snapshot(window.taskId) }
            if (bitmap != null && root != null) {
                picture.setPadding(0, 0, 0, 0)
                picture.scaleType = ImageView.ScaleType.CENTER_CROP
                picture.setImageBitmap(bitmap)
            }
        }
        // The accent outline shows while a finger or the pointer is on the card.
        column.setOnHoverListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER -> (v.background as GradientDrawable).setStroke(dp(2), accent)
                MotionEvent.ACTION_HOVER_EXIT -> (v.background as GradientDrawable).setStroke(0, 0)
            }
            false
        }
        return column
    }
}
