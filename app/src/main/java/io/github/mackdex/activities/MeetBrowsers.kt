package io.github.mackdex.activities

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import io.github.mackdex.R

/**
 * The browsers Work Mode can send a meeting to: every installed web browser, plus MackDex's own Work Mode Browser.
 * The choice is kept in the "meet" preferences: `browser_pkg` is the package, `remember` says whether it is kept for
 * next time. When the remembered browser is gone or disabled the system default is used instead.
 */
object MeetBrowsers {
    /** Stands in for the package of MackDex's own browser in the list and in the preferences. */
    const val BUILT_IN = "io.github.mackdex.workbrowser"

    class Choice(val pkg: String, val label: String)

    private fun prefs(c: Context) = c.getSharedPreferences("meet", Context.MODE_PRIVATE)

    /** Installed, enabled web browsers (apps that take a plain https link as a browsable page), then the built-in one. */
    fun installed(c: Context): List<Choice> {
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val list = c.packageManager.queryIntentActivities(probe, PackageManager.MATCH_ALL)
            .map { it.activityInfo }
            .filter { it.packageName != c.packageName && it.enabled && it.applicationInfo.enabled }
            .distinctBy { it.packageName }
            .map { Choice(it.packageName, it.applicationInfo.loadLabel(c.packageManager).toString()) }
            .sortedBy { it.label.lowercase() }
        return list + Choice(BUILT_IN, c.getString(R.string.wb_name))
    }

    /** What the system would open for a web link, or null when there is no browser. */
    fun systemDefault(c: Context): String? {
        val r = c.packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName?.takeIf { it != "android" && it != c.packageName }
    }

    fun remember(c: Context) = prefs(c).getBoolean("remember", false)
    fun setRemember(c: Context, on: Boolean, current: String?) {
        prefs(c).edit().putBoolean("remember", on).apply { if (on && current != null) putString("browser_pkg", current) else if (!on) remove("browser_pkg") }.apply()
    }

    /** What the user picked on this screen; used when "remember" is off. */
    @Volatile var session: String? = null

    fun pick(c: Context, pkg: String) {
        session = pkg
        if (remember(c)) prefs(c).edit().putString("browser_pkg", pkg).apply()
    }

    /** The package to use: the pick, else the remembered one, else the system default; only if it is still there. */
    fun effective(c: Context): String? {
        val ok = installed(c).map { it.pkg }.toSet()
        val saved = if (remember(c)) prefs(c).getString("browser_pkg", null) else null
        return listOf(session, saved).firstOrNull { it != null && it in ok } ?: systemDefault(c)
    }

    fun label(c: Context, pkg: String?): String =
        installed(c).firstOrNull { it.pkg == pkg }?.label ?: c.getString(R.string.meet_the_browser)
}
