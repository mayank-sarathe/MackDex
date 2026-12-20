package io.github.mackdex.services

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val FLOAT_STABLE_TICKS = 1
private const val FLOAT_FADE_MS = 120L
private const val FLOATING_TITLE_HEIGHT_DP = 30
private const val FLOATING_TITLE_OVERLAP_DP = 20
private const val FLOATING_FRAME_EDGE_DP = 3

/**
 * The title bar that rides on a floating window when "buttons for floating windows" is set to "on
 * the window": back, forward, the window's name and minimise, maximise and close (or the three
 * traffic lights on macOS), with a thin frame drawn around bar and window. It follows the window
 * through every move and resize, stays out of sight until the window has held still, and dragging
 * its title moves the window with it.
 */
class FloatingTitleBar(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val host: Host
) {
    interface Host {
        val layout: ShellLayout
        val barDockLayout: Boolean
        val topBarHeight: Int
        fun back()
        fun goForward()
        fun minimize()
        fun toggleMaximize()
        fun close()
        fun showWindowMenu(anchor: View)
        fun frontTaskId(): Int
        suspend fun taskBounds(taskId: Int): Rect?
        /** Moves [taskId] to [bounds] the way a finger would: user-driven, keeping the window. */
        fun resizeTaskLive(taskId: Int, bounds: Rect)
        fun refreshFront()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var floatingBar: View? = null
    private var floatingBarParams: WindowManager.LayoutParams? = null
    private var floatingFrame: View? = null
    private var floatingFrameParams: WindowManager.LayoutParams? = null
    private var floatingFrameBottom = 0
    private var lastFloatBounds: Rect? = null
    private var floatStableTicks = 0

    /** True while the title is being dragged: the shell leaves the bar alone then. */
    var dragging = false
        private set

    companion object {
        /** The glyphs inside the three lights only appear while the pointer is over them. */
        @SuppressLint("ClickableViewAccessibility")
        fun bindTrafficLights(bar: View) = bindTrafficLights(
            listOf(
                bar.findViewById<ImageView>(R.id.float_close_btn),
                bar.findViewById<ImageView>(R.id.float_minimize_btn),
                bar.findViewById<ImageView>(R.id.float_maximize_btn)
            )
        )

        /** [views] are close, minimise and zoom, in that order; hovering shows their symbols. */
        fun bindTrafficLights(views: List<ImageView>) {
            val lights = views.zip(
                listOf(R.drawable.ic_tl_close, R.drawable.ic_tl_min, R.drawable.ic_tl_zoom)
            )
            val hover = View.OnHoverListener { _, event ->
                val over = event.action == MotionEvent.ACTION_HOVER_ENTER ||
                        event.action == MotionEvent.ACTION_HOVER_MOVE
                lights.forEach { (view, glyph) ->
                    if (over) view.setImageResource(glyph) else view.setImageDrawable(null)
                }
                false
            }
            lights.forEach { (view, _) -> view.setOnHoverListener(hover) }
        }
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show(bounds: Rect, label: CharSequence) {
        val height = Utils.dpToPx(context, FLOATING_TITLE_HEIGHT_DP)
        val traffic = host.barDockLayout && prefs.getBoolean("mac_window_buttons", true)
        val bar = floatingBar ?: LayoutInflater.from(ContextThemeWrapper(context, R.style.AppTheme_Dock))
            .inflate(if (traffic) R.layout.floating_title_bar_mac else R.layout.floating_title_bar, null)
            .also { created ->
                if (traffic) bindTrafficLights(created)
                created.findViewById<View>(R.id.float_back_btn)
                    .setOnClickListener { host.back() }
                created.findViewById<View>(R.id.float_forward_btn).setOnClickListener { host.goForward() }
                created.findViewById<View>(R.id.float_minimize_btn)
                    .setOnClickListener { host.minimize() }
                created.findViewById<View>(R.id.float_maximize_btn).apply {
                    setOnClickListener { host.toggleMaximize() }
                    // Windows 11: the snap layouts open on long press or after hovering the button.
                    setOnLongClickListener { host.showWindowMenu(it); true }
                    if (host.layout.hasPanels) {
                        val open = Runnable { host.showWindowMenu(this) }
                        setOnHoverListener { v, event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_HOVER_ENTER -> v.postDelayed(open, 600)
                                MotionEvent.ACTION_HOVER_EXIT -> v.removeCallbacks(open)
                            }
                            false
                        }
                    }
                }
                created.findViewById<View>(R.id.float_close_btn).setOnClickListener { host.close() }
                created.findViewById<View>(R.id.float_title).setOnTouchListener(FloatingBarDrag())
                val params = Utils.makeWindowParams(bounds.width(), height, context)
                params.gravity = Gravity.TOP or Gravity.START
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                params.fitInsetsTypes = 0
                floatingBarParams = params
                windowManager.addView(created, params)
                floatingBar = created
            }
        val params = floatingBarParams ?: return
        val title = bar.findViewById<TextView>(R.id.float_title)
        if (title.text != label) title.text = label
        // While the window is still moving (opening, shrinking, being dragged by the system)
        // its reported position runs behind what is on screen, so the bar would sit in the
        // wrong place. Keep it out of sight until the window has held still for two ticks.
        if (bounds != lastFloatBounds) {
            lastFloatBounds = Rect(bounds)
            floatStableTicks = 0
            bar.visibility = View.INVISIBLE
            floatingFrame?.visibility = View.INVISIBLE
            return
        }
        if (floatStableTicks < FLOAT_STABLE_TICKS) {
            floatStableTicks++
            if (floatStableTicks < FLOAT_STABLE_TICKS) return
        }
        // Fade in, so a window that has only just settled does not meet a bar that pops.
        if (bar.visibility != View.VISIBLE) {
            bar.alpha = 0f
            bar.visibility = View.VISIBLE
            bar.animate().alpha(1f).setDuration(FLOAT_FADE_MS).start()
        }
        floatingFrame?.let {
            if (it.visibility != View.VISIBLE) {
                it.alpha = 0f
                it.visibility = View.VISIBLE
                it.animate().alpha(1f).setDuration(FLOAT_FADE_MS).start()
            }
        }
        // The bar sits on the window's top edge, but never slides under the top of the screen.
        val highest = if (host.barDockLayout) host.topBarHeight else DeviceUtils.getStatusBarHeight(context)
        // The bar overlaps the top of the window by a little, covering the window's own
        // rounded corners and handle, so that bar and window read as one piece.
        val overlap = Utils.dpToPx(context, FLOATING_TITLE_OVERLAP_DP)
        val edge = Utils.dpToPx(context, FLOATING_FRAME_EDGE_DP)
        val newX = bounds.left - edge
        val newY = maxOf(bounds.top - height + overlap, highest)
        val newWidth = bounds.width() + 2 * edge
        // Nothing moved since the last tick: leave the windows alone.
        if (params.x == newX && params.y == newY && params.width == newWidth &&
            floatingFrameBottom == bounds.bottom
        ) return
        floatingFrameBottom = bounds.bottom
        params.x = newX
        params.y = newY
        params.width = newWidth
        windowManager.updateViewLayout(bar, params)

        // The frame wraps window and bar together. It only draws an outline and lets
        // every touch through to the app.
        val frame = floatingFrame ?: View(context).also { created ->
            created.setBackgroundResource(R.drawable.floating_frame)
            val frameParams = Utils.makeWindowParams(1, 1, context)
            frameParams.gravity = Gravity.TOP or Gravity.START
            frameParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            frameParams.fitInsetsTypes = 0
            floatingFrameParams = frameParams
            windowManager.addView(created, frameParams)
            floatingFrame = created
        }
        val frameParams = floatingFrameParams ?: return
        frameParams.x = params.x
        frameParams.y = params.y
        frameParams.width = params.width
        frameParams.height = bounds.bottom + edge - params.y
        windowManager.updateViewLayout(frame, frameParams)
    }

    fun hide() {
        floatingFrame?.let {
            try {
                windowManager.removeViewImmediate(it)
            } catch (e: IllegalArgumentException) {
                Log.w("MackDex/Window", "Floating frame was already gone", e)
            }
        }
        floatingFrame = null
        floatingFrameParams = null
        lastFloatBounds = null
        floatStableTicks = 0
        val bar = floatingBar ?: return
        floatingBar = null
        floatingBarParams = null
        dragging = false
        try {
            windowManager.removeViewImmediate(bar)
        } catch (e: IllegalArgumentException) {
            Log.w("MackDex/Window", "Floating title bar was already gone", e)
        }
    }

    /** True when the window buttons ride on each floating window, rather than staying in the top bar. */
    val wrapsWindows: Boolean
        get() = prefs.getString("floating_buttons", "top_bar") == "window"
    private val MOVE_GAP_MS: Long = 25L
    private val APP_LAG_MS = 330L
    private var moveThreadStarted = false
    private val moveThread by lazy { android.os.HandlerThread("MackDex-move").also { it.start(); moveThreadStarted = true } }
    private val moveHandler by lazy { Handler(moveThread.looper) }
    /** The newest place to move the dragged window to; taken and cleared in one step by the move thread. */
    private val pendingMove = java.util.concurrent.atomic.AtomicReference<Pair<Int, Rect>?>(null)
    private val moveRunner: Runnable = Runnable {
        val (id, rect) = pendingMove.getAndSet(null) ?: return@Runnable
        val t0 = SystemClock.uptimeMillis()
        try {
            host.resizeTaskLive(id, rect)
        } catch (e: Exception) {
            Log.w("MackDex/Window", "Could not move task $id", e)
        }
        // Give the system time to put this one on screen before the next.
        moveHandler.postDelayed({ if (pendingMove.get() != null) moveRunner2() }, MOVE_GAP_MS)
    }
    private fun moveRunner2() { moveRunner.run() }

    /** Asks for the task to be moved; if a move is still running only the newest one is kept. */
    private fun moveTaskLive(id: Int, rect: Rect) {
        val idle = pendingMove.getAndSet(id to Rect(rect)) == null
        if (idle && !moveHandler.hasCallbacks(moveRunner)) moveHandler.post(moveRunner)
    }

    /** Dragging a floating window's title moves the bar and the window together. */
    private inner class FloatingBarDrag : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var targetX = 0
        private var targetY = 0
        private var released = false
        private var taskId = -1
        private var taskStart: Rect? = null

        /**
         * The system glides a window to where it was told to go, so the app trails the
         * finger a little. The bar glides the same way, so the two stay together instead of
         * the bar racing ahead.
         */
        private val history = ArrayDeque<Triple<Long, Int, Int>>()

        private val follow = object : Runnable {
            override fun run() {
                val params = floatingBarParams
                if (params == null) { dragging = false; return }
                val now = SystemClock.uptimeMillis()
                // Where the finger was a moment ago is where the app is now.
                val at = now - APP_LAG_MS
                while (history.size > 2 && history[1].first <= at) history.removeFirst()
                val a = history.first()
                val b = history.getOrNull(1)
                var x = a.second.toFloat()
                var y = a.third.toFloat()
                if (b != null && b.first > a.first && at > a.first) {
                    val f = ((at - a.first).toFloat() / (b.first - a.first)).coerceIn(0f, 1f)
                    x += (b.second - a.second) * f
                    y += (b.third - a.third) * f
                }
                params.x = x.toInt()
                params.y = y.toInt()
                floatingBar?.let { windowManager.updateViewLayout(it, params) }
                floatingFrameParams?.let { frameParams ->
                    frameParams.x = params.x
                    frameParams.y = params.y
                    floatingFrame?.let { windowManager.updateViewLayout(it, frameParams) }
                }
                val arrived = history.size <= 1 || at >= history.last().first
                if (released && arrived) {
                    dragging = false
                    host.refreshFront()
                    // The window has landed: bring the buttons back.
                    handler.postDelayed({
                        floatingBar?.animate()?.alpha(1f)?.setDuration(FLOAT_FADE_MS)?.start()
                        floatingFrame?.animate()?.alpha(1f)?.setDuration(FLOAT_FADE_MS)?.start()
                    }, 350)
                } else {
                    Choreographer.getInstance().postFrameCallback { run() }
                }
            }
        }

        private fun pushTask() {
            val from = taskStart ?: return
            val moved = Rect(from)
            moved.offset(targetX - startX, targetY - startY)
            moveTaskLive(taskId, moved)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val params = floatingBarParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    taskStart = null
                    taskId = host.frontTaskId()
                    if (taskId != -1) scope.launch {
                        taskStart = host.taskBounds(taskId)
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    targetX = startX + (event.rawX - downX).toInt()
                    targetY = startY + (event.rawY - downY).toInt()
                    val moment = SystemClock.uptimeMillis()
                    if (!dragging) {
                        dragging = true
                        released = false
                        // No buttons while the window is on the move: they could only trail it.
                        floatingBar?.animate()?.cancel()
                        floatingFrame?.animate()?.cancel()
                        floatingBar?.alpha = 0f
                        floatingFrame?.alpha = 0f
                        history.clear()
                        history.addLast(Triple(moment, params.x, params.y))
                        Choreographer.getInstance().postFrameCallback { follow.run() }
                    }
                    history.addLast(Triple(moment, targetX, targetY))
                    pushTask()
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        pushTask()
                        released = true
                    } else host.refreshFront()
                }
            }
            return true
        }
    }

    /** Ends the thread that moves the dragged window. */
    fun release() {
        hide()
        if (moveThreadStarted) { moveHandler.removeCallbacksAndMessages(null); moveThread.quitSafely() }
    }
}
