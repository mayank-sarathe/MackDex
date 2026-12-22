package io.github.mackdex.activities

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import io.github.mackdex.R
import io.github.mackdex.privileged.AdbShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Meetings in the browser. Opens Google Meet, Teams, Zoom or Discord on the web (or a pasted meeting link) in the
 * default browser, and gets the browser ready: camera and microphone allowed at the Android level, and the short
 * steps for Desktop site and screen sharing. The browser reports itself as it is; nothing is hidden or changed.
 */
class MeetingActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var status: TextView
    private lateinit var link: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        title = getString(R.string.meet_title)
        val bar = TypedValue().also { theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, it, true) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), TypedValue.complexToDimensionPixelSize(bar.data, resources.displayMetrics) + dp(24), dp(20), dp(28))
        }
        fun text(s: String, sp: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
            text = s; textSize = sp; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        column.addView(text(getString(R.string.meet_title), 26f, bold = true))
        column.addView(text(getString(R.string.meet_intro), 14f, 0xFFC4C4C8.toInt()).apply { setPadding(0, dp(6), 0, dp(14)) })

        link = EditText(this).apply {
            hint = getString(R.string.meet_link_hint); setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(0xFF8A8A90.toInt())
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply { setColor(0xFF2A2A2E.toInt()); cornerRadius = dp(10).toFloat() }
        }
        column.addView(link, LinearLayout.LayoutParams(-1, -2))
        column.addView(button(getString(R.string.meet_open_link), true) {
            val raw = link.text.toString().trim()
            if (raw.isEmpty()) Toast.makeText(this, R.string.meet_link_hint, Toast.LENGTH_SHORT).show()
            else open(if (raw.startsWith("http")) raw else "https://$raw")
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        column.addView(text(getString(R.string.meet_start_new), 12f, 0xFF9A9AA0.toInt(), true).apply { setPadding(dp(4), dp(20), 0, dp(6)) })
        val row = LinearLayout(this)
        listOf(
            "Google Meet" to "https://meet.google.com/landing", "Teams" to "https://teams.microsoft.com",
            "Zoom" to "https://app.zoom.us/wc", "Discord" to "https://discord.com/app",
        ).forEach { (n, u) -> row.addView(button(n, false) { open(u) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }) }
        column.addView(row)

        column.addView(text(getString(R.string.meet_prepare), 12f, 0xFF9A9AA0.toInt(), true).apply { setPadding(dp(4), dp(22), 0, dp(6)) })
        column.addView(button(getString(R.string.meet_allow_av), false) { allowCameraAndMic() }, LinearLayout.LayoutParams(-1, -2))
        status = text("", 13f, 0xFF9CCC65.toInt()).apply { setPadding(dp(4), dp(8), dp(4), 0) }
        column.addView(status)
        column.addView(text(getString(R.string.meet_tips), 13.5f, 0xFFC4C4C8.toInt()).apply { setPadding(dp(4), dp(18), dp(4), 0) })

        val holder = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        holder.addView(column, LinearLayout.LayoutParams(minOf(dp(640), resources.displayMetrics.widthPixels), -2))
        setContentView(ScrollView(this).apply { addView(holder) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = MaterialButton(this).apply {
        text = label; isAllCaps = false; setOnClickListener { onClick() }
        if (!filled) { setBackgroundColor(0xFF2A2A2E.toInt()); setTextColor(Color.WHITE) }
    }

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { Toast.makeText(this, R.string.meet_no_browser, Toast.LENGTH_LONG).show() }
    }

    private fun defaultBrowser(): String? {
        val r = packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName?.takeIf { it != "android" }
    }

    /** Grants the default browser camera and microphone access at the Android level (what `adb shell pm grant` does). */
    private fun allowCameraAndMic() {
        val pkg = defaultBrowser()
        if (pkg == null) { status.setTextColor(0xFFFF8A80.toInt()); status.text = getString(R.string.meet_no_browser); return }
        if (!AdbShell.isAvailable()) {
            status.setTextColor(0xFFFF8A80.toInt()); status.text = getString(R.string.meet_need_helper); return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    AdbShell.run("pm grant $pkg android.permission.CAMERA", 8_000).exitOk &&
                        AdbShell.run("pm grant $pkg android.permission.RECORD_AUDIO", 8_000).exitOk
                } catch (_: Exception) { false }
            }
            status.setTextColor(if (ok) 0xFF9CCC65.toInt() else 0xFFFF8A80.toInt())
            status.text = if (ok) getString(R.string.meet_av_done, pkg) else getString(R.string.meet_av_failed, pkg)
        }
    }
}
