package io.github.mackdex.activities

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import io.github.mackdex.R
import io.github.mackdex.privileged.SudoAuth
import io.github.mackdex.termux.BridgeServer

/** "Termux wants to run this at shell level": the command, a password box, Allow and Deny. */
class BridgeApprovalActivity : AppCompatActivity() {
    private var pending: BridgeServer.Pending? = null
    private var tries = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)   // the command and the typed password stay out of screenshots
        val p = BridgeServer.pending
        if (p == null) { finish(); return }
        pending = p
        setFinishOnTouchOutside(false)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        column.addView(TextView(this).apply { text = getString(R.string.bridge_title); textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD) })
        column.addView(TextView(this).apply {
            text = getString(if (p.dangerous) R.string.bridge_dangerous else R.string.bridge_info); textSize = 14f; alpha = 0.85f; setPadding(0, pad / 2, 0, pad / 2)
        })
        column.addView(TextView(this).apply {
            text = p.command.take(600); typeface = android.graphics.Typeface.MONOSPACE; textSize = 14f; setPadding(pad / 2, pad / 2, pad / 2, pad / 2)
            setBackgroundColor(0x22808080)
        })
        val message = TextView(this).apply { textSize = 13f; setPadding(0, pad / 2, 0, 0) }
        val field = EditText(this).apply {
            hint = getString(R.string.bridge_password); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setSingleLine()
        }
        column.addView(field)
        column.addView(message)
        val row = LinearLayout(this).apply { gravity = Gravity.END; setPadding(0, pad / 2, 0, 0) }
        row.addView(Button(this).apply { text = getString(R.string.bridge_deny); setOnClickListener { finishWith(false) } })
        val allow = Button(this).apply { text = getString(R.string.bridge_allow) }
        row.addView(allow)
        column.addView(row)
        setContentView(column)
        if (!SudoAuth.isSet(this)) { field.isEnabled = false; allow.isEnabled = false; message.text = getString(R.string.bridge_no_password) }
        val submit = {
            when (val r = SudoAuth.verify(this, field.text.toString())) {
                is SudoAuth.Result.Ok -> finishWith(true)
                is SudoAuth.Result.Locked -> { message.text = getString(R.string.bridge_locked, r.seconds); field.text.clear() }
                else -> { tries++; field.text.clear(); message.text = getString(R.string.bridge_wrong); if (tries >= 3) finishWith(false) }
            }
        }
        allow.setOnClickListener { submit() }
        field.setOnEditorActionListener { _, _, _ -> submit(); true }
        field.requestFocus()
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) { override fun handleOnBackPressed() { finishWith(false) } })
    }

    private fun finishWith(ok: Boolean) {
        pending?.let { it.approved = ok; it.latch.countDown() }
        pending = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)   // so no protected layer lingers while the window closes
        finish()
        overridePendingTransition(0, 0)
    }

    // Leaving without answering (home, recents, another window in front) is a "no": a command must not wait unseen.
    override fun onStop() { if (!isChangingConfigurations) finishWith(false); super.onStop() }
    // Closing the window is a "no" too.
    override fun onDestroy() { pending?.let { it.approved = false; it.latch.countDown() }; super.onDestroy() }
}
