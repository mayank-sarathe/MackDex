package io.github.mackdex.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.utils.Utils

/**
 * A real terminal: the Termux terminal emulator (a full xterm-compatible emulator with a
 * pseudo-terminal) running Android's own Linux shell. Ctrl, arrows, colours, history and
 * full-screen programs work. It runs with MackDex's permissions and has no package manager.
 */
class TerminalActivity : AppCompatActivity(), TerminalViewClient, TerminalSessionClient {
    private lateinit var view: TerminalView
    private var session: TerminalSession? = null
    private var ctrl = false
    private var alt = false
    private lateinit var ctrlKey: TextView
    private lateinit var altKey: TextView
    private val mac by lazy { ShellLayout.from(PreferenceManager.getDefaultSharedPreferences(this)) == ShellLayout.BAR_DOCK }

    private fun dp(v: Int) = Utils.dpToPx(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.terminal)
        supportActionBar?.hide()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        view = TerminalView(this, null).apply {
            setTerminalViewClient(this@TerminalActivity)
            setTextSize(dp(15)); setTypeface(Typeface.MONOSPACE)
            isFocusable = true; isFocusableInTouchMode = true
            setPadding(dp(10), dp(34), dp(10), 0)
        }
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(extraKeys(), LinearLayout.LayoutParams(-1, -2))
        root.addView(View(this), LinearLayout.LayoutParams(-1, dp(80)))
        setContentView(root)

        val home = filesDir.absolutePath
        val prompt = if (mac) "mayank@mackdex \${PWD##*/} % " else "\$PWD \$ "
        val env = arrayOf(
            "HOME=$home", "TERM=xterm-256color", "COLORTERM=truecolor", "LANG=en_US.UTF-8",
            "PATH=/system/bin:/system/xbin:/vendor/bin", "PS1=$prompt", "TMPDIR=${cacheDir.absolutePath}"
        )
        session = TerminalSession("/system/bin/sh", home, arrayOf("sh"), env, 2000, this).also { view.attachSession(it) }
        view.post { view.requestFocus(); showKeyboard() }
    }

    private fun showKeyboard() =
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(view, 0)

    /** Keys a phone keyboard lacks: Esc, Tab, Ctrl, Alt, arrows and a few symbols. */
    private fun extraKeys(): View {
        val bar = LinearLayout(this).apply { setBackgroundColor(0xFF1B1B1B.toInt()); setPadding(dp(6), dp(4), dp(6), dp(4)) }
        fun key(label: String, onTap: (TextView) -> Unit) = TextView(this).apply {
            text = label; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.MONOSPACE; setPadding(dp(12), dp(8), dp(12), dp(8)); isClickable = true
            setOnClickListener { onTap(this) }
        }.also { bar.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        fun send(code: Int) { view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code)) }
        fun text(s: String) { session?.write(s) }
        key("ESC") { text("\u001b") }
        key("TAB") { text("\t") }
        ctrlKey = key("CTRL") { ctrl = !ctrl; it.setTextColor(if (ctrl) 0xFFFF453A.toInt() else Color.WHITE) }
        altKey = key("ALT") { alt = !alt; it.setTextColor(if (alt) 0xFFFF453A.toInt() else Color.WHITE) }
        key("←") { send(KeyEvent.KEYCODE_DPAD_LEFT) }
        key("↑") { send(KeyEvent.KEYCODE_DPAD_UP) }
        key("↓") { send(KeyEvent.KEYCODE_DPAD_DOWN) }
        key("→") { send(KeyEvent.KEYCODE_DPAD_RIGHT) }
        key("-") { text("-") }
        key("/") { text("/") }
        key("|") { text("|") }
        return bar
    }

    override fun onDestroy() { super.onDestroy(); session?.finishIfRunning() }

    // ---------------------------------------------------------------- TerminalViewClient
    private var fontSize = 0
    override fun onScale(scale: Float): Float {
        if (fontSize == 0) fontSize = dp(15)
        if (scale > 1.15f || scale < 0.87f) { fontSize = (fontSize * scale).toInt().coerceIn(dp(8), dp(40)); view.setTextSize(fontSize); return 1f }
        return scale
    }
    override fun onSingleTapUp(e: MotionEvent) { view.requestFocus(); showKeyboard() }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey(): Boolean = ctrl.also { if (it) { ctrl = false; ctrlKey.setTextColor(Color.WHITE) } }
    override fun readAltKey(): Boolean = alt.also { if (it) { alt = false; altKey.setTextColor(Color.WHITE) } }
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() {}

    // ---------------------------------------------------------------- TerminalSessionClient
    override fun onTextChanged(changedSession: TerminalSession) { view.onScreenUpdated() }
    override fun onTitleChanged(changedSession: TerminalSession) {}
    override fun onSessionFinished(finishedSession: TerminalSession) { finish() }
    override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("terminal", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        clip?.getItemAt(0)?.coerceToText(this)?.toString()?.let { this.session?.write(it) }
    }
    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) {}
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) {}
    override fun getTerminalCursorStyle(): Int? = null

    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
    override fun hasLogLevelDebug() = false
    override fun hasLogLevelVerbose() = false
}
