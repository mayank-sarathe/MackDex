package io.github.mackdex.utils

import android.view.View
import android.view.View.MeasureSpec
import java.util.WeakHashMap

/**
 * Keeps a bar from overflowing on a narrow screen.
 *
 * The top bar and the taskbar hold more than a phone's width can show. The optional items are hidden, least important
 * first, until the rest fits, and brought back when the bar gets wider again (a phone turned sideways, a bigger display).
 * Only items this class hid are brought back, and only if they were showing before.
 */
object BarFit {
    private val hiddenByFit = WeakHashMap<View, Boolean>()

    private fun restore() {
        for (v in hiddenByFit.keys.toList()) {
            // Someone else may have changed it since; only undo our own hiding.
            if (v.visibility == View.GONE) v.visibility = View.VISIBLE
        }
        hiddenByFit.clear()
    }

    /** Width a view wants, in px, for a bar [height] px tall. */
    fun widthOf(v: View?, height: Int): Int {
        if (v == null || v.visibility == View.GONE) return 0
        v.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(height.coerceAtLeast(1), MeasureSpec.AT_MOST)
        )
        return v.measuredWidth
    }

    /** Hide the items of [order] one by one until [fits] is true. Returns how many were hidden. */
    fun run(order: List<View?>, reset: Boolean = true, fits: () -> Boolean): Int {
        if (reset) restore()
        var hidden = 0
        for (v in order) {
            if (fits()) break
            if (v == null || v.visibility != View.VISIBLE) continue
            hiddenByFit[v] = true
            v.visibility = View.GONE
            hidden++
        }
        return hidden
    }
}
