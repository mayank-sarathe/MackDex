package io.github.mackdex.desktop

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * Makes a card follow the size it is given. The card is laid out in a virtual box and the box is
 * scaled to fill the real one, so at any size, and any shape, the text, the graphs and the spacing
 * keep their proportions and nothing is cut off.
 *
 * The scale is set by the tighter side of the real box against the card's own size ([designWidth] by
 * [designHeight], in pixels). The virtual box is made as large, in the card's own units, as it takes
 * to fill the other side too, so a card given a wider or taller shape gets room, not stretching.
 */
class FitBox(context: Context, private val content: View, private val designWidth: Int, private val designHeight: Int) : ViewGroup(context) {
    init {
        clipChildren = true
        addView(content)
        content.pivotX = 0f; content.pivotY = 0f
    }

    private var scale = 1f

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec).takeIf { it > 0 } ?: designWidth
        val h = MeasureSpec.getSize(heightSpec).takeIf { it > 0 } ?: designHeight
        scale = minOf(w / designWidth.toFloat(), h / designHeight.toFloat()).coerceAtLeast(0.05f)
        content.measure(
            MeasureSpec.makeMeasureSpec((w / scale).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((h / scale).toInt(), MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        content.scaleX = scale; content.scaleY = scale
    }
}
