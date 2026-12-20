package io.github.mackdex.engine

import android.os.IBinder

/**
 * Tidies Android's list of Wireless debugging "Paired devices". Every install of MackDex has its own
 * adb key, and each key that was ever paired stays in that list as another "mackdex@tablet", which
 * piles up with every reinstall. This runs once as the shell user (through app_process, the way the
 * helper does) and forgets every MackDex entry except the one for the key MackDex now uses.
 *
 * Usage: PairedDevices <this install's public key, base64 without the name>
 * Prints "removed N" (or the reason nothing was done). Nothing is removed unless this install's own
 * entry is found in the list, so a change in the system's format can never remove the key in use.
 */
object PairedDevices {
    @JvmStatic
    fun main(args: Array<String>) {
        val mine = args.getOrNull(0)?.trim().orEmpty()
        val listOnly = args.getOrNull(1) == "list"
        if (mine.length < 100) { println("no key given"); return }
        val adb = try {
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "adb") as? IBinder
            Class.forName("android.debug.IAdbManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        } catch (e: Throwable) { println("adb service not available: $e"); return } ?: run { println("adb service not available"); return }
        val iface = adb.javaClass
        val listed = try { iface.getMethod("getPairedDevices").invoke(adb) } catch (e: Throwable) { println("cannot list: ${e.cause ?: e}"); return }
        // Android 11 and 12 return a Map<fingerprint, PairDevice>; 13 and later an array of FingerprintAndPairDevice.
        val entries = ArrayList<Pair<String, String>>()
        when (listed) {
            is Map<*, *> -> listed.forEach { (k, v) -> entries.add(k.toString() to nameOf(v)) }
            is Array<*> -> listed.forEach { e ->
                if (e != null) entries.add(e.javaClass.getField("keyFingerprint").get(e).toString() to nameOf(e.javaClass.getField("device").get(e)))
            }
            else -> { println("unknown list type ${listed?.javaClass}"); return }
        }
        if (listOnly) {
 entries.forEach { println("entry name=${it.second} key=${it.first.take(24)}.. len=${it.first.length} mine=${it.first.substringBefore(' ') == mine}") }; return }
        if (entries.none { it.first.substringBefore(' ') == mine }) { println("this install's entry not in the list; nothing removed"); return }
        var removed = 0
        var kept = 0
        for ((key, name) in entries) {
            if (!name.startsWith("mackdex@")) continue
            if (key.substringBefore(' ') == mine) continue
            // The system identifies an entry by the MD5 of the decoded key, as colon-separated hex (what AOSP's
            // AdbDebuggingManager.getFingerprints computes).
            val fingerprint = java.security.MessageDigest.getInstance("MD5")
                .digest(android.util.Base64.decode(key.substringBefore(' '), android.util.Base64.DEFAULT))
                .joinToString(":") { "%02X".format(it) }
            try { iface.getMethod("unpairDevice", String::class.java).invoke(adb, fingerprint) }
            catch (e: Throwable) { println("could not remove one: ${e.cause ?: e}"); continue }
            // The call returns nothing and the system handles it on its own thread, so check the list instead.
            var gone = false
            repeat(5) { if (!gone) { if (read(adb).none { it.first == key }) gone = true else Thread.sleep(200) } }
            // Android only forgets entries that were paired over Wireless debugging; a key that was allowed through
            // "Always allow" on a computer connection stays until "Revoke USB debugging authorizations".
            if (gone) removed++ else kept++
        }
        println("removed $removed" + if (kept > 0) ", $kept could not be removed (not paired over Wireless debugging)" else "")
    }

    private fun read(adb: Any): List<Pair<String, String>> {
        val listed = adb.javaClass.getMethod("getPairedDevices").invoke(adb)
        val out = ArrayList<Pair<String, String>>()
        when (listed) {
            is Map<*, *> -> listed.forEach { (k, v) -> out.add(k.toString() to nameOf(v)) }
            is Array<*> -> listed.forEach { e -> if (e != null) out.add(e.javaClass.getField("keyFingerprint").get(e).toString() to nameOf(e.javaClass.getField("device").get(e))) }
        }
        return out
    }

    private fun nameOf(device: Any?): String = try { device?.javaClass?.getField("name")?.get(device)?.toString().orEmpty() } catch (e: Throwable) { "" }
}
