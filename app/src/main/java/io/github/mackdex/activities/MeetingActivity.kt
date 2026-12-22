package io.github.mackdex.activities

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import io.github.mackdex.R

/**
 * Work Mode Meetings is part of Work Mode Browser now. This entry stays so that meeting links from other apps (Meet,
 * Teams, Zoom, Discord, Webex, Zoho and the like) and older shortcuts still work: it hands the link straight to the
 * browser, in a tab of its own, whatever browser Android has as its default, and closes. With no link it opens the
 * Meetings home. Only meeting links are accepted from other apps; anything else is refused and never opened.
 */
class MeetingActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent); finish() }

    private fun handle(i: Intent?) {
        val target = Intent(this, WorkBrowserActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (i?.action == Intent.ACTION_VIEW) {
            val uri = i.data
            if (uri == null || !isMeetingLink(uri)) {
                Toast.makeText(this, if (uri == null) R.string.meet_bad_link else R.string.meet_blocked_link, Toast.LENGTH_LONG).show()
                return
            }
            target.data = uri
        } else target.putExtra("home", true)
        try { startActivity(target) } catch (_: Exception) {}
    }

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
}
