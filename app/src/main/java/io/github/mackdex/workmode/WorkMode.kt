package io.github.mackdex.workmode

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import io.github.mackdex.R
import io.github.mackdex.desktop.PageKit

/**
 * Work Mode runs in the standalone Mack Web Browser (package [BROWSER_PACKAGE]). This is the one place that knows
 * whether it is installed, whether it is really ours, and how to hand a link or the Meetings home to it.
 *
 * The browser is only trusted when it is signed with the same certificate as MackDex: a look-alike package with the
 * right name but another key never receives a meeting link.
 */
object WorkMode {
    const val BROWSER_PACKAGE = "io.github.mackweb.browser"

    /**
     * Extra on every launch of the Mack Web Browser: the id of MackDex's active desktop layout (`bar_dock`, `centered`,
     * `classic` or `shelf`, see [io.github.mackdex.desktop.ShellLayout]). The browser reads it for "Layout style: Automatic".
     */
    const val EXTRA_LAYOUT = "io.github.mackdex.extra.LAYOUT"

    /**
     * Adds [EXTRA_LAYOUT] to [intent] when it is aimed at the Mack Web Browser; any other intent is returned untouched.
     * Strictly additive: a browser that does not know the extra ignores it.
     */
    fun withLayout(c: Context, intent: Intent): Intent {
        val target = intent.component?.packageName ?: intent.`package`
        if (target == BROWSER_PACKAGE) {
            val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
            intent.putExtra(EXTRA_LAYOUT, io.github.mackdex.desktop.ShellLayout.from(prefs).id)
        }
        return intent
    }

    /**
     * Where the Mack Web Browser APK is downloaded from. Deliberately empty until the browser has a published home:
     * no address is invented. While it is empty the card says so instead of showing a button that goes nowhere.
     */
    const val BROWSER_DOWNLOAD_URL = ""

    enum class State { MISSING, UNTRUSTED, READY }

    fun state(c: Context): State {
        val pm = c.packageManager
        try { pm.getPackageInfo(BROWSER_PACKAGE, 0) } catch (_: PackageManager.NameNotFoundException) { return State.MISSING }
        return if (pm.checkSignatures(c.packageName, BROWSER_PACKAGE) == PackageManager.SIGNATURE_MATCH) State.READY else State.UNTRUSTED
    }

    /**
     * Opens Work Mode: the standalone browser straight away when it is installed and trusted (with [link] in a new
     * tab, or its home), otherwise a card that explains how to get it. Returns true when the browser was started.
     * [onDone] is called once the flow has ended (the card closed, or the hand-off made).
     */
    fun open(activity: Activity, link: Uri? = null, onDone: () -> Unit = {}): Boolean {
        when (state(activity)) {
            State.READY -> {
                val i = (if (link != null) Intent(Intent.ACTION_VIEW, link) else activity.packageManager.getLaunchIntentForPackage(BROWSER_PACKAGE) ?: Intent(Intent.ACTION_MAIN))
                    .setPackage(BROWSER_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).let { withLayout(activity, it) }
                try { activity.startActivity(i); onDone(); return true }
                catch (_: Exception) { Toast.makeText(activity, R.string.wm_start_failed, Toast.LENGTH_LONG).show() }
            }
            else -> {}
        }
        showCard(activity, link, state(activity), onDone)
        return false
    }

    /** The card shown when the standalone browser is not there (or not ours). Drawn through [PageKit], so it follows the layout. */
    private fun showCard(activity: Activity, link: Uri?, st: State, onDone: () -> Unit) {
        val kit = PageKit(activity)
        val dialog = android.app.Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val card = kit.card().apply { setPadding(kit.dp(24), kit.dp(22), kit.dp(24), kit.dp(20)) }
        card.addView(kit.text(activity.getString(R.string.wm_card_title), 20f, Color.WHITE, true))
        card.addView(kit.text(activity.getString(if (st == State.UNTRUSTED) R.string.wm_card_untrusted else R.string.wm_card_body), 14f, 0xFF9A9AA0.toInt()).apply { setPadding(0, kit.dp(10), 0, kit.dp(6)) })
        if (st == State.MISSING) card.addView(kit.text(activity.getString(R.string.wm_card_features), 14f, Color.WHITE).apply { setPadding(0, kit.dp(6), 0, kit.dp(10)) })
        val buttons = ArrayList<View>()
        val canDownload = st == State.MISSING && BROWSER_DOWNLOAD_URL.isNotBlank()
        if (st == State.MISSING) {
            if (canDownload) buttons.add(kit.button(activity.getString(R.string.wm_download), true) {
                try { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BROWSER_DOWNLOAD_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                dialog.dismiss()
            })
            else card.addView(kit.text(activity.getString(R.string.wm_no_url), 13f, 0xFFE0A030.toInt()).apply { setPadding(0, 0, 0, kit.dp(10)) })
        }
        buttons.add(kit.button(activity.getString(R.string.wm_not_now), !canDownload) { dialog.dismiss() })
        card.addView(kit.buttons(*buttons.toTypedArray()))
        val wrap = LinearLayout(activity).apply { gravity = Gravity.CENTER; setPadding(kit.dp(8), kit.dp(8), kit.dp(8), kit.dp(8)); addView(card, LinearLayout.LayoutParams(kit.dp(480), -2)) }
        dialog.setContentView(wrap)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setOnDismissListener { onDone() }
        dialog.show()
    }
}
