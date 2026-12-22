package io.github.mackdex.activities

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import io.github.mackdex.R
import io.github.mackdex.desktop.PageKit
import io.github.mackdex.privileged.AdbShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Meetings in the browser, drawn like the rest of the shell. Join a pasted link or start Google Meet, Teams, Zoom or
 * Discord on the web, and get the browser ready (camera and microphone). The browser reports itself as it is;
 * nothing is hidden or changed.
 */
class MeetingActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var kit: PageKit
    private lateinit var column: LinearLayout
    private var note: String? = null
    /** A meeting link another app sent here, waiting for the user's choice. */
    private var incoming: Uri? = null
    private var problem: String? = null
    private var pageView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        title = getString(R.string.meet_title)
        supportActionBar?.hide()
        kit = PageKit(this)
        val (view, col) = kit.page(getString(R.string.meet_title), getString(R.string.meet_subtitle))
        column = col
        pageView = view
        setContentView(view)
        incoming = savedInstanceState?.getString("incoming")?.let { Uri.parse(it) }
        takeIncoming(intent)
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeIncoming(intent)
        render()
        if (incoming != null) pageView?.post { pageView?.scrollTo(0, 0); (pageView as? android.widget.ScrollView)?.smoothScrollTo(0, 0) }
    }

    /** Only meeting links are accepted from other apps; anything else is refused politely, never opened. */
    private fun takeIncoming(i: Intent?) {
        // Anything that is not a new link (the window being resized or relaunched) leaves a waiting link alone.
        if (i?.action != Intent.ACTION_VIEW) return
        incoming = null
        val uri = i.data
        if (uri == null || !isMeetingLink(uri)) {
            Toast.makeText(this, if (uri == null) R.string.meet_bad_link else R.string.meet_blocked_link, Toast.LENGTH_LONG).show()
            i.action = null; i.data = null
            return
        }
        if (getSharedPreferences("meet", MODE_PRIVATE).getBoolean("open_direct", false) && defaultBrowser() != null) {
            i.action = null; i.data = null
            open(uri.toString()); finish(); return
        }
        incoming = uri
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        incoming?.let { outState.putString("incoming", it.toString()) }
    }

    override fun onResume() { super.onResume(); render() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun defaultBrowser(): String? = MeetBrowsers.effective(this)

    private fun browserLabel(pkg: String?) = MeetBrowsers.label(this, pkg)

    private val builtIn get() = MeetBrowsers.BUILT_IN

    /** "Open with" row and the remember box, shared by the page and the incoming-link sheet. */
    private fun browserPicker(pkg: String?, into: LinearLayout) {
        val choices = MeetBrowsers.installed(this).map { it.label to it.pkg }
        into.addView(kit.selector(getString(R.string.meet_open_with), browserLabel(pkg), choices) { MeetBrowsers.pick(this, it); render() })
        into.addView(android.widget.CheckBox(this).apply {
            text = getString(R.string.meet_remember); setTextColor(0xFFB4B4B9.toInt()); textSize = 13f
            isChecked = MeetBrowsers.remember(this@MeetingActivity)
            setOnCheckedChangeListener { _, on -> MeetBrowsers.setRemember(this@MeetingActivity, on, defaultBrowser()) }
            setPadding(kit.dp(2), kit.dp(6), 0, 0)
        })
    }

    /** The built-in browser is MackDex itself, so its camera and microphone are MackDex's own. */
    private fun realPkg(pkg: String) = if (pkg == builtIn) packageName else pkg

    private fun hasAv(pkg: String) =
        packageManager.checkPermission(android.Manifest.permission.CAMERA, realPkg(pkg)) == PackageManager.PERMISSION_GRANTED &&
            packageManager.checkPermission(android.Manifest.permission.RECORD_AUDIO, realPkg(pkg)) == PackageManager.PERMISSION_GRANTED

    private fun isMeetingLink(uri: Uri): Boolean {
        if (uri.scheme != "https" && uri.scheme != "http") return false
        val h = uri.host?.lowercase() ?: return false
        val path = uri.path ?: ""
        fun on(d: String) = h == d || h.endsWith(".$d")
        return h == "meet.google.com" || h == "teams.microsoft.com" || h == "teams.live.com" || on("zoom.us") ||
            h == "discord.gg" || (h == "discord.com" && path.startsWith("/channels")) ||
            h == "meeting.zoho.com" || h == "meeting.zoho.in" || (on("zoho.com") && path.startsWith("/meeting")) ||
            on("webex.com") || h == "meet.jit.si" || h == "app.gotomeeting.com" || h == "global.gotomeeting.com" ||
            on("whereby.com") || on("bluejeans.com") || (h == "app.slack.com" && path.startsWith("/huddle"))
    }

    /** Turns what was typed into an address, or null when it cannot be one. A missing https:// is added. */
    private fun normalise(raw: String): Uri? {
        val t = raw.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val u = try { Uri.parse(if (t.contains("://")) t else "https://$t") } catch (_: Exception) { return null }
        val host = u.host ?: return null
        return if ((u.scheme == "https" || u.scheme == "http") && host.contains('.')) u else null
    }

    /**
     * Opens [url] in the default browser only. A plain "view" intent lets Android hand a meeting link to the installed Meet,
     * Teams, Zoom or Discord app (app links), so the intent is aimed at the browser's package. FLAG_ACTIVITY_REQUIRE_NON_BROWSER
     * is deliberately not used: it does the opposite (it refuses browsers). If there is no browser, a card says so instead
     * of falling back to a native app.
     */
    private fun open(url: String): Boolean {
        val uri = normalise(url)
        if (uri == null) { Toast.makeText(this, R.string.meet_bad_link, Toast.LENGTH_SHORT).show(); return false }
        val pkg = defaultBrowser()
        if (pkg == null) { problem = getString(R.string.meet_no_browser_card); render(); return false }
        val intent = if (pkg == builtIn) Intent(this, WorkBrowserActivity::class.java).setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        else Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setPackage(pkg)
        return try { startActivity(intent); problem = null; true }
        catch (_: Exception) { problem = getString(R.string.meet_no_browser_card); render(); false }
    }

    /** One line of a list: a coloured tile, a name, the address in grey. Tapping opens it. */
    private fun service(letter: String, color: Int, name: String, host: String, url: String): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12))
            isClickable = true; setOnClickListener { open(url) }
            foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, android.graphics.drawable.ColorDrawable(Color.WHITE))
        }
        row.addView(kit.tile(letter, color, 38))
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(kit.text(name, 15.5f, bold = true))
        words.addView(kit.text(host, 12.5f, 0xFF9A9AA0.toInt()))
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(kit.text("›", 22f, 0xFF77777C.toInt()))
        return row
    }

    /** What the last Desktop-site check found: null = not checked, true = laptop-style requests, false = phone-style. */
    private var desktopSite: Boolean? = null
    private var checking = false

    /**
     * Asks the browser how it presents itself. A one-shot server on the loopback address (this device only) answers a
     * single request from the browser and looks at the User-Agent it sent: no "Android"/"Mobile" means Desktop site is on.
     * It only reads; nothing about the browser is changed, and nothing leaves the device.
     */
    private fun checkDesktopSite() {
        val pkg = defaultBrowser() ?: run { problem = getString(R.string.meet_no_browser_card); render(); return }
        if (pkg == builtIn) { desktopSite = io.github.mackdex.activities.WorkBrowserActivity.desktopOn(this); render(); return }
        checking = true; render()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
                        server.soTimeout = 20_000
                        val port = server.localPort
                        withContext(Dispatchers.Main) {
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:$port/")).addCategory(Intent.CATEGORY_BROWSABLE)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setPackage(pkg))
                            } catch (_: Exception) { }
                        }
                        // A browser may probe the address first; answer until one real page request has been seen.
                        var verdict: Boolean? = null
                        val end = System.currentTimeMillis() + 20_000
                        while (verdict == null && System.currentTimeMillis() < end) {
                            val c = try { server.accept() } catch (_: Exception) { break }
                            c.use {
                                val ua = it.getInputStream().bufferedReader().readLines2()
                                    .firstOrNull { l -> l.startsWith("User-Agent:", true) } ?: ""
                                if (ua.isNotEmpty()) verdict = !(ua.contains("Android", true) || ua.contains("Mobile", true))
                                val body = "<html><head><meta name=viewport content='width=device-width'></head><body style='font-family:sans-serif;padding:24px'>" +
                                    "<h2>Work Mode check</h2><p>${if (verdict == true) "Desktop site is ON." else "Desktop site is OFF."}</p><p>You can close this tab and go back to Work Mode Meetings.</p></body></html>"
                                it.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nConnection: close\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body").toByteArray())
                            }
                        }
                        verdict
                    }
                } catch (_: Exception) { null }
            }
            checking = false; desktopSite = result; render()
            // Bring the page back so the answer is seen.
            try { startActivity(Intent(this@MeetingActivity, MeetingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } catch (_: Exception) {}
        }
    }

    /** Reads the header lines of a request (up to the blank line). */
    private fun java.io.BufferedReader.readLines2(): List<String> {
        val out = ArrayList<String>()
        while (out.size < 60) { val l = readLine() ?: break; if (l.isEmpty()) break; out.add(l) }
        return out
    }

    private fun render() {
        if (!::kit.isInitialized) return
        // Keep the title (and subtitle) the page was started with; rebuild the rest.
        while (column.childCount > 2) column.removeViewAt(2)
        val pkg = defaultBrowser()
        val name = browserLabel(pkg)

        problem?.let { column.addView(kit.step("!", kit.warn, getString(R.string.meet_title), it)) }
        incoming?.let { uri ->
            column.addView(kit.card().apply {
                addView(kit.text(getString(R.string.meet_incoming_title), 17f, bold = true))
                addView(kit.text(getString(R.string.meet_incoming_sub, getString(R.string.meet_another_app), name), 13.5f, 0xFFB4B4B9.toInt()).apply { setPadding(0, kit.dp(4), 0, kit.dp(8)) })
                addView(kit.text(uri.host + (uri.path ?: ""), 14f, kit.accent, bold = true).apply { setPadding(0, 0, 0, kit.dp(4)) })
                browserPicker(pkg, this)
                addView(kit.buttons(
                    kit.button(getString(R.string.meet_open_work), true) {
                        if (open(uri.toString())) { intent.action = null; intent.data = null; incoming = null; finish() }
                    },
                    kit.button(getString(R.string.meet_cancel)) { intent.action = null; intent.data = null; incoming = null; finish() }
                ))
            })
        }

        column.addView(kit.card().apply {
            addView(kit.text(getString(R.string.meet_join_title), 16f, bold = true))
            addView(kit.text(getString(R.string.meet_join_sub, name), 13.5f, 0xFFB4B4B9.toInt()).apply { setPadding(0, kit.dp(2), 0, kit.dp(10)) })
            val field = kit.input(getString(R.string.meet_link_hint))
            addView(field, LinearLayout.LayoutParams(-1, -2))
            if (incoming == null) browserPicker(pkg, this)
            addView(kit.buttons(
                kit.button(getString(R.string.meet_join), true) {
                    val raw = field.text.toString().trim()
                    if (raw.isEmpty()) Toast.makeText(this@MeetingActivity, R.string.meet_link_hint, Toast.LENGTH_SHORT).show()
                    else open(raw)
                },
                kit.button(getString(R.string.meet_paste)) {
                    val cm = getSystemService(android.content.ClipboardManager::class.java)
                    cm.primaryClip?.getItemAt(0)?.text?.let { field.setText(it); field.setSelection(field.text.length) }
                }
            ))
        })

        column.addView(kit.heading(getString(R.string.meet_services)))
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = kit.shape(kit.look.surface, kit.look.radius, kit.look.stroke); clipToOutline = true
        }
        fun divider() = View(this).apply { setBackgroundColor(0x1FFFFFFF); layoutParams = LinearLayout.LayoutParams(-1, 1).apply { marginStart = kit.dp(66) } }
        list.addView(service("M", 0xFF1A9E5C.toInt(), getString(R.string.meet_new_meet), "meet.google.com/new", "https://meet.google.com/new"))
        list.addView(divider())
        list.addView(service("T", 0xFF6264A7.toInt(), "Microsoft Teams", "teams.microsoft.com", "https://teams.microsoft.com"))
        list.addView(divider())
        list.addView(service("Z", 0xFF2D8CFF.toInt(), "Zoom", "app.zoom.us/wc", "https://app.zoom.us/wc"))
        list.addView(divider())
        list.addView(service("D", 0xFF5865F2.toInt(), "Discord", "discord.com/app", "https://discord.com/app"))
        column.addView(list, LinearLayout.LayoutParams(-1, -2))

        column.addView(kit.heading(getString(R.string.meet_ready)))
        val av = pkg != null && hasAv(pkg)
        column.addView(kit.step(if (av) "✓" else "!", if (av) kit.ok else kit.warn, getString(R.string.meet_av_title),
            note ?: if (av) getString(R.string.meet_av_ok, name) else getString(R.string.meet_av_no, name)).apply {
            if (!av) addView(kit.button(getString(R.string.meet_allow), true) { allowCameraAndMic(pkg) })
        })
        val ds = desktopSite
        column.addView(kit.step(if (ds == true) "✓" else if (ds == false) "!" else "🖥", if (ds == true) kit.ok else if (ds == false) kit.warn else kit.accent,
            getString(R.string.meet_desktop_title),
            when { checking -> getString(R.string.meet_check_running); ds == true -> getString(R.string.meet_check_on, name); ds == false -> getString(R.string.meet_check_off, name); else -> getString(R.string.meet_desktop_text) }).apply {
            if (!checking) addView(kit.button(getString(R.string.meet_check_button), ds != true) { checkDesktopSite() })
        })
        column.addView(kit.step("⎘", kit.accent, getString(R.string.meet_share_title), getString(R.string.meet_share_text)))
        column.addView(kit.step("?", kit.accent, getString(R.string.meet_trouble_title), getString(R.string.meet_trouble_text)))
        column.addView(android.widget.CheckBox(this).apply {
            text = getString(R.string.meet_direct_title); setTextColor(0xFFB4B4B9.toInt()); textSize = 13.5f
            isChecked = getSharedPreferences("meet", MODE_PRIVATE).getBoolean("open_direct", false)
            setOnCheckedChangeListener { _, on -> getSharedPreferences("meet", MODE_PRIVATE).edit().putBoolean("open_direct", on).apply() }
            setPadding(kit.dp(6), kit.dp(14), kit.dp(6), 0)
        })
        column.addView(kit.text(getString(R.string.meet_direct_text), 12f, 0xFF77777C.toInt()).apply { setPadding(kit.dp(6), 0, kit.dp(6), 0) })
        column.addView(kit.text(getString(R.string.meet_honest), 12.5f, 0xFF77777C.toInt()).apply { setPadding(kit.dp(6), kit.dp(16), kit.dp(6), 0) })
    }

    /** Allows the default browser camera and microphone at the Android level (what `adb shell pm grant` does). */
    private fun allowCameraAndMic(pkg: String?) {
        if (pkg == null) { note = getString(R.string.meet_no_browser); render(); return }
        if (!AdbShell.isAvailable()) { note = getString(R.string.meet_need_helper); render(); return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    AdbShell.run("pm grant ${realPkg(pkg)} android.permission.CAMERA", 8_000).exitOk &&
                        AdbShell.run("pm grant ${realPkg(pkg)} android.permission.RECORD_AUDIO", 8_000).exitOk
                } catch (_: Exception) { false }
            }
            note = if (ok) null else getString(R.string.meet_av_failed, browserLabel(pkg))
            render()
        }
    }
}
