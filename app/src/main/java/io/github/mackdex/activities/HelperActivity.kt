package io.github.mackdex.activities

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.mackdex.R
import io.github.mackdex.engine.Engine
import io.github.mackdex.engine.SelfCheck
import io.github.mackdex.privileged.AdbShell
import io.github.mackdex.privileged.PairingReceiver
import io.github.mackdex.privileged.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The MackDex Helper page: whether the helper is running, and the two ways to start it (Wireless
 * debugging on the device itself, or two commands from a computer). MackDex's own helper does what
 * Shizuku does for other apps, so no other app is needed.
 */
class HelperActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var poll: kotlinx.coroutines.Job? = null
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private lateinit var statusIcon: TextView
    private var starting = false

    private fun versionName(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        title = getString(R.string.helper_title)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // The action bar can sit over the content in the desktop themes: leave room for it.
            val bar = android.util.TypedValue().also { theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, it, true) }
            setPadding(dp(20), android.util.TypedValue.complexToDimensionPixelSize(bar.data, resources.displayMetrics) + dp(12), dp(20), dp(28))
        }
        column.addView(statusCard())
        column.addView(wirelessCard())
        column.addView(computerCard())
        // Centred column so it reads well on a wide tablet screen as well as on a phone.
        val holder = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        holder.addView(column, LinearLayout.LayoutParams(minOf(dp(640), resources.displayMetrics.widthPixels), LinearLayout.LayoutParams.WRAP_CONTENT))
        setContentView(ScrollView(this).apply { addView(holder) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }

    override fun onResume() {
        super.onResume()
        poll = scope.launch {
            while (isActive) {
                val running = withContext(Dispatchers.IO) { Engine.isRunning() }
                val shell = withContext(Dispatchers.IO) { AdbShell.isAvailable() }
                showStatus(running, shell)
                delay(2_000)
            }
        }
    }

    override fun onPause() { poll?.cancel(); super.onPause() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(18))
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(MaterialColors.getColor(this@HelperActivity, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.rgb(40, 40, 44)))
        }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
    }

    private fun label(text: Int, size: Float, bold: Boolean = false, alpha: Float = 1f) = TextView(this).apply {
        setText(text); textSize = size; this.alpha = alpha
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun button(text: Int, onClick: () -> Unit) = MaterialButton(this).apply {
        setText(text)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
    }

    private fun statusCard(): View {
        val card = card()
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        statusIcon = TextView(this).apply { textSize = 28f; setPadding(0, 0, dp(16), 0) }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        statusTitle = TextView(this).apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD }
        statusDetail = TextView(this).apply { textSize = 14f; alpha = 0.75f }
        texts.addView(statusTitle); texts.addView(statusDetail)
        row.addView(statusIcon); row.addView(texts)
        card.addView(row)
        card.addView(button(R.string.helper_check) { runCheck() })
        return card
    }

    private fun wirelessCard(): View {
        val card = card()
        card.addView(label(R.string.helper_wireless_title, 18f, bold = true))
        card.addView(label(R.string.helper_wireless_text, 14f, alpha = 0.8f))
        card.addView(button(R.string.helper_guide) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/mayank-sarathe/MackDex/blob/main/docs/INSTALL.md#5-advanced-access-recommended")))
        })
        card.addView(button(R.string.helper_pairing) { startPairing() })
        card.addView(button(R.string.helper_start) { startHelper() })
        return card
    }

    private fun computerCard(): View {
        val card = card()
        card.addView(label(R.string.helper_computer_title, 18f, bold = true))
        card.addView(label(R.string.helper_computer_text, 14f, alpha = 0.8f))
        card.addView(button(R.string.helper_view_command) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.helper_view_command)
                .setMessage(computerCommands())
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.helper_copy) { _, _ ->
                    val cm = getSystemService(android.content.ClipboardManager::class.java)
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("adb", computerCommands()))
                }
                .show().also { d -> d.findViewById<TextView>(android.R.id.message)?.apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) } }
        })
        return card
    }

    /** What to run once from a computer. `tcpip` lets MackDex reach the debug daemon without Wireless debugging. */
    private fun computerCommands() =
        "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS\n" +
            "adb shell settings put global enable_freeform_support 1\n" +
            "adb tcpip 5555"

    private fun showStatus(running: Boolean, shell: Boolean) {
        if (running) {
            statusIcon.text = "✓"
            statusTitle.setText(R.string.helper_running)
            statusDetail.text = getString(R.string.helper_running_detail, versionName(), if (AdbShell.viaWirelessDebugging) getString(R.string.helper_wireless) else getString(R.string.helper_tcp))
        } else {
            statusIcon.text = "!"
            statusTitle.setText(R.string.helper_not_running)
            statusDetail.setText(if (shell) R.string.helper_paired_not_started else R.string.helper_not_paired)
        }
    }

    /** The notification route: Android closes the Settings pairing dialog the moment MackDex comes to the front. */
    private fun startPairing() {
        // Before Android 13 there is no runtime permission to ask for; notifications are simply on or off per app.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        } else if (!getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
            showNotificationsOff()
        } else {
            PairingReceiver.showPrompt(this)
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }
    }

    /** The code box is a notification, so the app's notifications must be on (this is not "Notification access"). */
    private fun showNotificationsOff() {
        MaterialAlertDialogBuilder(this).setMessage(R.string.pair_notifications_denied)
            .setPositiveButton(R.string.open_notification_settings) { _, _ ->
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) startPairing()
        else showNotificationsOff()
    }

    /** Starts the helper and shows what happens, like Shizuku's starter window. */
    private fun startHelper() {
        if (starting) return
        starting = true
        val log = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 13f; setPadding(dp(24), dp(8), dp(24), dp(8)) }
        val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.helper_starter).setView(ScrollView(this).apply { addView(log) }).setCancelable(false).create()
        dialog.show()
        fun line(s: String) = scope.launch { log.append(s + "\n") }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                line("Starting with Wireless debugging...")
                if (Engine.isRunning()) { line("info: the helper is already running"); return@withContext true }
                line("info: connecting to the debug daemon")
                val shell = AdbShell.connectNow(this@HelperActivity)
                if (!shell) { line("error: no shell access; pair first (Pairing)"); return@withContext false }
                line("info: starting the helper")
                val started = Engine.ensureStarted(this@HelperActivity)
                if (started) { line("info: granting the remaining permissions"); runCatching { kotlinx.coroutines.runBlocking { ShizukuManager.grantAll(this@HelperActivity) } } }
                line(if (started) "info: helper started" else "error: the helper did not start; see /data/local/tmp/mackdex_engine.log")
                started
            }
            if (ok) { log.append("\nThis window will be closed in 3 seconds\n"); delay(3_000); dialog.dismiss() }
            else dialog.setCancelable(true)
            starting = false
        }
    }

    private fun runCheck() {
        scope.launch {
            val items = withContext(Dispatchers.IO) { SelfCheck.run(this@HelperActivity) }
            MaterialAlertDialogBuilder(this@HelperActivity)
                .setTitle(R.string.helper_check)
                .setMessage(items.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + it.name + " — " + it.detail })
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }
}
