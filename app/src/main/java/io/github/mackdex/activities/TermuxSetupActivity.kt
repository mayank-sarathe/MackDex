package io.github.mackdex.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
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
import io.github.mackdex.privileged.AdbShell
import io.github.mackdex.termux.TermuxBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Termux setup, one step per card with its state: Termux installed, MackDex allowed to run commands in it
 * (granted through MackDex's own shell access), Termux set to accept other apps, and a test run.
 */
class TermuxSetupActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var column: LinearLayout
    private var testResult: String? = null
    private var extResult: String? = null
    private var poll: kotlinx.coroutines.Job? = null
    private var lastKey = ""
    private var testing = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        title = getString(R.string.termux_title)
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val bar = android.util.TypedValue().also { theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, it, true) }
            setPadding(dp(20), android.util.TypedValue.complexToDimensionPixelSize(bar.data, resources.displayMetrics) + dp(28), dp(20), dp(28))
        }
        val holder = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        holder.addView(column, LinearLayout.LayoutParams(minOf(dp(640), resources.displayMetrics.widthPixels), LinearLayout.LayoutParams.WRAP_CONTENT))
        setContentView(ScrollView(this).apply { addView(holder) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        render()
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
    private var autoTested = false
    override fun onResume() {
        super.onResume(); render()
        // Open the page on a working set-up and it should say so: one quiet check, once, if everything else is in place.
        if (!autoTested) {
            autoTested = true
            scope.launch {
                val r = withContext(Dispatchers.IO) { if (TermuxBridge.isInstalled(applicationContext) && TermuxBridge.hasPermission(applicationContext)) TermuxBridge.probe(applicationContext) else null }
                if (r != null && r.ok && testResult == null) { testResult = "✓ " + r.message; render() }
            }
        }
        // The helper connects a moment after MackDex starts, and the permission can change outside this page.
        poll = scope.launch {
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                kotlinx.coroutines.delay(2_000)
                val key = withContext(Dispatchers.IO) { "${AdbShell.isAvailable()}|${TermuxBridge.hasPermission(applicationContext)}|${TermuxBridge.isInstalled(applicationContext)}" }
                if (key != lastKey && !testing) render()
            }
        }
    }
    override fun onPause() { poll?.cancel(); super.onPause() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(16), dp(20), dp(16))
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(MaterialColors.getColor(this@TermuxSetupActivity, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.rgb(40, 40, 44)))
        }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
    }

    private fun text(t: CharSequence, size: Float, bold: Boolean = false, alpha: Float = 1f) = TextView(this).apply {
        text = t; textSize = size; this.alpha = alpha
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun button(t: Int, onClick: () -> Unit) = MaterialButton(this).apply {
        setText(t); setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
    }

    private fun step(title: Int, ok: Boolean?, detail: String): LinearLayout = card().apply {
        val head = LinearLayout(this@TermuxSetupActivity).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this@TermuxSetupActivity).apply { text = when (ok) { true -> "✓"; false -> "!"; null -> "?" }; textSize = 22f; setPadding(0, 0, dp(14), 0) })
        head.addView(text(getString(title), 17f, bold = true))
        addView(head)
        addView(text(detail, 14f, alpha = 0.8f))
    }

    /** Rebuilds the page from the current state; every change calls this again. */
    private fun render() {
        if (!::column.isInitialized) return
        column.removeAllViews()
        column.addView(text(getString(R.string.termux_intro), 14f, alpha = 0.85f))
        val installed = TermuxBridge.isInstalled(this)
        val perm = TermuxBridge.hasPermission(this)
        val helperUp = AdbShell.isAvailable()
        lastKey = "$helperUp|$perm|$installed"

        column.addView(step(R.string.termux_step_install, installed,
            if (installed) getString(R.string.termux_ok_installed, TermuxBridge.version(this) ?: "?") else getString(R.string.termux_no_installed)).apply {
            if (installed) addView(button(R.string.termux_open) { packageManager.getLaunchIntentForPackage(TermuxBridge.PKG)?.let { startActivity(it) } })
            else addView(button(R.string.termux_get) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/termux/termux-app/releases"))) })
        })

        if (installed) {
            val allOn = perm && testResult?.startsWith("✓") == true
            column.addView(card().apply {
                addView(text(getString(R.string.termux_quick_title), 17f, bold = true))
                addView(text(getString(R.string.termux_quick_info), 14f, alpha = 0.8f))
                val row = LinearLayout(this@TermuxSetupActivity).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(button(R.string.termux_quick_setup) { setUpAll() })
                if (perm) {
                    row.addView(button(R.string.termux_session_open) { startActivity(Intent(this@TermuxSetupActivity, TermuxTerminalActivity::class.java)) }.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8) })
                    row.addView(button(R.string.termux_remove) { removeAccess() }.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(8) })
                }
                addView(row)
            })
            val helper = helperUp
            column.addView(step(R.string.termux_step_perm, perm,
                if (perm) getString(R.string.termux_perm_ok) else getString(if (helper) R.string.termux_perm_no else R.string.termux_perm_no_helper)).apply {
                if (!perm && helper) addView(button(R.string.termux_allow) {
                    scope.launch { withContext(Dispatchers.IO) { TermuxBridge.grantPermission(applicationContext) }; render() }
                })
                if (!perm && !helper) addView(button(R.string.termux_open_helper) { startActivity(Intent(this@TermuxSetupActivity, HelperActivity::class.java)) })
            })

            column.addView(step(R.string.termux_step_ext, if (testResult?.startsWith("✓") == true) true else null, getString(R.string.termux_ext_info) + (extResult?.let { "\n\n$it" } ?: "")).apply {
                addView(button(R.string.termux_ext_turn_on) { turnOnExternal() })
            })

            column.addView(step(R.string.termux_step_test, testResult?.let { it.startsWith("✓") },
                if (testing) getString(R.string.termux_testing) else testResult ?: "").apply {
                addView(button(R.string.termux_test) { runTest() })
            })
        }
        column.addView(text(getString(R.string.termux_howto), 13f, alpha = 0.7f).apply { setPadding(dp(4), dp(16), dp(4), 0) })
    }

    /** One button: allow, switch on, test. Each step is skipped when it is already done or cannot be done from here. */
    private fun setUpAll() {
        if (testing) return
        testing = true; testResult = null; render()
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                if (!TermuxBridge.hasPermission(applicationContext)) TermuxBridge.grantPermission(applicationContext)
                if (TermuxBridge.hasPermission(applicationContext)) TermuxBridge.enableExternalApps()
                TermuxBridge.probe(applicationContext)
            }
            testing = false
            testResult = (if (r.ok) "✓ " else "") + r.message
            render()
        }
    }

    private fun removeAccess() {
        MaterialAlertDialogBuilder(this).setTitle(R.string.termux_remove).setMessage(R.string.termux_remove_msg)
            .setPositiveButton(R.string.termux_remove) { _, _ ->
                scope.launch {
                    val off = withContext(Dispatchers.IO) { io.github.mackdex.termux.BridgeServer.disable(applicationContext); TermuxBridge.disableExternalApps() }
                    extResult = getString(if (off) R.string.termux_ext_removed else R.string.termux_ext_remove_manual)
                    testResult = null
                    io.github.mackdex.privileged.ShellGate.audit(applicationContext, "tx", "REMOVE", "access removed")
                    render()
                    // Last: Android restarts MackDex when a permission is taken away.
                    withContext(Dispatchers.IO) { TermuxBridge.revokePermission(applicationContext) }
                }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun turnOnExternal() {
        scope.launch {
            val done = withContext(Dispatchers.IO) { TermuxBridge.enableExternalApps() }
            if (done) {
                extResult = getString(R.string.termux_ext_done); render()
            } else {
                val cmd = TermuxBridge.ENABLE_COMMAND
                MaterialAlertDialogBuilder(this@TermuxSetupActivity).setTitle(R.string.termux_ext_manual_title)
                    .setMessage(getString(R.string.termux_ext_manual, cmd))
                    .setPositiveButton(android.R.string.ok, null)
                    .setNeutralButton(R.string.termux_copy) { _, _ ->
                        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("termux", cmd))
                    }.show().also { d -> d.findViewById<TextView>(android.R.id.message)?.apply { setTextIsSelectable(true) } }
            }
        }
    }

    private fun runTest() {
        if (testing) return
        testing = true; render()
        scope.launch {
            val r = withContext(Dispatchers.IO) { TermuxBridge.probe(applicationContext) }
            testing = false
            testResult = (if (r.ok) "✓ " else "") + r.message
            render()
        }
    }
}
