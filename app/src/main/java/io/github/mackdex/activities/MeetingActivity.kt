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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        title = getString(R.string.meet_title)
        supportActionBar?.hide()
        kit = PageKit(this)
        val (view, col) = kit.page(getString(R.string.meet_title), getString(R.string.meet_subtitle))
        column = col
        setContentView(view)
        render()
    }

    override fun onResume() { super.onResume(); render() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun defaultBrowser(): String? {
        val r = packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName?.takeIf { it != "android" }
    }

    private fun browserLabel(pkg: String?) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg!!, 0)).toString()
    } catch (_: Exception) { getString(R.string.meet_the_browser) }

    private fun hasAv(pkg: String) =
        packageManager.checkPermission(android.Manifest.permission.CAMERA, pkg) == PackageManager.PERMISSION_GRANTED &&
            packageManager.checkPermission(android.Manifest.permission.RECORD_AUDIO, pkg) == PackageManager.PERMISSION_GRANTED

    /**
     * Opens [url] in the default browser only. A plain "view" intent lets Android hand a meeting link to the installed Meet,
     * Teams, Zoom or Discord app (app links), so the intent is aimed at the browser's package.
     */
    private fun open(url: String) {
        val pkg = defaultBrowser()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (pkg != null) intent.setPackage(pkg)
            startActivity(intent)
        } catch (_: Exception) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (_: Exception) { Toast.makeText(this, R.string.meet_no_browser, Toast.LENGTH_LONG).show() }
        }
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

    private fun render() {
        if (!::kit.isInitialized) return
        // Keep the title (and subtitle) the page was started with; rebuild the rest.
        while (column.childCount > 2) column.removeViewAt(2)
        val pkg = defaultBrowser()
        val name = browserLabel(pkg)

        column.addView(kit.card().apply {
            addView(kit.text(getString(R.string.meet_join_title), 16f, bold = true))
            addView(kit.text(getString(R.string.meet_join_sub, name), 13.5f, 0xFFB4B4B9.toInt()).apply { setPadding(0, kit.dp(2), 0, kit.dp(10)) })
            val field = kit.input(getString(R.string.meet_link_hint))
            addView(field, LinearLayout.LayoutParams(-1, -2))
            addView(kit.buttons(
                kit.button(getString(R.string.meet_join), true) {
                    val raw = field.text.toString().trim()
                    if (raw.isEmpty()) Toast.makeText(this@MeetingActivity, R.string.meet_link_hint, Toast.LENGTH_SHORT).show()
                    else open(if (raw.startsWith("http")) raw else "https://$raw")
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
        column.addView(kit.step("🖥", kit.accent, getString(R.string.meet_desktop_title), getString(R.string.meet_desktop_text)))
        column.addView(kit.step("⎘", kit.accent, getString(R.string.meet_share_title), getString(R.string.meet_share_text)))
        column.addView(kit.step("?", kit.accent, getString(R.string.meet_trouble_title), getString(R.string.meet_trouble_text)))
        column.addView(kit.text(getString(R.string.meet_honest), 12.5f, 0xFF77777C.toInt()).apply { setPadding(kit.dp(6), kit.dp(16), kit.dp(6), 0) })
    }

    /** Allows the default browser camera and microphone at the Android level (what `adb shell pm grant` does). */
    private fun allowCameraAndMic(pkg: String?) {
        if (pkg == null) { note = getString(R.string.meet_no_browser); render(); return }
        if (!AdbShell.isAvailable()) { note = getString(R.string.meet_need_helper); render(); return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    AdbShell.run("pm grant $pkg android.permission.CAMERA", 8_000).exitOk &&
                        AdbShell.run("pm grant $pkg android.permission.RECORD_AUDIO", 8_000).exitOk
                } catch (_: Exception) { false }
            }
            note = if (ok) null else getString(R.string.meet_av_failed, browserLabel(pkg))
            render()
        }
    }
}
