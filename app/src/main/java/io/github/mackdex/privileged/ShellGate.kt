package io.github.mackdex.privileged

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * MackDex's "sudo": what stands between a person (or a script, or another app) and the shell-level
 * helper. Four rules, the same ones Linux uses:
 *  1. Nothing privileged runs without an explicit yes from the person, given on this device. The yes is
 *     the device's own lock (PIN, pattern, password or fingerprint, asked by Android, so MackDex never
 *     sees it); a device with no lock gets a plain confirmation that spells out what will run.
 *  2. A yes lasts a short while (like sudo's timestamp), then the question comes back.
 *  3. Commands that power off, restart, wipe or remove things ask again every single time, and say so.
 *  4. Everything that ran is written to an audit log the person can read (`mdx log`).
 */
object ShellGate {
    /** How long one confirmation stays valid. */
    const val GRACE_MS = 5 * 60_000L

    @Volatile private var validUntil = 0L

    /** True while an earlier confirmation is still valid. */
    fun isOpen(): Boolean = SystemClock.elapsedRealtime() < validUntil

    /** Called after the person confirmed. */
    fun grant() { validUntil = SystemClock.elapsedRealtime() + GRACE_MS }

    /** `sudo -k`: forget the confirmation now. */
    fun forget() { validUntil = 0L }

    enum class Risk { NORMAL, DANGEROUS }


    // The first word of each simple command in the line, plus the few two-word and flag forms that matter.
    private val dangerousWords = setOf(
        "reboot", "poweroff", "shutdown", "halt", "recovery", "bootloader", "fastboot", "wipe", "dd", "mkfs", "mke2fs",
        "newfs_msdos", "vdc", "make_f2fs", "tune2fs", "resize2fs", "e2fsck", "fsck", "setprop", "stop", "start", "kill", "killall", "pkill",
        // Ways to switch MackShell's own line check off.
        "unfunction", "trap", "unsetopt", "TRAPDEBUG"
    )
    private val strongWords = setOf("reboot", "poweroff", "shutdown", "halt", "mkfs", "wipe", "fastboot", "bootloader")
    /** Words a MackShell line is checked for (the zsh hook looks for these; MackDex decides). */
    val watchWords: Set<String> get() = dangerousWords + strongWords + setOf("svc", "pm", "cmd", "settings", "wm", "sm", "input", "am", "rm")
    private val dangerousPatterns = listOf(
        Regex("""\bsvc\s+power\s+(reboot|shutdown)"""),
        Regex("""\bam\s+(start|broadcast|startservice)\b.*\b(REBOOT|REQUEST_SHUTDOWN|MASTER_CLEAR|FACTORY_RESET)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcmd\s+(power|statusbar|device_policy)\b.*\b(reboot|shutdown|wipe)""", RegexOption.IGNORE_CASE),
        Regex("""\binput\s+(keyevent|keycombination)\b.*(POWER|SLEEP|SYSRQ|\b26\b|\b223\b|\b276\b)""", RegexOption.IGNORE_CASE),
        Regex("""\bpm\s+(uninstall|clear|disable|disable-user|suspend|hide|reset-permissions|trim-caches)\b"""),
        Regex("""\bcmd\s+package\s+(uninstall|clear|disable|suspend|hide)\b"""),
        Regex("""\bsettings\s+(--\S+\s+(\d+\s+)?)*(put|delete)\b"""),
        Regex("""\b(content\s+(delete|insert|update)|locksettings\s+(clear|set-\S+)|dpm\s+remove-active-admin|appops\s+set|cmd\s+-w\s+package\s+uninstall)\b"""),
        Regex("""\bsm\s+(partition|format|forget)\b"""),
        Regex("""\bwm\s+(density|size)\b"""),
        Regex("""\brm\s+(-\S+\s+)*(-[a-zA-Z]*[rRf][a-zA-Z]*|--recursive|--force)\s"""),
        Regex("""/proc/sysrq-trigger|sys\.powerctl|ctl\.(stop|start|restart)""")
    )

    /** Classifies a whole command line. Errs on the side of asking: anything unclear that touches these words asks. */
    fun risk(raw: String): Risk {
        // Quotes and backslashes only group words; "svc" "power" reboot is the same command as svc power reboot.
        val command = raw.replace(Regex("""['"\\]"""), "")
        if (dangerousPatterns.any { it.containsMatchIn(command) }) return Risk.DANGEROUS
        // A program named through a glob or a variable cannot be told from here: /system/bin/reb?ot, x=reboot; $x.
        if (Regex("""(^|[\s;&|(`])/(system|vendor|apex|bin)/\S*[?*\[$]""").containsMatchIn(command)) return Risk.DANGEROUS
        if (Regex("""(^|[;&|(`]\s*)\$\{?\w""").containsMatchIn(command)) return Risk.DANGEROUS
        // The strongest words count wherever they stand (sh -c reboot, xargs reboot, /system/bin/reboot).
        if (command.split(Regex("""[\s;&|()`$<>]+""")).any { it.substringAfterLast('/') in strongWords }) return Risk.DANGEROUS
        // Split on the usual separators and look at the word that starts each part (also after env, sudo-like prefixes).
        val parts = command.split(Regex("""[;&|\n`]|\$\(|&&|\|\|"""))
        for (part in parts) {
            val words = part.trim().split(Regex("""\s+""")).dropWhile { it.contains('=') && !it.startsWith("/") || it == "exec" || it == "command" || it == "nohup" || it == "env" }
            val first = words.firstOrNull()?.substringAfterLast('/') ?: continue
            if (first in dangerousWords) return Risk.DANGEROUS
        }
        return Risk.NORMAL
    }

    /** True when the device has a lock screen the person can confirm with. */
    fun hasDeviceLock(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** The system's own lock-screen confirmation, or null when the device has no lock. */
    @Suppress("DEPRECATION")
    fun confirmIntent(context: Context, title: String, text: String): Intent? =
        context.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(title, text)

    // ------------------------------------------------------------------ audit log
    private const val LOG_MAX = 256 * 1024
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private fun logFile(context: Context) = File(context.filesDir, "audit/privileged.log")

    /** One line per event: when, where it came from, what happened. Newlines in [what] are flattened so a line cannot be forged. */
    @Synchronized fun audit(context: Context, source: String, event: String, what: String = "") {
        try {
            val f = logFile(context).apply { parentFile?.mkdirs() }
            if (f.length() > LOG_MAX) {
                val old = File(f.parentFile, "privileged.log.1"); old.delete(); f.renameTo(old)
            }
            val flat = what.replace(Regex("""[\r\n\u0000-\u001f]"""), " ").take(600)
            f.appendText("${stamp.format(Date())} [$source] $event ${flat}\n")
        } catch (_: Exception) {}
    }

    @Synchronized fun readLog(context: Context, lines: Int = 200): String = try {
        logFile(context).takeIf { it.exists() }?.readLines()?.takeLast(lines)?.joinToString("\n") ?: "(empty)"
    } catch (_: Exception) { "(unreadable)" }

    /**
     * What `mdx log` prints: the newest [count] lines (all of them when [all]) that contain [pattern], ignoring case,
     * oldest first, with a last line saying how many matched and how to see more.
     */
    @Synchronized fun query(context: Context, count: Int, all: Boolean, pattern: String?): String = try {
        val f = logFile(context)
        val lines = buildList {
            File(f.parentFile, "privileged.log.1").takeIf { it.exists() }?.let { addAll(it.readLines()) }
            if (f.exists()) addAll(f.readLines())
        }
        val hits = if (pattern.isNullOrEmpty()) lines else lines.filter { it.contains(pattern, ignoreCase = true) }
        val shown = if (all) hits else hits.takeLast(count.coerceIn(1, 5000))
        if (hits.isEmpty()) "(nothing logged${if (pattern.isNullOrEmpty()) "" else " matching \"$pattern\""})"
        else shown.joinToString("\n") + "\n-- ${shown.size} of ${hits.size} lines" +
            (if (shown.size < hits.size) "; older ones: mdx log -a, mdx log -n 200, or mdx log <word> (denied, run, exit, mackshell)" else "")
    } catch (_: Exception) { "(unreadable)" }
}
