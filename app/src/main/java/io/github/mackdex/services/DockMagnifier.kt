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

    /** Swells [icons] around [pointerX]; the row stays centred where it was. */
    fun hover(pointerX: Int, icons: List<ImageView>) {
        val shown = icons.filter { it.isShown && it.drawable != null && it.width > 0 }.sortedBy { screenRect(it).left }
        if (shown.isEmpty()) return clear()
        val layer = ensureOverlay()
        val rects = shown.map { screenRect(it) }
        val sigma = dp(46).toFloat()
        val peak = 0.62f
        val scales = rects.map { r ->
            val d = (pointerX - r.centerX()).toFloat()
            1f + peak * exp(-(d * d) / (2 * sigma * sigma))
        }
        // Each icon owns the space up to the next one, so growing pushes neighbours aside.
        val pitches = rects.indices.map { i ->
            if (i < rects.size - 1) rects[i + 1].left - rects[i].left
            else if (i > 0) rects[i].left - rects[i - 1].left
            else rects[i].width()
        }
        val gaps = rects.indices.map { i -> max(0, pitches[i] - rects[i].width()) }
        val widths = rects.indices.map { i -> rects[i].width() * scales[i] + gaps[i] }
        val extra = widths.sum() - pitches.sum()
        var x = rects.first().left - extra / 2f

        layer.removeAllViews()
        hidden.forEach { it.alpha = 1f }
        hidden.clear()
        shown.forEachIndexed { i, icon ->
            val size = rects[i].width() * scales[i]
            val copy = ImageView(context).apply {
                setImageDrawable(icon.drawable.constantState?.newDrawable()?.mutate() ?: icon.drawable)
                scaleType = icon.scaleType
                setPadding(icon.paddingLeft, icon.paddingTop, icon.paddingRight, icon.paddingBottom)
            }
            val height = rects[i].height() * scales[i]
            layer.addView(copy, FrameLayout.LayoutParams(size.toInt(), height.toInt()).apply {
                leftMargin = x.toInt()
                // Grow upwards from the dock: the bottom edge stays put.
                topMargin = (rects[i].bottom - height).toInt()
            })
            x += widths[i]
            icon.alpha = 0f
            hidden += icon
        }
    }

    /** Puts the real icons back and removes the overlay. */
    fun clear() {
        hidden.forEach { it.alpha = 1f }
        hidden.clear()
        val layer = overlay ?: return
        overlay = null
        try {
            overlayManager?.removeViewImmediate(layer)
        } catch (_: IllegalArgumentException) {
        }
    }

    /** The launch bounce: [icon] hops three times, as an app does in the dock while it opens. */
    fun bounce(icon: ImageView) {
        if (!icon.isShown || icon.drawable == null) return
        clear()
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
                if (overlay === layer) clear()
            }
        })
        hop.start()
    }
}
