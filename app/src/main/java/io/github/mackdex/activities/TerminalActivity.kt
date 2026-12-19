package io.github.mackdex.activities

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.utils.Utils
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import kotlin.concurrent.thread

/**
 * A small terminal that runs Android's own shell (/system/bin/sh, a Linux shell) with the same
 * permissions as MackDex. The macOS layout dresses it as Terminal with a zsh-style prompt; the
 * other layouts show a plain sh prompt. There is no pseudo-terminal, so full-screen programs
 * (vi, top) are not supported; ordinary commands and their output are.
 */
class TerminalActivity : AppCompatActivity() {
    private lateinit var out: TextView
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private var shell: Process? = null
    private var stdin: BufferedWriter? = null
    private var cwd = ""
    private val mac by lazy { ShellLayout.from(PreferenceManager.getDefaultSharedPreferences(this)) == ShellLayout.BAR_DOCK }
    private val history = ArrayList<String>()
    private var historyAt = 0

    private fun dp(v: Int) = Utils.dpToPx(this, v)
    private fun prompt() = if (mac) "${System.getProperty("user.name") ?: "user"}@mackdex ${cwd.substringAfterLast('/').ifEmpty { "/" }} % " else "${cwd.ifEmpty { "~" }} $ "

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.terminal)
        supportActionBar?.hide()
        val bg = if (mac) 0xFF1E1E1E.toInt() else 0xFF0C0C0C.toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg); setPadding(dp(12), dp(34), dp(12), dp(84)) }
        out = TextView(this).apply {
            typeface = Typeface.MONOSPACE; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(if (mac) 0xFFE5E5E5.toInt() else 0xFFCCCCCC.toInt()); setTextIsSelectable(true)
        }
        scroll = ScrollView(this).apply { addView(out) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        input = EditText(this).apply {
            typeface = Typeface.MONOSPACE; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.WHITE); setHintTextColor(0xFF777777.toInt()); hint = getString(R.string.terminal_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEND; isSingleLine = true; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(10)); setBackgroundColor(if (mac) 0xFF2A2A2A.toInt() else 0xFF1A1A1A.toInt())
            setOnEditorActionListener { _, _, _ -> submit(); true }
            setOnKeyListener { _, code, e ->
                if (e.action == KeyEvent.ACTION_DOWN && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN)) { browse(code == KeyEvent.KEYCODE_DPAD_UP); true }
                else if (e.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_ENTER) { submit(); true } else false
            }
        }
        root.addView(input, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        input.requestFocus()
        out.setOnClickListener { input.requestFocus() }
        startShell()
        print(getString(R.string.terminal_banner, if (mac) "zsh-style" else "sh") + "\n")
        send("pwd")
    }

    private fun startShell() {
        try {
            val builder = ProcessBuilder("/system/bin/sh").redirectErrorStream(true)
            builder.directory(filesDir)
            builder.environment().apply { put("HOME", filesDir.path); put("TERM", "dumb"); put("PS1", "") }
            val p = builder.start()
            shell = p; stdin = BufferedWriter(OutputStreamWriter(p.outputStream))
            thread(isDaemon = true) {
                p.inputStream.bufferedReader().forEachLine { line -> runOnUiThread { handle(line) } }
                runOnUiThread { print("\n[process ended]\n") }
            }
        } catch (e: Exception) { print("Could not start the shell: ${e.message}\n") }
    }

    private fun handle(line: String) {
        if (line.startsWith(MARK)) { cwd = line.removePrefix(MARK); return }
        print(line + "\n")
    }

    private fun print(s: String) { out.append(s); scroll.post { scroll.fullScroll(android.view.View.FOCUS_DOWN) } }

    private fun submit() {
        val cmd = input.text.toString(); input.setText("")
        print(prompt() + cmd + "\n")
        if (cmd.isBlank()) return
        history += cmd; historyAt = history.size
        when (cmd.trim()) { "clear" -> { out.text = ""; return }; "exit" -> { finish(); return } }
        send(cmd)
    }

    /** Runs the command, then reports the working directory so the prompt can follow `cd`. */
    private fun send(cmd: String) {
        try { stdin?.apply { write(cmd + "\necho \"$MARK\$PWD\"\n"); flush() } } catch (e: Exception) { print("[shell not running]\n") }
    }

    private fun browse(up: Boolean) {
        if (history.isEmpty()) return
        historyAt = (historyAt + if (up) -1 else 1).coerceIn(0, history.size)
        input.setText(history.getOrElse(historyAt) { "" }); input.setSelection(input.text.length)
    }

    override fun onDestroy() { super.onDestroy(); shell?.destroy() }

    companion object { private const val MARK = "\u0001MDCWD:" }
}
