package io.github.mackdex.activities

import android.content.pm.PackageManager
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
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
 * The Meetings home: what used to be the Work Mode Meetings page, now the New Tab page of Work Mode Browser. Join a
 * pasted link, start a meeting service, and see whether the camera, microphone and the screen-share helper are ready.
 * Drawn through [PageKit], so it follows the layout in use.
 */
class BrowserHome(private val activity: WorkBrowserActivity, private val kit: PageKit, private val open: (String) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val page: Pair<View, LinearLayout> = kit.page(activity.getString(R.string.meet_title), activity.getString(R.string.wbh_subtitle))
    val view: View get() = page.first
    private var note: String? = null

    init { refresh() }

    fun destroy() { scope.cancel() }

    private fun hasAv() =
        activity.checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
            activity.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun service(letter: String, color: Int, name: String, host: String, url: String): View {
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12))
            isClickable = true; setOnClickListener { open(url) }
            foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, android.graphics.drawable.ColorDrawable(Color.WHITE))
        }
        row.addView(kit.tile(letter, color, 38))
        val words = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        words.addView(kit.text(name, 15.5f, bold = true))
        words.addView(kit.text(host, 12.5f, 0xFF9A9AA0.toInt()))
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(kit.text("›", 22f, 0xFF77777C.toInt()))
        return row
    }

    fun refresh() {
        val column = page.second
        while (column.childCount > 2) column.removeViewAt(2)

        column.addView(kit.card().apply {
            addView(kit.text(activity.getString(R.string.meet_join_title), 16f, bold = true))
            addView(kit.text(activity.getString(R.string.wbh_join_sub), 13.5f, 0xFFB4B4B9.toInt()).apply { setPadding(0, kit.dp(2), 0, kit.dp(10)) })
            val field = kit.input(activity.getString(R.string.meet_link_hint))
            addView(field, LinearLayout.LayoutParams(-1, -2))
            addView(kit.buttons(
                kit.button(activity.getString(R.string.meet_join), true) {
                    val raw = field.text.toString().trim()
                    if (raw.isEmpty()) Toast.makeText(activity, R.string.meet_link_hint, Toast.LENGTH_SHORT).show() else open(raw)
                },
                kit.button(activity.getString(R.string.meet_paste)) {
                    val cm = activity.getSystemService(android.content.ClipboardManager::class.java)
                    cm.primaryClip?.getItemAt(0)?.text?.let { field.setText(it); field.setSelection(field.text.length) }
                }
            ))
        })

        column.addView(kit.heading(activity.getString(R.string.meet_services)))
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = kit.shape(kit.look.surface, kit.look.radius, kit.look.stroke); clipToOutline = true
        }
        fun divider() = View(activity).apply { setBackgroundColor(0x1FFFFFFF); layoutParams = LinearLayout.LayoutParams(-1, 1).apply { marginStart = kit.dp(66) } }
        val items = listOf(
            arrayOf("M", 0xFF1A9E5C.toInt(), activity.getString(R.string.meet_new_meet), "meet.google.com/new", "https://meet.google.com/new"),
            arrayOf("T", 0xFF6264A7.toInt(), "Microsoft Teams", "teams.microsoft.com", "https://teams.microsoft.com"),
            arrayOf("Z", 0xFF2D8CFF.toInt(), "Zoom", "app.zoom.us/wc", "https://app.zoom.us/wc"),
            arrayOf("D", 0xFF5865F2.toInt(), "Discord", "discord.com/app", "https://discord.com/app"),
            arrayOf("W", 0xFF00BCF2.toInt(), "Webex", "web.webex.com", "https://web.webex.com"),
            arrayOf("Z", 0xFFE42527.toInt(), "Zoho Meeting", "meeting.zoho.in", "https://meeting.zoho.in"),
            arrayOf("J", 0xFF1D76BA.toInt(), "Jitsi Meet", "meet.jit.si", "https://meet.jit.si")
        )
        items.forEachIndexed { i, it ->
            if (i > 0) list.addView(divider())
            list.addView(service(it[0] as String, it[1] as Int, it[2] as String, it[3] as String, it[4] as String))
        }
        column.addView(list, LinearLayout.LayoutParams(-1, -2))

        column.addView(kit.heading(activity.getString(R.string.meet_ready)))
        val av = hasAv()
        column.addView(kit.step(if (av) "✓" else "!", if (av) kit.ok else kit.warn, activity.getString(R.string.meet_av_title),
            note ?: if (av) activity.getString(R.string.wbh_av_ok) else activity.getString(R.string.wbh_av_no)).apply {
            if (!av) addView(kit.button(activity.getString(R.string.meet_allow), true) { allowCameraAndMic() })
        })
        val helper = AdbShell.isAvailable()
        column.addView(kit.step(if (helper) "✓" else "!", if (helper) kit.ok else kit.warn, activity.getString(R.string.wbh_helper_title),
            activity.getString(if (helper) R.string.wbh_helper_ok else R.string.wbh_helper_no)))
        val desk = activity.store.desktop
        column.addView(kit.step("🖥", kit.accent, activity.getString(R.string.meet_desktop_title),
            activity.getString(if (desk) R.string.wbh_desktop_on else R.string.wbh_desktop_off)))
        column.addView(kit.text(activity.getString(R.string.wbh_honest), 12.5f, 0xFF77777C.toInt()).apply { setPadding(kit.dp(6), kit.dp(16), kit.dp(6), 0) })
    }

    /** Allows MackDex (the browser) camera and microphone at the Android level, as `adb shell pm grant` does. */
    private fun allowCameraAndMic() {
        if (!AdbShell.isAvailable()) { note = activity.getString(R.string.meet_need_helper); refresh(); return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    AdbShell.run("pm grant ${activity.packageName} android.permission.CAMERA", 8_000).exitOk &&
                        AdbShell.run("pm grant ${activity.packageName} android.permission.RECORD_AUDIO", 8_000).exitOk
                } catch (_: Exception) { false }
            }
            note = if (ok) null else activity.getString(R.string.meet_av_failed, activity.getString(R.string.wb_name))
            refresh()
        }
    }
}
