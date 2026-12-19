package io.github.mackdex.desktop

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.utils.Utils
import org.json.JSONArray

/**
 * Remembers what was copied (text only) and shows it in a flyout: Win+V on Windows, the same on the
 * ChromeOS shelf, Ctrl+Alt+V on macOS. Tapping an entry pastes it into the field that has focus.
 */
class ClipboardHistory(
    private val context: Context,
    private val windowManager: WindowManager,
    private val layout: () -> ShellLayout,
    private val paste: (String) -> Unit
) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val items = ArrayList<String>()
    private var root: LinearLayout? = null
    private var listener: ClipboardManager.OnPrimaryClipChangedListener? = null

    val isShowing get() = root != null

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    fun start() {
        if (listener != null) return
        load()
        listener = ClipboardManager.OnPrimaryClipChangedListener { readWithFocus() }
        clipboard.addPrimaryClipChangedListener(listener)
    }

    fun stop() {
        listener?.let { clipboard.removePrimaryClipChangedListener(it) }
        listener = null
        // The shared reference must not keep a stopped instance (and the service behind it) alive.
        if (current === this) current = null
        hide()
    }

    /** Android only lets the focused app read the clipboard, so an invisible activity does it. */
    private fun readWithFocus() {
        current = this
        try {
            context.startActivity(android.content.Intent(context, io.github.mackdex.activities.ClipboardReadActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (e: Exception) { android.util.Log.d("MackDexClip", "start failed", e); record() }
    }

    private fun add(text: String) {
        items.remove(text)
        items.add(0, text)
        while (items.size > MAX) items.removeAt(items.size - 1)
        save()
        if (isShowing) render()
    }

    private fun record() {
        val text = try {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        } catch (_: Exception) { null }
        if (text.isNullOrBlank()) return
        items.remove(text)
        items.add(0, text)
        while (items.size > MAX) items.removeAt(items.size - 1)
        save()
        if (isShowing) render()
    }

    private fun load() {
        items.clear()
        try {
            val array = JSONArray(prefs.getString(KEY, "[]"))
            for (i in 0 until array.length()) items.add(array.getString(i))
        } catch (_: Exception) {}
    }

    private fun save() = prefs.edit().putString(KEY, JSONArray(items).toString()).apply()

    fun toggle(shelfHeight: Int, top: Int, screenWidth: Int, screenHeight: Int) =
        if (isShowing) hide() else show(shelfHeight, top, screenWidth, screenHeight)

    fun show(bottomInset: Int, top: Int, screenWidth: Int, screenHeight: Int) {
        if (isShowing) return
        val width = dp(360).coerceAtMost(screenWidth - dp(24))
        val height = dp(460).coerceAtMost(screenHeight - bottomInset - top - dp(24))
        val params = Utils.makeWindowParams(width, height, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = if (layout().hasTopBar) Gravity.TOP or Gravity.END else Gravity.BOTTOM or Gravity.END
        if (layout().hasTopBar) params.y = top + dp(8) else params.y = bottomInset + dp(10)
        params.x = dp(10)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(WinStyle(layout()).panel)
            clipToOutline = true
            elevation = dp(10).toFloat()
            setPadding(dp(14), dp(12), dp(14), dp(10))
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hide(); false }
        }
        root = panel
        windowManager.addView(panel, params)
        panel.alpha = 0f
        panel.animate().alpha(1f).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
        render()
        // Android does not tell background apps when something is copied, so look when the panel opens.
        readWithFocus()
    }

    private fun render() {
        val panel = root ?: return
        panel.removeAllViews()
        val head = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(context).apply {
            text = context.getString(R.string.clipboard_title)
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(TextView(context).apply {
            text = context.getString(R.string.clipboard_clear)
            setTextColor(WinStyle(layout()).accent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { items.clear(); save(); render() }
        })
        panel.addView(head)
        if (items.isEmpty()) {
            panel.addView(TextView(context).apply {
                text = context.getString(R.string.clipboard_empty)
                setTextColor(0xFFA0A0A0.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, dp(24), 0, 0)
            })
            return
        }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        items.forEach { text ->
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(6), dp(10))
                background = GradientDrawable().apply { setColor(0x22FFFFFF); cornerRadius = dp(8).toFloat() }
                isClickable = true
                setOnClickListener { hide(); paste(text) }
            }
            row.addView(TextView(context).apply {
                this.text = text
                setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(context).apply {
                this.text = "✕"; setTextColor(0xFFB0B0B0.toInt()); setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener { items.remove(text); save(); render() }
            })
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        panel.addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) },
            LinearLayout.LayoutParams(-1, 0, 1f))
    }

    fun hide() {
        val panel = root ?: return
        root = null
        try { windowManager.removeView(panel) } catch (_: IllegalArgumentException) {}
    }

    /** Puts [text] on the clipboard without it being counted as a new copy at the top twice. */
    fun setClip(text: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText("MackDex", text))
    }

    companion object {
        @Volatile private var current: ClipboardHistory? = null
        fun deliver(text: String) { current?.add(text) }
        private const val KEY = "clipboard_history"
        private const val MAX = 30
    }
}
