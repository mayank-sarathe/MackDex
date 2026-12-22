package io.github.mackdex.services

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import io.github.mackdex.utils.Utils

/**
 * The "poof" of an icon dragged off the dock. (The hover magnification and launch bounce this class once
 * also drew were removed: they left stale icons on the macOS dock and the other layouts never had them.)
 *
 * The dock window is only as tall as the dock, so the effect is drawn in a see-through window the size of
 * the screen that lets every touch through.
 */
class DockMagnifier(
    private val context: Context,
    private val windowManager: () -> WindowManager,
    private val accessibilityWindow: () -> Boolean,
    private val secondary: () -> Boolean
) {
    private var overlay: FrameLayout? = null
    private var overlayManager: WindowManager? = null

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

    /** Takes the effect window down at once. */
    fun clear(immediate: Boolean = false) = finish()

    private fun finish() {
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
}
