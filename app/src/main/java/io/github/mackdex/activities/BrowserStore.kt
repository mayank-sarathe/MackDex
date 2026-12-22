package io.github.mackdex.activities

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything Work Mode Browser keeps on the device, in one small preferences file: bookmarks, history, the downloads
 * list, userscripts and the switches. Plain JSON; capped so it never grows without bound. Nothing leaves the device.
 */
class BrowserStore(c: Context) {
    private val p = c.applicationContext.getSharedPreferences("wb", Context.MODE_PRIVATE)

    class Entry(val title: String, val url: String, val time: Long = 0L)
    class Script(val name: String, val match: String, val code: String, val on: Boolean)

    private fun read(key: String): JSONArray = try { JSONArray(p.getString(key, "[]")) } catch (_: Exception) { JSONArray() }
    private fun write(key: String, a: JSONArray) { p.edit().putString(key, a.toString()).apply() }
    private fun entries(key: String): MutableList<Entry> {
        val a = read(key); val out = ArrayList<Entry>(a.length())
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { out += Entry(it.optString("t"), it.optString("u"), it.optLong("ts")) }
        return out
    }
    private fun save(key: String, list: List<Entry>) {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("t", it.title).put("u", it.url).put("ts", it.time)) }; write(key, a)
    }

    // ---- bookmarks
    fun bookmarks(): List<Entry> = entries("bookmarks")
    fun isBookmarked(url: String) = bookmarks().any { it.url == url }
    /** Adds the page, or removes it when it is already there. Returns true when it is now a bookmark. */
    fun toggleBookmark(title: String, url: String): Boolean {
        val l = entries("bookmarks")
        return if (l.removeAll { it.url == url }) { save("bookmarks", l); false }
        else { l.add(0, Entry(title.ifBlank { url }, url, System.currentTimeMillis())); save("bookmarks", l.take(300)); true }
    }
    fun removeBookmark(url: String) { val l = entries("bookmarks"); l.removeAll { it.url == url }; save("bookmarks", l) }

    // ---- history
    fun history(): List<Entry> = entries("history")
    fun addHistory(title: String, url: String) {
        if (url.startsWith("about:") || url.startsWith("data:")) return
        val l = entries("history")
        if (l.firstOrNull()?.url == url) { l[0] = Entry(title.ifBlank { url }, url, System.currentTimeMillis()) }
        else { l.add(0, Entry(title.ifBlank { url }, url, System.currentTimeMillis())) }
        save("history", l.take(200))
    }
    fun clearHistory() { p.edit().remove("history").apply() }

    // ---- downloads (a record of what the user chose to download)
    fun downloads(): List<Entry> = entries("downloads")
    fun addDownload(name: String, url: String) { val l = entries("downloads"); l.add(0, Entry(name, url, System.currentTimeMillis())); save("downloads", l.take(50)) }
    fun clearDownloads() { p.edit().remove("downloads").apply() }

    // ---- userscripts: the user's own JavaScript, run when a matching page has loaded
    fun scripts(): List<Script> {
        val a = read("scripts"); val out = ArrayList<Script>()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { out += Script(it.optString("n"), it.optString("m", "*"), it.optString("c"), it.optBoolean("on", true)) }
        return out
    }
    private fun saveScripts(l: List<Script>) { val a = JSONArray(); l.forEach { a.put(JSONObject().put("n", it.name).put("m", it.match).put("c", it.code).put("on", it.on)) }; write("scripts", a) }
    fun addScript(name: String, match: String, code: String) {
        saveScripts(scripts() + Script(name.ifBlank { "Script" }, match.ifBlank { "*" }, code.take(20_000), true))
    }
    fun setScript(i: Int, on: Boolean) { val l = scripts().toMutableList(); if (i in l.indices) { l[i] = Script(l[i].name, l[i].match, l[i].code, on); saveScripts(l) } }
    fun removeScript(i: Int) { val l = scripts().toMutableList(); if (i in l.indices) { l.removeAt(i); saveScripts(l) } }

    // ---- switches
    var desktop: Boolean get() = p.getBoolean("desktop", true); set(v) { p.edit().putBoolean("desktop", v).apply() }
    var blockAds: Boolean get() = p.getBoolean("block_ads", false); set(v) { p.edit().putBoolean("block_ads", v).apply() }
    var zoom: Int get() = p.getInt("zoom", 100).coerceIn(50, 200); set(v) { p.edit().putInt("zoom", v.coerceIn(50, 200)).apply() }
    var sidebar: Boolean get() = p.getBoolean("sidebar", false); set(v) { p.edit().putBoolean("sidebar", v).apply() }

    companion object {
        /** Does [pattern] (a star, a host such as meet.google.com, or a star-pattern) match [url]? Only the star is special. */
        fun matches(pattern: String, url: String): Boolean {
            val pt = pattern.trim()
            if (pt.isEmpty() || pt == "*") return true
            val rx = Regex(pt.split("*").joinToString(".*") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
            val host = try { android.net.Uri.parse(url).host ?: "" } catch (_: Exception) { "" }
            return rx.containsMatchIn(url) || rx.matches(host)
        }

        /** A short list of well-known advertising and tracking hosts (the host itself or any subdomain is blocked). */
        private val BLOCKED = hashSetOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com", "googletagmanager.com",
            "googletagservices.com", "adservice.google.com", "adnxs.com", "adsrvr.org", "advertising.com", "adform.net",
            "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "pubmatic.com", "rubiconproject.com", "openx.net",
            "casalemedia.com", "indexww.com", "smartadserver.com", "moatads.com", "scorecardresearch.com", "quantserve.com",
            "quantcount.com", "amazon-adsystem.com", "media.net", "yieldmo.com", "sharethrough.com", "33across.com",
            "bidswitch.net", "contextweb.com", "lijit.com", "sovrn.com", "teads.tv", "spotxchange.com", "zedo.com",
            "facebook.net", "connect.facebook.net", "hotjar.com", "hotjar.io", "mixpanel.com", "segment.io", "segment.com",
            "amplitude.com", "fullstory.com", "mouseflow.com", "crazyegg.com", "newrelic.com", "nr-data.net", "bugsnag.com",
            "branch.io", "adjust.com", "appsflyer.com", "kochava.com", "chartbeat.com", "chartbeat.net", "parsely.com",
            "demdex.net", "omtrdc.net", "2o7.net", "everesttech.net", "bluekai.com", "krxd.net", "exelator.com",
            "tapad.com", "agkn.com", "rlcdn.com", "mathtag.com", "turn.com", "serving-sys.com", "eyeota.net",
            "ads-twitter.com", "analytics.twitter.com", "ads.linkedin.com", "px.ads.linkedin.com", "snap.licdn.com",
            "analytics.tiktok.com", "ads.tiktok.com", "bat.bing.com", "clarity.ms", "yandex.ru", "mc.yandex.ru",
            "adroll.com", "perfectaudience.com", "revcontent.com", "mgid.com", "propellerads.com", "popads.net",
            "popcash.net", "exoclick.com", "juicyads.com", "trafficjunky.net", "adcolony.com", "unity3d.com.ads",
            "applovin.com", "inmobi.com", "mopub.com", "vungle.com", "chartboost.com", "ironsrc.com", "tapjoy.com"
        )

        fun isBlocked(host: String?): Boolean {
            var h = host?.lowercase() ?: return false
            while (true) {
                if (h in BLOCKED) return true
                val i = h.indexOf('.'); if (i < 0) return false
                h = h.substring(i + 1)
            }
        }
    }
}
