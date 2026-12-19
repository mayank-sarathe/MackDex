package io.github.mackdex.activities

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import io.github.mackdex.desktop.ClipboardHistory

/** Invisible and short-lived: Android only lets the focused app read the clipboard. */
class ClipboardReadActivity : Activity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.postDelayed({ finish() }, 1200)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        done = true
        val text = try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        } catch (_: Exception) { null }
        if (!text.isNullOrBlank()) ClipboardHistory.deliver(text)
        finish()
        overridePendingTransition(0, 0)
    }
}
