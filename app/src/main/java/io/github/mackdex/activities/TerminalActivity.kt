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
import android.widget.PopupWindow
import android.widget.CheckBox
import android.widget.EditText
import android.content.Intent
import android.os.Build
import androidx.appcompat.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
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
open class TerminalActivity : AppCompatActivity(), TerminalViewClient, TerminalSessionClient {
    /** True for MackShell, the window whose shell runs at shell level through the helper. Never taken from an intent. */
    protected open val privileged = false
    private var mdx: io.github.mackdex.privileged.MdxServer? = null
    private lateinit var view: TerminalView
    private var session: TerminalSession? = null
    private var ctrl = false
    private var alt = false
    private lateinit var ctrlKey: TextView
    private lateinit var altKey: TextView
    private lateinit var titleTv: TextView
    private lateinit var header: View
    private lateinit var keys: View
    private var readOnly = false
    private var fontSize = 0
    private var zoom = 100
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
            setPadding(dp(10), dp(4), dp(10), 0)
        }
        header = buildHeader()
        root.addView(header, LinearLayout.LayoutParams(-1, -2))
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
        keys = extraKeys()
        root.addView(keys, LinearLayout.LayoutParams(-1, -2))
        root.addView(View(this), LinearLayout.LayoutParams(-1, dp(80)))
        setContentView(root)

        val home = filesDir.canonicalPath
        val who = termUser() + "@" + hostName()
        if (privileged) { openPrivileged(); return }
        // The first start unpacks about a thousand small files for zsh. That is done off the main
        // thread, so the window opens at once; the shell attaches as soon as it is ready.
        Thread({
            val zsh = io.github.mackdex.utils.ZshSetup.binary(this)?.takeIf { io.github.mackdex.utils.ZshSetup.prepare(this) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                session = if (zsh != null && !intent.getBooleanExtra("force_sh", false)) startZsh(zsh, home) else startSh(home, who)
                view.attachSession(session)
                view.requestFocus(); showKeyboard()
            }
        }, "MackDex-zsh-setup").start()
    }

    // ------------------------------------------------------------ MackShell (shell level, behind the gate)

    /**
     * The sudo password prompt (Linux style): asks for the MackShell password, or creates it the first time.
     * Wrong answers are slowed and locked out by [io.github.mackdex.privileged.SudoAuth]. Runs [go] with the outcome.
     */
    private fun askPassword(title: String, text: String, go: (Boolean) -> Unit) {
        val auth = io.github.mackdex.privileged.SudoAuth
        val creating = !auth.isSet(this)
        val pad = (resources.displayMetrics.density * 20).toInt()
        val box = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        fun field(hint: Int) = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setHint(hint); setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            // Never show a typed character, not even for a moment (the stock method reveals the last one).
            transformationMethod = object : android.text.method.TransformationMethod {
                override fun getTransformation(source: CharSequence, v: android.view.View?): CharSequence =
                    object : CharSequence {
                        override val length get() = source.length
                        override fun get(index: Int) = '\u2022'
                        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = "\u2022".repeat(endIndex - startIndex)
                        override fun toString() = "\u2022".repeat(source.length)
                    }
                override fun onFocusChanged(v: android.view.View?, s: CharSequence?, focused: Boolean, d: Int, r: android.graphics.Rect?) {}
            }
        }
        val pw = field(R.string.sudo_pw_hint)
        val pw2 = field(R.string.sudo_pw_repeat)
        val status = android.widget.TextView(this).apply { setTextColor(0xFFFF8A80.toInt()); setPadding(0, pad / 2, 0, 0) }
        box.addView(pw); if (creating) box.addView(pw2); box.addView(status)
        var done = false
        fun end(ok: Boolean) { if (done) return; done = true; go(ok) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (creating) getString(R.string.sudo_pw_create_title) else title)
            .setMessage(if (creating) getString(R.string.sudo_pw_create_text) else text)
            .setView(box)
            .setPositiveButton(R.string.mackshell_allow, null)
            .setNegativeButton(android.R.string.cancel) { _, _ -> end(false) }
            .setOnCancelListener { end(false) }.create()
        dialog.setOnShowListener {
            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            pw.requestFocus()
            val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val submit = android.view.View.OnKeyListener { _, code, ev ->
                if (code == android.view.KeyEvent.KEYCODE_ENTER && ev.action == android.view.KeyEvent.ACTION_UP) { if (ok.isEnabled) ok.performClick(); true } else code == android.view.KeyEvent.KEYCODE_ENTER
            }
            (if (creating) pw2 else pw).apply {
                setOnKeyListener(submit)
                setOnEditorActionListener { _, _, _ -> if (ok.isEnabled) ok.performClick(); true }
            }
            ok.setOnClickListener {
                val typed = pw.text.toString()
                if (creating) {
                    if (typed != pw2.text.toString() || !auth.setFirst(this, typed)) { status.setText(R.string.sudo_pw_mismatch); return@setOnClickListener }
                    pw.text.clear(); pw2.text.clear(); dialog.dismiss(); end(true); return@setOnClickListener
                }
                ok.isEnabled = false; status.setTextColor(0xFFB0BEC5.toInt()); status.setText(R.string.sudo_pw_checking)
                Thread({
                    val r = auth.verify(applicationContext, typed)
                    runOnUiThread {
                        status.setTextColor(0xFFFF8A80.toInt())
                        when (r) {
                            is io.github.mackdex.privileged.SudoAuth.Result.Ok -> { pw.text.clear(); dialog.dismiss(); end(true) }
                            is io.github.mackdex.privileged.SudoAuth.Result.Bad -> { status.text = getString(R.string.sudo_pw_wrong, r.left); pw.text.clear(); ok.isEnabled = true }
                            is io.github.mackdex.privileged.SudoAuth.Result.Locked -> { status.text = getString(R.string.sudo_pw_locked, r.seconds); pw.text.clear(); ok.isEnabled = true }
                            else -> { dialog.dismiss(); end(false) }
                        }
                    }
                }, "MackDex-sudo-auth").start()
            }
        }
        dialog.show()
    }

    /** Opening MackShell is like `sudo -i`: the password, then a five-minute window. */
    private fun confirmPrivileged(title: String, text: String, go: (Boolean) -> Unit) {
        if (io.github.mackdex.privileged.ShellGate.isOpen()) { go(true); return }
        askPassword(title, text, go)
    }

    private fun openPrivileged() {
        Thread({
            val ok = try { io.github.mackdex.privileged.AdbShell.init(applicationContext); io.github.mackdex.privileged.AdbShell.isAvailable() } catch (_: Exception) { false }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!ok) {
                    AlertDialog.Builder(this).setTitle(R.string.mackshell_unavailable_title).setMessage(R.string.mackshell_unavailable)
                        .setPositiveButton(android.R.string.ok) { _, _ -> finish() }.setOnCancelListener { finish() }.show()
                    return@runOnUiThread
                }
                confirmPrivileged(getString(R.string.mackshell_confirm_title), getString(R.string.mackshell_confirm_text)) { yes ->
                    if (isFinishing || isDestroyed) return@confirmPrivileged
                    if (!yes) {
                        io.github.mackdex.privileged.ShellGate.audit(this, "mackshell", "DENIED", "window")
                        finish(); return@confirmPrivileged
                    }
                    io.github.mackdex.privileged.ShellGate.grant()
                    io.github.mackdex.privileged.ShellGate.audit(this, "mackshell", "OPEN", "interactive shell")
                    session = startAdbShell()
                    view.attachSession(session)
                    view.requestFocus(); showKeyboard()
                }
            }
        }, "MackDex-shell-check").start()
    }

    private fun startAdbShell(): TerminalSession {
        val ctx = applicationContext
        val transport = object : TerminalSession.Transport {
            @Volatile private var pty: io.github.mackdex.privileged.AdbShell.PtyShell? = null
            private val ready = java.util.concurrent.CountDownLatch(1)
            override fun start(columns: Int, rows: Int, sink: TerminalSession.Sink) {
                try {
                    val srv = ensureMdx() ?: throw java.io.IOException("could not start the confirmation listener")
                    val zsh = io.github.mackdex.utils.ZshSetup.binary(ctx)
                    io.github.mackdex.privileged.MdxShell.prepare(srv.port, srv.secret, zsh?.absolutePath)
                    pty = io.github.mackdex.privileged.AdbShell.openPty(io.github.mackdex.privileged.MdxShell.launch(zsh != null), columns, rows,
                        { d, n -> sink.output(d, n) },
                        { code ->
                            io.github.mackdex.privileged.ShellGate.audit(ctx, "mackshell", "CLOSE", "exit $code")
                            sink.exited(code)
                        })
                } finally { ready.countDown() }
            }
            override fun write(data: ByteArray, offset: Int, count: Int) {
                ready.await(10, java.util.concurrent.TimeUnit.SECONDS)
                pty?.write(data, offset, count)
            }
            override fun resize(columns: Int, rows: Int) { pty?.resize(columns, rows) }
            override fun close() { pty?.close() }
        }
        return TerminalSession(transport, 2000, this)
    }

    /** Starts the listener that `sudo` and `mdx` call; returns the environment entries that let this window's shell reach it. */
    private fun startMdx(): Array<String> = try {
        val server = ensureMdx()!!
        arrayOf("MDX_PORT=${server.port}", "MDX_TOKEN=${server.secret}")
    } catch (_: Exception) { emptyArray() }

    @Synchronized private fun ensureMdx(): io.github.mackdex.privileged.MdxServer? = try {
        mdx ?: run {
        io.github.mackdex.privileged.AdbShell.init(applicationContext)
        val server = io.github.mackdex.privileged.MdxServer(applicationContext, object : io.github.mackdex.privileged.MdxServer.Host {
            override fun consent(command: String, risk: io.github.mackdex.privileged.ShellGate.Risk): Boolean = askConsent(command, risk)
            override fun openShell() { runOnUiThread { startActivity(Intent(this@TerminalActivity, PrivilegedTerminalActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) } }
        })
        server.start(); mdx = server
        server
        }
    } catch (_: Exception) { null }

    /** The sudo question: shows the exact command, then (if the device has a lock) asks for it. Blocks the calling thread. */
    private fun askConsent(command: String, risk: io.github.mackdex.privileged.ShellGate.Risk): Boolean {
        val gate = io.github.mackdex.privileged.ShellGate
        val dangerous = risk == io.github.mackdex.privileged.ShellGate.Risk.DANGEROUS
        if (!dangerous && gate.isOpen()) return true
        val answer = java.util.concurrent.atomic.AtomicBoolean(false)
        val latch = java.util.concurrent.CountDownLatch(1)
        runOnUiThread {
            if (isFinishing || isDestroyed || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) { latch.countDown(); return@runOnUiThread }
            val shown = command.take(600)
            val text = getString(if (dangerous) R.string.sudo_text_danger else R.string.sudo_text, shown)
            fun finish(ok: Boolean) { if (ok && !dangerous) gate.grant(); answer.set(ok); latch.countDown() }
            askPassword(getString(if (dangerous) R.string.sudo_title_danger else R.string.sudo_title), text) { ok -> finish(ok) }
        }
        latch.await(90, java.util.concurrent.TimeUnit.SECONDS)
        return answer.get()
    }

    /** zsh, the default shell where the app carries it (arm64). */
    private fun startZsh(zsh: java.io.File, home: String): TerminalSession {
        val host = hostName()
        val zdot = io.github.mackdex.utils.ZshSetup.writeConfig(this, termUser(), host)
        val env = arrayOf(
            "HOME=$home", "ZDOTDIR=${zdot.absolutePath}", "TERM=xterm-256color", "COLORTERM=truecolor",
            "LANG=en_US.UTF-8", "PATH=/system/bin:/system/xbin:/vendor/bin", "TMPDIR=${cacheDir.absolutePath}",
            "SHELL=${zsh.absolutePath}"
        ) + startMdx()
        return TerminalSession(zsh.absolutePath, home, arrayOf("-zsh"), env, 2000, this)
    }

    /** Android's own sh, for phones that cannot run the bundled zsh. */
    private fun startSh(home: String, who: String): TerminalSession {
        val rc = java.io.File(filesDir, ".mkshrc")
        rc.writeText(
            "set -o emacs\nHISTFILE=$home/.sh_history\nHISTSIZE=2000\n" +
                "alias ll='ls -la'\nalias la='ls -A'\nalias ..='cd ..'\nalias ...='cd ../..'\n" +
                io.github.mackdex.privileged.MdxClient.MKSH
        )
        val title = "\u0001\u001b]0;$who:\$PWD\u0007\u0001"
        val prompt = title + if (mac) "$who \${PWD##*/} % " else "\$PWD \$ "
        val env = arrayOf(
            "ENV=${rc.absolutePath}", "HOME=$home", "TERM=xterm-256color", "COLORTERM=truecolor", "LANG=en_US.UTF-8",
            "PATH=/system/bin:/system/xbin:/vendor/bin", "PS1=$prompt", "TMPDIR=${cacheDir.absolutePath}"
        ) + startMdx()
        return TerminalSession("/system/bin/sh", home, arrayOf("sh"), env, 2000, this)
    }

    /** The device's own name (Settings, About), with dashes for spaces, else its model. */
    private fun hostName(): String = (android.provider.Settings.Global.getString(contentResolver, "device_name")
        ?: Build.MODEL).trim().replace(Regex("\\s+"), "-")

    private fun termUser() = PreferenceManager.getDefaultSharedPreferences(this).getString("user_name", "")
        .orEmpty().trim().substringBefore(' ').lowercase().ifEmpty { "user" }

    private fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

    private fun headerButton(label: String, onTap: () -> Unit) = TextView(this).apply {
        text = label; gravity = Gravity.CENTER; setTextColor(0xFFD7E3E8.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        background = round(0x00000000, 6); isClickable = true; setOnClickListener { onTap() }
    }

    /** Full screen, the header sits below MackDex's top bar; in a floating window it starts at the top. */
    private fun headerTop() = if (isInMultiWindowMode) dp(2) else dp(32)

    private fun fitHeader() {
        if (::header.isInitialized) header.setPadding(header.paddingLeft, headerTop(), header.paddingRight, header.paddingBottom)
    }

    // The window keeps its shell when it is maximised, restored, resized or rotated (see the
    // manifest), so the header has to follow the change itself.
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        fitHeader()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        fitHeader()
    }

    override fun onResume() {
        super.onResume()
        fitHeader()
        window.decorView.post { io.github.mackdex.utils.ServiceHealth.check(window.decorView) }
    }

    /** The header of GNOME-style terminals: new window, the title, search and the menu. */
    private fun buildHeader(): View {
        val bar = FrameLayout(this).apply {
            setBackgroundColor(if (privileged) 0xFF4A1F24.toInt() else 0xFF232B31.toInt())
            setPadding(dp(10), headerTop(), dp(10), dp(2))
        }
        bar.addView(headerButton("＋") { newWindow() }, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.START or Gravity.CENTER_VERTICAL))
        titleTv = TextView(this).apply {
            text = if (privileged) getString(R.string.mackshell_title, hostName()) else termUser() + "@" + hostName() + ":~"; setTextColor(0xFFCFE3EA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setTypeface(typeface, Typeface.BOLD); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        bar.addView(titleTv, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { marginStart = dp(100); marginEnd = dp(100) })
        val right = LinearLayout(this)
        right.addView(headerButton("⌕") { search() }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val menuBtn = headerButton("≡") { }
        menuBtn.setOnClickListener { menu(menuBtn) }
        right.addView(menuBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        bar.addView(right, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
        return bar
    }

    private fun newWindow() = startActivity(Intent(this, TerminalActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))

    private fun applyZoom(delta: Int, pct: TextView) {
        if (fontSize == 0) fontSize = dp(15)
        zoom = (zoom + delta).coerceIn(50, 300)
        view.setTextSize(dp(15) * zoom / 100); fontSize = dp(15) * zoom / 100
        pct.text = "$zoom%"
    }

    private fun search() {
        val box = EditText(this).apply { hint = getString(R.string.terminal_find_hint); isSingleLine = true; setPadding(dp(20), dp(16), dp(20), dp(8)) }
        AlertDialog.Builder(this).setTitle(R.string.terminal_find).setView(box)
            .setPositiveButton(R.string.terminal_find) { _, _ ->
                val q = box.text.toString()
                val lines = (session?.emulator?.screen?.transcriptText ?: "").lines().filter { q.isNotEmpty() && it.contains(q, true) }
                AlertDialog.Builder(this).setTitle(getString(R.string.terminal_found, lines.size))
                    .setMessage(lines.takeLast(40).joinToString("\n").ifEmpty { getString(R.string.terminal_no_match) })
                    .setPositiveButton(android.R.string.ok, null).show()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun menu(anchor: View) {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(0xFF1F272C.toInt(), 12); setPadding(dp(14), dp(14), dp(14), dp(10)) }
        val popup = PopupWindow(card, dp(240), -2, true).apply { elevation = dp(8).toFloat(); setBackgroundDrawable(round(0xFF1F272C.toInt(), 12)) }
        fun label(t: String) = TextView(this).apply { text = t; setTextColor(0xFFD7E3E8.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f); setPadding(dp(4), dp(9), dp(4), dp(9)) }
        fun item(t: String, tap: () -> Unit) = label(t).apply { isClickable = true; setOnClickListener { popup.dismiss(); tap() } }.also { card.addView(it) }
        fun rule() = card.addView(View(this).apply { setBackgroundColor(0x22FFFFFF) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(4); bottomMargin = dp(4) })
        val zoomRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val pct = label("$zoom%").apply { gravity = Gravity.CENTER }
        zoomRow.addView(headerButton("−") { applyZoom(-10, pct) }.apply { background = round(0xFF2B353B.toInt(), 8) }, LinearLayout.LayoutParams(0, dp(38), 1f))
        zoomRow.addView(pct, LinearLayout.LayoutParams(0, dp(38), 1f))
        zoomRow.addView(headerButton("＋") { applyZoom(10, pct) }.apply { background = round(0xFF2B353B.toInt(), 8) }, LinearLayout.LayoutParams(0, dp(38), 1f))
        card.addView(zoomRow); rule()
        item(getString(R.string.terminal_new_window)) { newWindow() }
        item(getString(R.string.mackshell_new)) { startActivity(Intent(this, PrivilegedTerminalActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) }
        item(getString(R.string.terminal_full_screen)) { setFull(true) }
        rule()
        val ro = CheckBox(this).apply { text = getString(R.string.terminal_read_only); isChecked = readOnly; setTextColor(0xFFD7E3E8.toInt()); setOnCheckedChangeListener { _, on -> readOnly = on } }
        card.addView(ro); rule()
        item(getString(R.string.terminal_advanced) + "  ▸") { advanced() }
        rule()
        item(getString(R.string.mackshell_log)) {
            AlertDialog.Builder(this).setTitle(R.string.mackshell_log)
                .setMessage(io.github.mackdex.privileged.ShellGate.readLog(this)).setPositiveButton(android.R.string.ok, null).show()
        }
        item(getString(R.string.terminal_prefs)) { prefs() }
        item(getString(R.string.terminal_help)) { info(R.string.terminal_help, R.string.terminal_help_text) }
        item(getString(R.string.terminal_about)) { info(R.string.terminal_about, R.string.terminal_about_text) }
        popup.showAsDropDown(anchor, -dp(200), 0)
    }

    private fun info(title: Int, body: Int) = AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton(android.R.string.ok, null).show()

    private fun advanced() {
        val names = arrayOf(R.string.terminal_copy_all, R.string.terminal_paste, R.string.terminal_clear, R.string.terminal_reset).map { getString(it) }.toTypedArray()
        AlertDialog.Builder(this).setTitle(R.string.terminal_advanced).setItems(names) { _, i ->
            when (i) {
                0 -> session?.let { onCopyTextToClipboard(it, it.emulator?.screen?.transcriptText) }
                1 -> if (!readOnly) onPasteTextFromClipboard(session)
                2 -> session?.write("clear\n")
                else -> session?.reset()
            }
        }.show()
    }

    private fun prefs() {
        val sizes = arrayOf("Small", "Medium", "Large", "Extra large")
        val pcts = intArrayOf(80, 100, 130, 170)
        AlertDialog.Builder(this).setTitle(R.string.terminal_prefs).setSingleChoiceItems(sizes, pcts.indexOfFirst { it >= zoom }.coerceAtLeast(1)) { d, i ->
            zoom = pcts[i]; view.setTextSize(dp(15) * zoom / 100); d.dismiss()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun setFull(on: Boolean) {
        header.visibility = if (on) View.GONE else View.VISIBLE
        keys.visibility = if (on) View.GONE else View.VISIBLE
        if (on) android.widget.Toast.makeText(this, R.string.terminal_full_hint, android.widget.Toast.LENGTH_LONG).show()
    }

    override fun onBackPressed() { if (header.visibility != View.VISIBLE) setFull(false) else super.onBackPressed() }

    private fun showKeyboard() =
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(view, 0)

    /** Keys a phone keyboard lacks: Esc, Tab, Ctrl, Alt, arrows and a few symbols. */
    private fun extraKeys(): View {
        val bar = LinearLayout(this).apply { setBackgroundColor(0xFF1B1B1B.toInt()); setPadding(dp(6), dp(4), dp(6), dp(4)) }
        fun key(label: String, onTap: (TextView) -> Unit) = TextView(this).apply {
            text = label; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.MONOSPACE; setPadding(dp(6), dp(8), dp(6), dp(8)); isClickable = true
            // A narrow window scrolls the row sideways instead of breaking a label over several lines.
            maxLines = 1; minWidth = dp(48)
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
        return android.widget.HorizontalScrollView(this).apply {
            isFillViewport = true; isHorizontalScrollBarEnabled = false; setBackgroundColor(0xFF1B1B1B.toInt())
            addView(bar, FrameLayout.LayoutParams(-2, -2))
        }
    }

    override fun onDestroy() { super.onDestroy(); mdx?.stop(); session?.finishIfRunning() }

    // ---------------------------------------------------------------- TerminalViewClient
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
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean = readOnly
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey(): Boolean = ctrl.also { if (it) { ctrl = false; ctrlKey.setTextColor(Color.WHITE) } }
    override fun readAltKey(): Boolean = alt.also { if (it) { alt = false; altKey.setTextColor(Color.WHITE) } }
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = readOnly
    override fun onEmulatorSet() {}

    // ---------------------------------------------------------------- TerminalSessionClient
    override fun onTextChanged(changedSession: TerminalSession) { view.onScreenUpdated() }
    override fun onTitleChanged(changedSession: TerminalSession) { changedSession.title?.let { titleTv.text = it } }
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
