package io.github.mackdex.desktop

import android.accessibilityservice.AccessibilityService
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.provider.MediaStore
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import io.github.mackdex.R
import io.github.mackdex.utils.Utils

/**
 * Win+Shift+S / Cmd+Shift+4 style snipping: freezes the screen, lets you drag a rectangle,
 * and saves it to Pictures/MackDex.
 */
class ScreenSnip(
    private val service: AccessibilityService,
    private val windowManager: WindowManager,
    private val accent: () -> Int
) {
    private var overlay: View? = null
    val isShowing get() = overlay != null

    /** True from the request for a capture until its answer: a second request in that time would stack a second overlay. */
    private var capturing = false

    fun start(afterCapture: (() -> Unit)? = null) {
        if (isShowing || capturing) return
        capturing = true
        service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                capturing = false
                val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                val shot = hw?.copy(Bitmap.Config.ARGB_8888, false)
                result.hardwareBuffer.close()
                if (shot != null) show(shot)
            }
            override fun onFailure(errorCode: Int) {
                capturing = false
                Toast.makeText(service, R.string.snip_failed, Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun show(shot: Bitmap) {
        val params = Utils.makeWindowParams(-1, -1, service)
        params.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_FULLSCREEN
        params.fitInsetsTypes = 0
        val view = SnipView(service, shot, accent())
        overlay = view
        windowManager.addView(view, params)
        // Back closes it, and so does anything else taking the screen (Home, another app).
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.requestFocus()
        view.setOnKeyListener { _, code, e ->
            if (code == android.view.KeyEvent.KEYCODE_BACK && e.action == android.view.KeyEvent.ACTION_UP) { hide(); true } else false
        }
        val shownAt = android.os.SystemClock.uptimeMillis()
        view.viewTreeObserver.addOnWindowFocusChangeListener { focused ->
            if (!focused && android.os.SystemClock.uptimeMillis() - shownAt > 600) hide()
        }
    }

    fun hide() {
        val v = overlay ?: return
        overlay = null
        try { windowManager.removeView(v) } catch (_: IllegalArgumentException) {}
    }

    private fun save(rect: Rect, shot: Bitmap) {
        val cropped = Bitmap.createBitmap(shot, rect.left, rect.top, rect.width(), rect.height())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "MackDex-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MackDex")
        }
        // Writing a picture takes a moment and can fail (no storage); neither may freeze or stop the shell.
        val resolver = service.contentResolver
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread({
            var uri: android.net.Uri? = null
            val saved = try {
                uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                uri != null && resolver.openOutputStream(uri)?.use { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
            } catch (e: Exception) {
                android.util.Log.w("MackDex/Snip", "Could not save the picture", e)
                false
            }
            // Do not leave an empty entry in the gallery when the write failed.
            if (!saved) uri?.let { try { resolver.delete(it, null, null) } catch (_: Exception) {} }
            main.post { Toast.makeText(service, if (saved) R.string.snip_saved else R.string.snip_failed, Toast.LENGTH_SHORT).show() }
        }, "MackDex-snip-save").start()
    }

    private inner class SnipView(context: Context, private val shot: Bitmap, private val accent: Int) : View(context) {
        private var start: android.graphics.PointF? = null
        private var end: android.graphics.PointF? = null
        private val dim = Paint().apply { color = 0x99000000.toInt() }
        private val border = Paint().apply { color = accent; style = Paint.Style.STROKE; strokeWidth = 4f; isAntiAlias = true }
        private val hint = Paint().apply { color = Color.WHITE; textSize = 44f; isAntiAlias = true; textAlign = Paint.Align.CENTER }
        private val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }

        init {
            isFocusable = true
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        private fun rect(): RectF? {
            val s = start ?: return null; val e = end ?: return null
            return RectF(minOf(s.x, e.x), minOf(s.y, e.y), maxOf(s.x, e.x), maxOf(s.y, e.y))
        }

        override fun onDraw(canvas: Canvas) {
            val dst = Rect(0, 0, width, height)
            canvas.drawBitmap(shot, null, dst, null)
            canvas.drawRect(dst, dim)
            val r = rect()
            if (r == null) {
                canvas.drawText(context.getString(R.string.snip_hint), width / 2f, 120f, hint)
            } else {
                val src = Rect((r.left / width * shot.width).toInt(), (r.top / height * shot.height).toInt(),
                    (r.right / width * shot.width).toInt(), (r.bottom / height * shot.height).toInt())
                canvas.drawBitmap(shot, src, r, null)
                canvas.drawRect(r, border)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { start = android.graphics.PointF(e.x, e.y); end = start }
                MotionEvent.ACTION_MOVE -> { end = android.graphics.PointF(e.x, e.y); invalidate() }
                MotionEvent.ACTION_UP -> {
                    end = android.graphics.PointF(e.x, e.y)
                    val r = rect()
                    hide()
                    if (r != null && r.width() > 12 && r.height() > 12) {
                        val sx = shot.width / width.toFloat(); val sy = shot.height / height.toFloat()
                        val crop = Rect((r.left * sx).toInt().coerceAtLeast(0), (r.top * sy).toInt().coerceAtLeast(0),
                            (r.right * sx).toInt().coerceAtMost(shot.width), (r.bottom * sy).toInt().coerceAtMost(shot.height))
                        if (crop.width() > 0 && crop.height() > 0) save(crop, shot)
                    }
                }
                MotionEvent.ACTION_CANCEL -> hide()
            }
            return true
        }
    }
}
