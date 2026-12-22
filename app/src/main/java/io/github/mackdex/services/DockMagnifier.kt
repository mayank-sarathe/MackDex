package io.github.mackdex.services

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import io.github.mackdex.utils.Utils
import kotlin.math.exp
import kotlin.math.max

/**
 * The macOS dock effects: icons swell under the pointer, and an app bounces while it opens.
 *
 * The dock window is only as tall as the dock, so a larger icon would be cut off. The
 * enlarged copies are therefore drawn in a see-through window the size of the screen that
 * lets every touch and hover through; the real icons are hidden while it is up.
 */
class DockMagnifier(
    private val context: Context,
    private val windowManager: () -> WindowManager,
    private val accessibilityWindow: () -> Boolean,
    private val secondary: () -> Boolean
) {
    private var overlay: FrameLayout? = null
    private var overlayManager: WindowManager? = null
    private val hidden = ArrayList<View>()

    private fun dp(value: Int) = Utils.dpToPx(context, value)

    private fun ensureOverlay(): FrameLayout {
        overlay?.let { return it }
        val layer = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
        val params = Utils.makeWindowParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            context, secondary(), accessibilityWindow()
        )
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        params.gravity = Gravity.TOP or Gravity.START
        val manager = windowManager()
        manager.addView(layer, params)
        overlay = layer
        overlayManager = manager
        return layer
    }

    private fun screenRect(view: View): Rect {
        val spot = IntArray(2)
        view.getLocationOnScreen(spot)
        return Rect(spot[0], spot[1], spot[0] + view.width, spot[1] + view.height)
    }

    private var shown: List<ImageView> = emptyList()
    private var rects: List<Rect> = emptyList()
    private var copies: List<ImageView> = emptyList()
    private var current: FloatArray = FloatArray(0)
    private var target: FloatArray = FloatArray(0)
    private var closing = false
    private var ticking = false

    private val frame = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            ticking = false
            var moving = false
            for (i in current.indices) {
                val delta = target[i] - current[i]
                if (kotlin.math.abs(delta) > 0.004f) {
                    current[i] += delta * 0.32f
                    moving = true
                } else current[i] = target[i]
            }
            place()
            if (moving) schedule()
            else if (closing) finish()
        }
    }

    private fun schedule() {
        if (ticking) return
        ticking = true
        android.view.Choreographer.getInstance().postFrameCallback(frame)
    }

    /** Swells [icons] around [pointerX]; the row stays centred where it was. */
    fun hover(pointerX: Int, icons: List<ImageView>) {
        val now = icons.filter { it.isShown && it.drawable != null && it.width > 0 }
            .sortedBy { screenRect(it).left }
        if (now.isEmpty()) return clear()
        closing = false
        val layer = ensureOverlay()
        // The dock can change under a swollen row (an app opens or closes, the bar resizes): start again from the real icons.
        val moved = shown.isNotEmpty() && now == shown && now.indices.any { screenRect(now[it]) != rects[it] }
        if (now != shown || copies.isEmpty() || moved) {
            hidden.forEach { it.alpha = 1f }
            hidden.clear()
            layer.removeAllViews()
            shown = now
            rects = now.map { screenRect(it) }
            current = FloatArray(now.size) { 1f }
            copies = now.map { icon ->
                ImageView(context).apply {
                    setImageDrawable(icon.drawable.constantState?.newDrawable()?.mutate() ?: icon.drawable)
                    scaleType = icon.scaleType
                    setPadding(icon.paddingLeft, icon.paddingTop, icon.paddingRight, icon.paddingBottom)
                }.also {
                    layer.addView(it, FrameLayout.LayoutParams(1, 1))
                    icon.alpha = 0f
                    hidden += icon
                }
            }
        }
        val sigma = dp(46).toFloat()
        target = FloatArray(shown.size) { i ->
            val d = (pointerX - rects[i].centerX()).toFloat()
            1f + 0.62f * exp(-(d * d) / (2 * sigma * sigma))
        }
        schedule()
        watch()
    }

    /** While the row is swollen, drop it if the dock underneath changes or the pointer has left without a clear. */
    private val watcher = object : Runnable {
        override fun run() {
            val layer = overlay ?: return
            val changed = shown.isEmpty() || shown.indices.any { !shown[it].isShown || screenRect(shown[it]) != rects[it] }
            if (changed) finish() else layer.postDelayed(this, 400)
        }
    }

    private fun watch() {
        overlay?.let { it.removeCallbacks(watcher); it.postDelayed(watcher, 400) }
    }

    /** Lays the copies out for the scales they have reached so far. */
    private fun place() {
        if (copies.isEmpty()) return
        // Each icon owns the space up to the next one, so growing pushes neighbours aside.
        val pitches = rects.indices.map { i ->
            if (i < rects.size - 1) rects[i + 1].left - rects[i].left
            else if (i > 0) rects[i].left - rects[i - 1].left
            else rects[i].width()
        }
        val gaps = rects.indices.map { i -> max(0, pitches[i] - rects[i].width()) }
        val widths = rects.indices.map { i -> rects[i].width() * current[i] + gaps[i] }
        val extra = widths.sum() - pitches.sum()
        var x = rects.first().left - extra / 2f
        copies.forEachIndexed { i, copy ->
            val size = (rects[i].width() * current[i]).toInt()
            val height = (rects[i].height() * current[i]).toInt()
            copy.layoutParams = (copy.layoutParams as FrameLayout.LayoutParams).apply {
                width = size; this.height = height
                leftMargin = x.toInt()
                // Grow upwards from the dock: the bottom edge stays put.
                topMargin = rects[i].bottom - height
            }
            x += widths[i]
        }
    }

    /** Lets the icons settle back to size, then puts the real ones back. */
    fun clear(immediate: Boolean = false) {
        if (overlay == null) return
        if (immediate || copies.isEmpty()) return finish()
        closing = true
        target = FloatArray(current.size) { 1f }
        schedule()
    }

    private fun finish() {
        closing = false
        android.view.Choreographer.getInstance().removeFrameCallback(frame)
        ticking = false
        hidden.forEach { it.alpha = 1f }
        hidden.clear()
        shown = emptyList(); rects = emptyList(); copies = emptyList()
        current = FloatArray(0); target = FloatArray(0)
        val layer = overlay ?: return
        overlay = null
        try {
            overlayManager?.removeViewImmediate(layer)
        } catch (_: IllegalArgumentException) {
        }
    }

    /** The "poof" of an icon dragged off the dock: it swells and fades away where it was dropped. */
    fun poof(icon: ImageView) {
        if (icon.drawable == null) return
        finish()
        val layer = ensureOverlay()
        val rect = screenRect(icon)
        val copy = ImageView(context).apply {
            setImageDrawable(icon.drawable.constantState?.newDrawable()?.mutate() ?: icon.drawable)
            scaleType = icon.scaleType
            setPadding(icon.paddingLeft, icon.paddingTop, icon.paddingRight, icon.paddingBottom)
        }
        layer.addView(copy, FrameLayout.LayoutParams(rect.width(), rect.height()).apply {
            leftMargin = rect.left; topMargin = rect.top
        })
        copy.animate().alpha(0f).scaleX(1.7f).scaleY(1.7f).setDuration(260)
            .withEndAction { if (overlay === layer) finish() }.start()
    }

    /** The launch bounce: [icon] hops three times, as an app does in the dock while it opens. */
    fun bounce(icon: ImageView) {
        if (!icon.isShown || icon.drawable == null) return
        finish()
        val layer = ensureOverlay()
        val rect = screenRect(icon)
        val copy = ImageView(context).apply {
            setImageDrawable(icon.drawable.constantState?.newDrawable()?.mutate() ?: icon.drawable)
            scaleType = icon.scaleType
            setPadding(icon.paddingLeft, icon.paddingTop, icon.paddingRight, icon.paddingBottom)
        }
        layer.addView(copy, FrameLayout.LayoutParams(rect.width(), rect.height()).apply {
            leftMargin = rect.left; topMargin = rect.top
        })
        icon.alpha = 0f
        val hop = ObjectAnimator.ofFloat(copy, View.TRANSLATION_Y, 0f, -dp(34).toFloat(), 0f).apply {
            duration = 520
            repeatCount = 2
            interpolator = DecelerateInterpolator()
        }
        hop.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                icon.alpha = 1f
                if (overlay === layer) finish()
            }
        })
        hop.start()
    }
}
