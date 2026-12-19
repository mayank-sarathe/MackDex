package io.github.mackdex.utils

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Four rising bars, [bars] of them lit, like a phone's signal indicator. When [crossed] is set
 * (no SIM, or no service) every bar is dim and a slash goes through the icon.
 */
class SignalDrawable(var bars: Int) : Drawable() {
    var crossed = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        val gap = b.width() * 0.08f
        val barW = (b.width() - gap * 3) / 4f
        for (i in 0 until 4) {
            val h = b.height() * (0.35f + 0.65f * i / 3f)
            val left = b.left + i * (barW + gap)
            paint.style = Paint.Style.FILL
            paint.color = if (!crossed && i < bars) 0xFFFFFFFF.toInt() else if (crossed) 0x40FFFFFF else 0x55FFFFFF
            canvas.drawRoundRect(RectF(left, b.bottom - h, left + barW, b.bottom.toFloat()), 1.5f, 1.5f, paint)
        }
        if (crossed) {
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = b.height() * 0.11f
            paint.color = 0x99FFFFFF.toInt()
            canvas.drawLine(b.left + b.width() * 0.05f, b.bottom - b.height() * 0.05f,
                b.right - b.width() * 0.05f, b.top + b.height() * 0.05f, paint)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
