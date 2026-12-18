package io.github.mackdex.preferences

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import io.github.mackdex.desktop.ShellLayout

/** A small drawing of a screen in one [ShellLayout], for the layout picker. */
class LayoutThumbnailView(context: Context, private val layout: ShellLayout) : View(context) {
    var chosen = false
        set(value) {
            field = value
            invalidate()
        }
    var accentColor = 0xFF4A90D9.toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val density = resources.displayMetrics.density

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(width, (width * SCREEN_RATIO).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val border = 3 * density
        val w = width - 2 * border
        val h = height - 2 * border
        canvas.translate(border, border)

        // Screen
        paint.style = Paint.Style.FILL
        paint.color = WALLPAPER
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, 6 * density, 6 * density, paint)

        val barHeight = h * 0.13f
        val dot = barHeight * 0.56f
        if (layout == ShellLayout.BAR_DOCK) {
            paint.color = BAR
            rect.set(0f, 0f, w, h * 0.08f)
            canvas.drawRect(rect, paint)
            val dockWidth = APP_COUNT * dot * 1.5f + dot
            rect.set((w - dockWidth) / 2, h - barHeight * 1.5f, (w + dockWidth) / 2, h - barHeight * 0.4f)
            canvas.drawRoundRect(rect, rect.height() / 2, rect.height() / 2, paint)
            drawApps(canvas, rect.left + dot * 0.75f, rect.centerY(), dot * 0.8f, launcherFirst = true)
        } else {
            paint.color = BAR
            rect.set(0f, h - barHeight, w, h)
            canvas.drawRect(rect, paint)
            val centre = h - barHeight / 2
            val appsWidth = APP_COUNT * dot * 1.5f
            // Tray
            paint.color = TRAY
            rect.set(w - w * 0.2f, centre - dot * 0.35f, w - dot * 0.6f, centre + dot * 0.35f)
            canvas.drawRoundRect(rect, rect.height() / 2, rect.height() / 2, paint)
            when (layout) {
                ShellLayout.CENTERED ->
                    drawApps(canvas, (w - appsWidth) / 2, centre, dot, launcherFirst = true)

                ShellLayout.SHELF -> {
                    paint.color = LAUNCHER
                    canvas.drawCircle(dot, centre, dot / 2, paint)
                    drawApps(canvas, (w - appsWidth) / 2, centre, dot, launcherFirst = false)
                }

                else -> drawApps(canvas, dot * 0.6f, centre, dot, launcherFirst = true)
            }
        }

        if (chosen) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = border
            paint.color = accentColor
            rect.set(-border / 2, -border / 2, w + border / 2, h + border / 2)
            canvas.drawRoundRect(rect, 8 * density, 8 * density, paint)
        }
    }

    private fun drawApps(canvas: Canvas, startX: Float, centreY: Float, size: Float, launcherFirst: Boolean) {
        for (i in 0 until APP_COUNT) {
            paint.color = if (i == 0 && launcherFirst) LAUNCHER else APPS[i % APPS.size]
            val x = startX + i * size * 1.5f
            rect.set(x, centreY - size / 2, x + size, centreY + size / 2)
            canvas.drawRoundRect(rect, size * 0.3f, size * 0.3f, paint)
        }
    }

    private companion object {
        const val SCREEN_RATIO = 0.625f
        const val APP_COUNT = 5
        const val WALLPAPER = 0xFF3D5A73.toInt()
        const val BAR = 0xFF14191E.toInt()
        const val TRAY = 0xFF4B5660.toInt()
        const val LAUNCHER = 0xFFFFFFFF.toInt()
        val APPS = intArrayOf(
            0xFF5DADE2.toInt(), 0xFF58D68D.toInt(), 0xFFF5B041.toInt(), 0xFFEC7063.toInt()
        )
    }
}
