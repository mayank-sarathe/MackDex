package io.github.mackdex.desktop

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import io.github.mackdex.R
import io.github.mackdex.utils.Utils

/**
 * The clipboard history: what was copied, as text or as pictures, in a flyout (Win+V on Windows and
 * ChromeOS, Ctrl+Alt+V on macOS). Each entry can be pinned to the top, starred to survive "Clear
 * history", edited (text) or deleted; the search box filters the text; Private mode stops anything
 * new being remembered. Under the list are the pinned files and the latest screen captures.
 * Tapping a text pastes it into the field that has focus; tapping a picture puts it on the clipboard.
 */
class ClipboardHistory(
    private val context: Context,
    private val windowManager: WindowManager,
    private val layout: () -> ShellLayout,
    private val openFile: (Intent) -> Unit,
    private val paste: (String) -> Unit
) {
    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val store = ClipStore(context)
    private var root: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var body: LinearLayout? = null
    private var shelf: FilesShelf? = null
    private var query = ""
    private var editing: ClipStore.Item? = null
    private var listener: ClipboardManager.OnPrimaryClipChangedListener? = null

    val isShowing get() = root != null

    private fun dp(v: Int) = Utils.dpToPx(context, v)
    private val accent get() = WinStyle(layout()).accent

    fun start() {
        if (listener != null) return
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
        // Private mode: nothing is recorded, so nothing is even read.
        if (store.private) return
        current = this
        try {
            context.startActivity(Intent(context, io.github.mackdex.activities.ClipboardReadActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (e: Exception) { android.util.Log.d("MackDexClip", "start failed", e); recordText() }
    }

    private fun recordText() {
        val text = try {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 && it.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") != true }?.getItemAt(0)?.coerceToText(context)?.toString()
        } catch (_: Exception) { null }
        if (!text.isNullOrBlank()) addText(text)
    }

    private fun addText(text: String) { store.addText(text); if (isShowing) renderBody() }
    private fun addImage(bitmap: Bitmap) { store.addImage(bitmap); if (isShowing) renderBody() }

    fun toggle(shelfHeight: Int, top: Int, screenWidth: Int, screenHeight: Int) =
        if (isShowing) hide() else show(shelfHeight, top, screenWidth, screenHeight)

    fun show(bottomInset: Int, top: Int, screenWidth: Int, screenHeight: Int) {
        if (isShowing) return
        val width = dp(380).coerceAtMost(screenWidth - dp(24))
        val height = dp(640).coerceAtMost(screenHeight - bottomInset - top - dp(24))
        val p = Utils.makeWindowParams(width, height, context)
        p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        p.gravity = if (layout().hasTopBar) Gravity.TOP or Gravity.END else Gravity.BOTTOM or Gravity.END
        if (layout().hasTopBar) p.y = top + dp(8) else p.y = bottomInset + dp(10)
        p.x = dp(10)
        params = p
        query = ""; editing = null
        fullHeight = height
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(WinStyle(layout()).panel)
            clipToOutline = true
            elevation = dp(10).toFloat()
            setPadding(dp(12), dp(12), dp(12), dp(8))
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hide(); false }
        }
        root = panel
        settingsOpen = false
        buildPanel()
        windowManager.addView(panel, p)
        panel.alpha = 0f
        panel.animate().alpha(1f).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
        // Android does not tell background apps when something is copied, so look when the panel opens.
        readWithFocus()
    }

    private var fullHeight = 0
    private var settingsOpen = false

    /**
     * The panel has three looks. Normally: search, the history and the files cards, then the Private
     * mode switch and the buttons. With Private mode on nothing is being recorded, so only the
     * switch and Settings are left, as in the Linux clipboard managers. And the settings page.
     */
    private fun buildPanel() {
        val panel = root ?: return
        val p = params ?: return
        typing(false)
        panel.removeAllViews()
        shelf?.release(); shelf = null; shelfView = null; body = null
        editing = null
        when {
            settingsOpen -> { p.height = -2; panel.addView(settingsPage(), LinearLayout.LayoutParams(-1, -2)) }
            store.private -> { p.height = -2; panel.addView(footer(), LinearLayout.LayoutParams(-1, -2)) }
            else -> {
                p.height = fullHeight
                query = ""
                panel.addView(searchRow(), LinearLayout.LayoutParams(-1, dp(40)))
                val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                body = list
                panel.addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) },
                    LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
                panel.addView(footer(), LinearLayout.LayoutParams(-1, -2))
                shelf = FilesShelf(context, layout, openFile).also { shelfView = it.build() }
                renderBody()
            }
        }
        try { windowManager.updateViewLayout(panel, p) } catch (_: Exception) {}
    }

    /** The clipboard's own settings: what is remembered and how Clear history behaves. */
    private fun settingsPage(): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(context).apply {
            text = "‹"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f); setPadding(dp(6), 0, dp(14), dp(4))
            setOnClickListener { settingsOpen = false; buildPanel() }
        })
        head.addView(TextView(context).apply {
            text = context.getString(R.string.clipboard_settings); setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(head, LinearLayout.LayoutParams(-1, dp(40)))
        fun toggle(label: Int, hint: Int, value: Boolean, change: (Boolean) -> Unit) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(10), dp(4), dp(10)) }
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(context).apply { text = context.getString(label); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) })
            texts.addView(TextView(context).apply { text = context.getString(hint); setTextColor(0x99FFFFFF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f) })
            row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
            row.addView(Switch(context).apply { isChecked = value; setOnCheckedChangeListener { _, on -> change(on) } })
            box.addView(row)
        }
        toggle(R.string.clipboard_set_images, R.string.clipboard_set_images_hint, store.keepImages) { store.keepImages = it }
        toggle(R.string.clipboard_set_keep_marked, R.string.clipboard_set_keep_marked_hint, store.clearKeepsMarked) { store.clearKeepsMarked = it }
        // How many entries the history holds.
        val size = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(10), dp(4), dp(10)) }
        size.addView(TextView(context).apply { text = context.getString(R.string.clipboard_set_size); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) },
            LinearLayout.LayoutParams(0, -2, 1f))
        val sizes = intArrayOf(20, 40, 80, 150)
        val chips = ArrayList<TextView>()
        fun paint() = chips.forEachIndexed { i, c ->
            c.setTextColor(if (store.limit == sizes[i]) Color.BLACK else Color.WHITE)
            c.background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(if (store.limit == sizes[i]) accent else 0x22FFFFFF) }
        }
        sizes.forEach { n ->
            chips += TextView(context).apply {
                text = n.toString(); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(dp(10), dp(6), dp(10), dp(6)); gravity = Gravity.CENTER
                setOnClickListener { store.limit = n; paint() }
            }.also { size.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) }) }
        }
        paint()
        box.addView(size)
        return box
    }

    // The window takes the keyboard only while something in it is being typed into.
    private fun typing(on: Boolean) {
        val panel = root ?: return
        val p = params ?: return
        p.flags = if (on) p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() else p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try { windowManager.updateViewLayout(panel, p) } catch (_: Exception) {}
    }

    private fun showKeyboard(view: EditText) {
        typing(true)
        view.post {
            view.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun searchRow(): View {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(0x33000000); cornerRadius = dp(12).toFloat(); setStroke(dp(1), 0x33FFFFFF) }
            setPadding(dp(12), 0, dp(10), 0)
        }
        row.addView(icon(R.drawable.ic_search, 0xCCFFFFFF.toInt(), 18), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) })
        val field = EditText(context).apply {
            hint = context.getString(R.string.clipboard_search_hint)
            setHintTextColor(0x88FFFFFF.toInt()); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = null; isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim(); renderBody() }
            })
            setOnTouchListener { v, e -> if (e.action == MotionEvent.ACTION_DOWN) showKeyboard(this); false }
        }
        row.addView(field, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    private fun footer(): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (!store.private) box.addView(View(context).apply { setBackgroundColor(0x22FFFFFF) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6) })
        val private = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(8), dp(4), dp(8)) }
        private.addView(TextView(context).apply {
            text = context.getString(R.string.clipboard_private); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        private.addView(Switch(context).apply {
            isChecked = store.private
            setOnCheckedChangeListener { _, on ->
                store.private = on
                // On: the history goes out of sight and the panel shrinks to the switch and Settings.
                buildPanel()
            }
        })
        box.addView(private)
        fun action(label: Int, tap: () -> Unit) = box.addView(TextView(context).apply {
            text = context.getString(label); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(4), dp(10), dp(4), dp(10)); isClickable = true
            setOnClickListener { tap() }
        })
        action(R.string.clipboard_settings) { settingsOpen = true; buildPanel() }
        // Private mode keeps nothing, so there is nothing to clear.
        if (!store.private) action(R.string.clipboard_clear_history) { clearHistory() }
        return box
    }

    // The list -----------------------------------------------------------------------------------------

    private fun icon(res: Int, tint: Int, sizeDp: Int) = ImageView(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, res)?.mutate()?.apply { setTint(tint) })
    }

    private fun iconButton(res: Int, tint: Int, tap: () -> Unit) = icon(res, tint, 18).apply {
        setPadding(dp(5), dp(5), dp(5), dp(5)); isClickable = true
        setOnClickListener { tap() }
    }

    private fun clearHistory() {
        val (removed, kept) = store.clear()
        // What is on the clipboard now would be remembered again at the next look, so it goes too.
        suppressUntil = android.os.SystemClock.uptimeMillis() + 3_000
        try { clipboard.clearPrimaryClip() } catch (_: Exception) {}
        // The screen captures and suggested files start over as well.
        shelf?.clearAll()
        renderBody()
        Toast.makeText(context, if (kept > 0) context.getString(R.string.clipboard_cleared_kept, removed, kept)
        else context.getString(R.string.clipboard_cleared, removed), Toast.LENGTH_SHORT).show()
    }

    private fun renderBody() {
        val list = body ?: return
        list.removeAllViews()
        // A search looks in the text; pictures show only while the box is empty.
        val visible = store.sorted().filter { if (it.isImage) query.isEmpty() else query.isEmpty() || it.text!!.contains(query, true) }
        val pinned = visible.filter { it.pinned }
        val rest = visible.filter { !it.pinned }
        if (pinned.isNotEmpty()) {
            pinned.forEach { list.addView(row(it), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }) }
            list.addView(View(context).apply { setBackgroundColor(0x22FFFFFF) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(2) })
        }
        rest.forEach { list.addView(row(it), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }) }
        if (visible.isEmpty()) list.addView(TextView(context).apply {
            text = context.getString(if (query.isEmpty()) R.string.clipboard_empty else R.string.clipboard_no_match)
            setTextColor(0xFFA0A0A0.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(dp(4), dp(18), dp(4), dp(18))
        })
        // The files cards sit under the list; they were built once when the panel opened.
        shelfView?.let { list.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }) }
    }

    private var shelfView: View? = null

    private fun row(item: ClipStore.Item): View {
        if (editing === item && !item.isImage) return editRow(item)
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(4), dp(8))
            background = GradientDrawable().apply { setColor(if (item.pinned) (accent and 0x00FFFFFF) or 0x2A000000 else 0x1FFFFFFF); cornerRadius = dp(10).toFloat() }
            isClickable = true
            setOnClickListener { choose(item) }
        }
        if (item.isImage) {
            val thumb = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dp(6).toFloat() } }
            store.thumbnail(item, 160)?.let { thumb.setImageBitmap(it) }
            row.addView(thumb, LinearLayout.LayoutParams(dp(54), dp(40)).apply { marginEnd = dp(10) })
            row.addView(TextView(context).apply {
                text = context.getString(R.string.clipboard_image_size, item.width, item.height)
                setTextColor(0xCCFFFFFF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); isSingleLine = true
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(icon(R.drawable.ic_clip_image, 0x66FFFFFF, 18), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(4) })
        } else {
            row.addView(TextView(context).apply {
                text = item.text?.replace('\n', ' ')
                setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            row.addView(iconButton(R.drawable.ic_clip_edit, 0xCCFFFFFF.toInt()) { editing = item; renderBody() })
        }
        row.addView(iconButton(R.drawable.ic_clip_pin, if (item.pinned) accent else 0x66FFFFFF) { item.pinned = !item.pinned; store.save(); renderBody() })
        row.addView(iconButton(R.drawable.ic_clip_copy, 0xCCFFFFFF.toInt()) { copy(item) })
        row.addView(iconButton(R.drawable.ic_clip_star, if (item.starred) 0xFFFFC83D.toInt() else 0xCCFFFFFF.toInt()) { item.starred = !item.starred; store.save(); renderBody() })
        row.addView(iconButton(R.drawable.ic_clip_delete, 0xCCFFFFFF.toInt()) { store.delete(item); renderBody() })
        return row
    }

    private fun editRow(item: ClipStore.Item): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply { setColor(0x33000000); cornerRadius = dp(10).toFloat(); setStroke(dp(1), accent) }
        }
        val field = EditText(context).apply {
            setText(item.text); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            background = null; minLines = 2; maxLines = 6; gravity = Gravity.TOP or Gravity.START
            setSelection(text.length)
        }
        box.addView(field)
        val buttons = LinearLayout(context).apply { gravity = Gravity.END }
        fun button(label: Int, tap: () -> Unit) = buttons.addView(TextView(context).apply {
            text = context.getString(label); setTextColor(accent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(dp(12), dp(8), dp(8), dp(4))
            setOnClickListener { tap() }
        })
        button(R.string.cancel_label) { typing(false); editing = null; renderBody() }
        button(R.string.save_label) {
            val edited = field.text.toString()
            if (edited.isNotBlank()) { item.text = edited; store.save() }
            typing(false); editing = null; renderBody()
        }
        box.addView(buttons)
        showKeyboard(field)
        return box
    }

    /** A tap: text goes into the field that has focus; a picture goes on the clipboard, ready to paste. */
    private fun choose(item: ClipStore.Item) {
        hide()
        if (item.isImage) copy(item) else item.text?.let { paste(it) }
    }

    private fun copy(item: ClipStore.Item) {
        suppressUntil = android.os.SystemClock.uptimeMillis() + 3_000
        if (item.isImage) {
            val file = store.file(item) ?: return
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.clips", file)
            clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "MackDex picture", uri))
        } else clipboard.setPrimaryClip(ClipData.newPlainText("MackDex", item.text))
    }

    fun hide() {
        val panel = root ?: return
        root = null; body = null; params = null
        shelf?.release(); shelf = null; shelfView = null
        editing = null
        try { windowManager.removeView(panel) } catch (_: IllegalArgumentException) {}
    }

    /** Puts [text] on the clipboard without it being counted as a new copy at the top twice. */
    fun setClip(text: String) {
        suppressUntil = android.os.SystemClock.uptimeMillis() + 3_000
        clipboard.setPrimaryClip(ClipData.newPlainText("MackDex", text))
    }

    companion object {
        @Volatile private var current: ClipboardHistory? = null
        @Volatile private var suppressUntil = 0L

        private fun live() = current?.takeIf { android.os.SystemClock.uptimeMillis() > suppressUntil }
        fun deliver(text: String) { live()?.addText(text) }
        fun deliverImage(bitmap: Bitmap) { live()?.addImage(bitmap) }
    }
}
