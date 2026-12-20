package io.github.mackdex.activities

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import io.github.mackdex.R
import io.github.mackdex.privileged.AdbPairing
import io.github.mackdex.privileged.AdbShell
import io.github.mackdex.privileged.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Sets up MackDex's own shell access through Wireless debugging, so Shizuku is not needed. */
class PairingActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var status: TextView
    private lateinit var portEt: EditText
    private lateinit var codeEt: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.pair_title)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun text(s: Int, size: Float = 15f) = TextView(this).apply { setText(s); textSize = size; setPadding(0, pad / 2, 0, pad / 2) }
        col.addView(text(R.string.pair_intro))
        col.addView(Button(this).apply {
            setText(R.string.pair_open_settings)
            setOnClickListener { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        })
        col.addView(text(R.string.pair_steps))
        portEt = EditText(this).apply { hint = getString(R.string.pair_port_hint); inputType = InputType.TYPE_CLASS_NUMBER }
        codeEt = EditText(this).apply { hint = getString(R.string.pair_code_hint); inputType = InputType.TYPE_CLASS_NUMBER }
        col.addView(Button(this).apply {
            setText(R.string.pair_use_notification)
            setOnClickListener {
                // Ask first and open Developer options only afterwards, or the permission prompt is hidden behind it.
                if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
                else {
                    io.github.mackdex.privileged.PairingReceiver.showPrompt(this@PairingActivity)
                    startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                }
            }
        })
        col.addView(portEt); col.addView(codeEt)
        col.addView(Button(this).apply { setText(R.string.pair_button); setOnClickListener { pair() } })
        col.addView(Button(this).apply {
            setText(R.string.check_button)
            setOnClickListener {
                status.setText(R.string.check_running)
                scope.launch {
                    val items = withContext(Dispatchers.IO) { io.github.mackdex.engine.SelfCheck.run(this@PairingActivity) }
                    status.text = items.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + it.name + " — " + it.detail }
                }
            }
        })
        status = TextView(this).apply { textSize = 15f; setPadding(0, pad, 0, 0); gravity = Gravity.START }
        col.addView(status)
        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        // The pairing dialog in Settings advertises its port; fill it in so only the code is typed.
        scope.launch {
            val port = withContext(Dispatchers.IO) { AdbPairing.discoverPort(this@PairingActivity, AdbPairing.PAIRING_SERVICE, 3_000) }
            if (port != null && portEt.text.isNullOrBlank()) portEt.setText(port.toString())
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { AdbShell.connectNow(this@PairingActivity) }
            if (ok) status.setText(R.string.pair_connected)
        }
    }

    private fun pair() {
        val port = portEt.text.toString().trim().toIntOrNull()
        val code = codeEt.text.toString().trim()
        if (port == null || code.length != 6) { status.setText(R.string.pair_need_both); return }
        status.setText(R.string.pair_working)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    if (!AdbPairing.pair(this@PairingActivity, port, code)) "fail"
                    else if (AdbShell.connectNow(this@PairingActivity)) "ok" else "paired"
                } catch (e: AdbPairing.WrongCode) { "code" } catch (e: Exception) { "error: ${e.javaClass.simpleName} ${e.message}" }
            }
            status.text = when {
                result == "ok" -> getString(R.string.pair_connected)
                result == "paired" -> getString(R.string.pair_paired_not_connected)
                result == "code" -> getString(R.string.pair_wrong_code)
                else -> getString(R.string.pair_failed) + " (" + result + ")"
            }
            if (result == "ok") {
                withContext(Dispatchers.IO) { io.github.mackdex.engine.Engine.ensureStarted(applicationContext) }
                ShizukuManager.grantAll(this@PairingActivity)
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            io.github.mackdex.privileged.PairingReceiver.showPrompt(this)
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        } else {
            status.setText(R.string.pair_notifications_denied)
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
