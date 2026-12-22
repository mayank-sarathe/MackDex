package io.github.mackdex.activities

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import io.github.mackdex.desktop.ClipboardHistory

/** Invisible and short-lived: Android only lets the focused app read the clipboard. */
class ClipboardReadActivity : Activity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.postDelayed({ finish() }, 1500)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        done = true
        try {
            val clip = (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
            val item = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            val uri = item?.uri
            if (clip != null && uri != null && clip.description.hasMimeType("image/*")) {
                // The picture is only readable while this window has focus: read it now, on this
                // thread, but hand the (scaled) copy over after.
                readPicture(uri)?.let { ClipboardHistory.deliverImage(it) }
            } else if (clip?.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") != true) {
                // Copies marked sensitive (password managers) are never kept in the history.
                val text = item?.coerceToText(this)?.toString()
                if (!text.isNullOrBlank()) ClipboardHistory.deliver(text)
            }
        } catch (_: Exception) {
        }
        finish()
        overridePendingTransition(0, 0)
    }

    /** The picture behind [uri], decoded no larger than needed (the history keeps at most 1600 pixels a side). */
    private fun readPicture(uri: android.net.Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sample = (maxOf(bounds.outWidth, bounds.outHeight) / 1600).coerceAtLeast(1)
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    } catch (_: Exception) { null }
}
