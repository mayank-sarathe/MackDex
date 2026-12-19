package io.github.mackdex.utils

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** Four rising bars, [bars] of them lit, like a phone's signal indicator. */
class SignalDrawable(var bars: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        val gap = b.width() * 0.08f
        val barW = (b.width() - gap * 3) / 4f
        for (i in 0 until 4) {
            val h = b.height() * (0.35f + 0.65f * i / 3f)
            val left = b.left + i * (barW + gap)
            paint.color = if (i < bars) 0xFFFFFFFF.toInt() else 0x55FFFFFF
            canvas.drawRoundRect(RectF(left, b.bottom - h, left + barW, b.bottom.toFloat()), 1.5f, 1.5f, paint)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
