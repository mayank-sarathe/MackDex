package io.github.mackdex.termux

/**
 * Which `tx` commands need MackDex's password. Termux is a sandbox, so most commands run freely; these do not:
 *  - DANGEROUS: delete or overwrite in bulk, wipe or restore Termux, kill processes widely. The password is asked every time.
 *  - SENSITIVE: install or change software, fetch-and-run, reach into the phone through the Termux:API, change shell
 *    start-up files. The password is asked unless it was given within the last few minutes.
 * The line is looked at as a whole, with quotes ignored, so wrapping a command in `bash -c '...'` does not hide it.
 * It errs on the side of asking.
 */
object TermuxGate {
    enum class Level { NORMAL, SENSITIVE, DANGEROUS }

    /** Where a command word may stand: line start or after a separator, after env/exec/nohup/..., and after `sh -c`. */
    private const val CP = """(?:^|[;&|(`\n]|\$\()\s*(?:(?:env|exec|nohup|command|time|sudo)\s+)*(?:(?:ba|z|da)?sh\s+-c\s+)?(?:\S*/)?"""

    private val dangerous = listOf(
        Regex("""\brm\s+(-\S+\s+)*(-\S*[rRf]\S*|--recursive|--force|--no-preserve-root)"""),
        Regex(CP + """(shred|mkfs\S*|wipefs|dd)\b"""),
        Regex("""\bfind\b.*(-delete\b|-exec\s+(rm|shred|dd)\b)"""),
        Regex("""\b(chmod|chown|chgrp)\s+(-\S*R\S*|--recursive)"""),
        Regex("""\btermux-(reset|restore|backup)\b"""),
        Regex("""\b(pkg|apt|apt-get|aptitude|dpkg)\s+(\S+\s+)*(remove|purge|uninstall|autoremove|autopurge|-r|-P|--purge|--remove)\b"""),
        Regex("""\b(kill|pkill|killall)\s+(-\S+\s+)*(-1|-9\s+-1|termux|-- -1)\b"""),
        Regex(""":\s*\(\s*\)\s*\{"""),                                  // fork bomb
        Regex("""(>|>>|\btee\b\s+(-a\s+)?)\s*/dev/(sd|mmcblk|block|dm-)\S*"""),
        Regex("""\bgit\s+(clean\s+-\S*f|reset\s+--hard|push\s+.*--force)"""),
        Regex("""\bmv\s+\S+\s+/dev/null\b""")
    )

    private val sensitive = listOf(
        Regex("""\b(pkg|apt|apt-get|aptitude|dpkg)\s+(\S+\s+)*(install|upgrade|full-upgrade|dist-upgrade|reinstall|update|-i|add-repo|edit-sources|-y)\b"""),
        Regex("""\b(pip3?|python3?\s+-m\s+pip|pipx|npm|yarn|pnpm|gem|cargo|go|composer)\s+(\S+\s+)*(install|add|get|-g|global)\b"""),
        Regex("""\b(curl|wget|fetch)\b.*\|\s*(sudo\s+)?(ba|z|da|k)?sh\b"""),                 // download piped to a shell
        Regex("""\b(sh|bash|zsh|source|\.)\s+<\(\s*(curl|wget)"""),
        Regex("""\btermux-(sms|call|contact|camera|location|clipboard|microphone|telephony|wifi|fingerprint|usb|storage-get|download|share|notification|tts|torch|volume|brightness|dialog|media|sensor|infrared|job-scheduler|keystore|nfc|vibrate|wake-lock|open)\S*"""),
        Regex("""\btermux-setup-storage\b"""),
        Regex(CP + """(ssh|scp|sftp|nc|ncat|socat|rsync|ftp|telnet)\b"""),
        Regex("""(>|>>|\btee\b\s+(-a\s+)?)\s*\S*(\.bashrc|\.bash_profile|\.profile|\.zshrc|\.zprofile|\.termux/|/etc/|login\b|/bin/|/usr/bin/)"""),
        Regex("""\b(chmod|chown)\b\s+.*\+[a-z]*x"""),
        Regex(CP + """(crontab|sv-enable|sv|at)\s"""),
        Regex(CP + """(am|cmd|pm|settings|su|svc|input|wm)\s""")                      // Android tools reachable from Termux
    )

    fun level(raw: String): Level {
        // Opening the way from Termux back to MackDex's shell is as serious as it gets: asked about every time.
        if (Regex("""^\s*--bridge\s+on\b""").containsMatchIn(raw)) return Level.DANGEROUS
        val c = raw.replace(Regex("""['"\\]"""), "")
        if (dangerous.any { it.containsMatchIn(c) }) return Level.DANGEROUS
        if (sensitive.any { it.containsMatchIn(c) }) return Level.SENSITIVE
        return Level.NORMAL
    }
}
