package io.github.mackdex.activities

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import io.github.mackdex.R
import io.github.mackdex.workmode.WorkMode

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
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    /**
     * Work Mode goes to the standalone Mack Web Browser when it is installed and verified; when it is not, a card
     * explains how to get it and offers the built-in browser for now. The activity closes when that is settled.
     */
    private fun handle(i: Intent?) {
        var link: Uri? = null
        if (i?.action == Intent.ACTION_VIEW) {
            val uri = i.data
            if (uri == null || !isMeetingLink(uri)) {
                Toast.makeText(this, if (uri == null) R.string.meet_bad_link else R.string.meet_blocked_link, Toast.LENGTH_LONG).show()
                finish(); return
            }
            link = uri
        }
        WorkMode.open(this, link) { if (!isFinishing) finish() }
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
