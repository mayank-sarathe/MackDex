package io.github.mackdex.utils

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Wi-Fi as it is right now: a dot and three arcs, [level] of 0 to 4 lit (0 = a dot only), a slash when Wi-Fi is off,
 * all dim when it is on but not joined to a network, and a small orange mark when joined without internet.
 */
class WifiDrawable(var bars: Int = 4, var state: State = State.CONNECTED) : Drawable() {
    enum class State { OFF, DISCONNECTED, LIMITED, CONNECTED }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat(); val h = b.height().toFloat()
        val cx = b.left + w / 2f; val base = b.bottom - h * 0.16f
        val lit = 0xFFFFFFFF.toInt()
        val dim = 0x44FFFFFF
        val on = state == State.CONNECTED || state == State.LIMITED
        val stroke = h * 0.1f
        paint.strokeWidth = stroke
        paint.style = Paint.Style.FILL
        paint.color = if (on) lit else dim
        canvas.drawCircle(cx, base, stroke * 0.95f, paint)
        paint.style = Paint.Style.STROKE
        for (i in 1..3) {
            val r = h * 0.27f * i
            val arc = RectF(cx - r, base - r, cx + r, base + r)
            paint.color = if (on && bars >= i + 1) lit else dim
            canvas.drawArc(arc, 225f, 90f, false, paint)
        }
        if (state == State.OFF) {
            paint.color = 0xCCFFFFFF.toInt()
            canvas.drawLine(b.left + w * 0.12f, b.bottom - h * 0.1f, b.right - w * 0.12f, b.top + h * 0.1f, paint)
        }
        if (state == State.LIMITED) {
            paint.style = Paint.Style.FILL; paint.color = 0xFFFF9F0A.toInt()
            canvas.drawCircle(b.right - w * 0.14f, b.top + h * 0.16f, h * 0.15f, paint)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A speaker with [level] 0 to 3 sound waves; at 0 (muted) the waves are replaced by a slash. */
class VolumeDrawable(var tier: Int = 3) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat(); val h = b.height().toFloat()
        paint.color = 0xFFFFFFFF.toInt(); paint.style = Paint.Style.FILL
        val cy = b.top + h / 2f
        val body = Path().apply {
            moveTo(b.left + w * 0.10f, cy - h * 0.16f); lineTo(b.left + w * 0.30f, cy - h * 0.16f)
            lineTo(b.left + w * 0.50f, cy - h * 0.34f); lineTo(b.left + w * 0.50f, cy + h * 0.34f)
            lineTo(b.left + w * 0.30f, cy + h * 0.16f); lineTo(b.left + w * 0.10f, cy + h * 0.16f); close()
        }
        canvas.drawPath(body, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = h * 0.09f
        if (tier <= 0) {
            canvas.drawLine(b.left + w * 0.64f, cy - h * 0.18f, b.left + w * 0.92f, cy + h * 0.18f, paint)
            canvas.drawLine(b.left + w * 0.92f, cy - h * 0.18f, b.left + w * 0.64f, cy + h * 0.18f, paint)
        } else for (i in 1..3) {
            val r = h * 0.16f * i
            paint.color = if (tier >= i) 0xFFFFFFFF.toInt() else 0x44FFFFFF
            canvas.drawArc(RectF(b.left + w * 0.5f - r, cy - r, b.left + w * 0.5f + r, cy + r), -45f, 90f, false, paint)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
