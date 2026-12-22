package io.github.mackdex.privileged

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import io.github.mackdex.termux.TermuxGate
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors

/**
 * The other end of `sudo` and `mdx` in MackDex's normal terminal. The shell there runs with MackDex's
 * own permissions; `sudo pm list packages` makes it call this server. The terminal itself asks for the
 * MackShell password (typed hidden, like sudo) and sends it here to be checked ([SudoAuth]); only then
 * is the command run at shell level through the helper and its output streamed back. A fresh random token per terminal window is handed to that window's shell through its
 * environment, so another app that finds the loopback port still cannot use it.
 */
class MdxServer(private val context: Context, private val host: Host) {
    interface Host {
        fun openShell()
        fun openTermuxSetup()
        fun openTermuxShell()
    }

    private val token = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "MackDex-mdx").apply { isDaemon = true } }
    @Volatile private var server: ServerSocket? = null

    val port: Int get() = server?.localPort ?: 0
    val secret: String get() = token

    fun start() {
        val s = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        server = s
        Thread({
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: IOException) { break }
                try { pool.execute { handle(c) } } catch (_: Exception) { close(c) }
            }
        }, "MackDex-mdx-accept").apply { isDaemon = true }.start()
    }

    fun stop() { try { server?.close() } catch (_: Exception) {}; pool.shutdownNow() }

    private fun close(c: Socket) { try { c.close() } catch (_: Exception) {} }

    /** Reads one line of at most [max] bytes, without buffering past it. */
    private fun readLine(input: java.io.InputStream, max: Int): String? {
        val b = java.io.ByteArrayOutputStream()
        while (b.size() <= max) {
            val x = input.read()
            if (x < 0) return null
            if (x == '\n'.code) return b.toString("UTF-8")
            b.write(x)
        }
        return null
    }

    private fun handle(c: Socket) {
        c.use {
            try {
                c.soTimeout = 5_000
                val input = BufferedInputStream(c.getInputStream())
                val out = c.getOutputStream()
                // "<token> <verb> <exit file> <length>", then <length> bytes of command.
                val parts = (readLine(input, 400) ?: return).split(' ')
                if (parts.size != 4) return
                if (!MessageDigest.isEqual(parts[0].toByteArray(), token.toByteArray())) return   // silent: not our client
                val verb = parts[1]
                val len = parts[3].toIntOrNull() ?: return
                if (len < 0 || len > 8192) return
                val exitFile = File(if (verb in ignoredExit) "${context.cacheDir.path}/ignored" else parts[2])
                val cache = context.cacheDir.canonicalFile
                if (!exitFile.canonicalFile.path.startsWith(cache.path + "/")) return   // only a file in MackDex's cache
                val cmd = ByteArray(len).also { var o = 0; while (o < len) { val n = input.read(it, o, len - o); if (n < 0) return; o += n } }
                    .toString(Charsets.UTF_8)
                c.soTimeout = 0

                fun say(t: String) { out.write(t.toByteArray()); out.flush() }
                fun done(code: Int) { try { exitFile.writeText(code.toString()) } catch (_: Exception) {} }

                when (verb) {
                    "log" -> { say(logQuery(cmd) + "\n"); done(0) }
                    // Does this command need the password? OK, PW (ask for it) or SET (no password exists yet).
                    "need" -> say(need(cmd) + "\n")
                    // The same two questions for `tx`: its own classifier (TermuxGate) and its own five-minute window.
                    "txneed" -> say(txNeed(cmd) + "\n")
                    "txauth" -> {
                        val i = cmd.indexOf('\n')
                        val r = if (i < 0) SudoAuth.Result.Bad(0) else SudoAuth.verify(context, cmd.substring(0, i))
                        if (r is SudoAuth.Result.Ok) allowTx(cmd.substring(i + 1))
                        else ShellGate.audit(context, "tx", "BADPW", cmd.substring(i + 1).take(200))
                        say(answer(r) + "\n")
                    }
                    // Termux asked for a command to be run (see BridgeServer); the person answers here, in the terminal.
                    "bpend" -> { val p = io.github.mackdex.termux.BridgeServer.pending; say(if (p == null) "NONE\n" else (if (p.dangerous) "D\n" else "N\n") + p.command + "\n") }
                    "bauth" -> {
                        val i = cmd.indexOf('\n')
                        val p = io.github.mackdex.termux.BridgeServer.pending
                        val r = if (i < 0) SudoAuth.Result.Bad(0) else SudoAuth.verify(context, cmd.substring(0, i))
                        if (r !is SudoAuth.Result.Ok) say(answer(r) + "\n")
                        else if (p != null && p.command == cmd.substring(i + 1)) { p.approved = true; p.latch.countDown(); say("OK\n") }
                        else say("NO that request is gone\n")
                    }
                    "bdeny" -> { io.github.mackdex.termux.BridgeServer.pending?.let { it.approved = false; it.latch.countDown() }; say("OK\n") }
                    "setpw" -> say(if (cmd.length >= SudoAuth.MIN_LENGTH && SudoAuth.setFirst(context, cmd)) "OK\n" else "NO\n")
                    "chpw" -> {
                        val i = cmd.indexOf('\n')
                        val r = if (i < 0) SudoAuth.Result.Bad(0) else SudoAuth.change(context, cmd.substring(0, i), cmd.substring(i + 1))
                        if (r is SudoAuth.Result.Ok) ShellGate.audit(context, "sudo", "PASSWD")
                        say(answer(r) + "\n")
                    }
                    // Body: the password, a newline, the command it is for. A good password opens the five-minute window,
                    // or (for dangerous commands) is good for exactly that command, once, within ten seconds.
                    "authpw" -> {
                        val i = cmd.indexOf('\n')
                        val r = if (i < 0) SudoAuth.Result.Bad(0) else SudoAuth.verify(context, cmd.substring(0, i))
                        if (r is SudoAuth.Result.Ok) allow(cmd.substring(i + 1))
                        else if (i >= 0) ShellGate.audit(context, "sudo", "BADPW", cmd.substring(i + 1).take(200))
                        say(answer(r) + "\n")
                    }
                    // From inside MackShell: "ask" comes from the wrapper programs, "line" from the zsh hook that sees
                    // whatever was typed, full paths included. One word back: OK, PW or SET (then the client asks for the
                    // password, sends "authpw", and repeats this).
                    "ask", "line" -> {
                        val now = android.os.SystemClock.elapsedRealtime()
                        // A typed line the person just approved also covers the programs it starts (settings runs cmd settings).
                        val pre = verb == "ask" && now < lineOkUntil && ShellGate.risk(cmd).ordinal <= lineOkRisk.ordinal
                        val n = if (pre) "OK" else need(cmd)
                        val r = if (n == "PW" && takeTicket(cmd)) "OK" else n
                        if (r == "OK" && !pre) {
                            if (ShellGate.risk(cmd) == ShellGate.Risk.DANGEROUS) ShellGate.audit(context, "mackshell", "ALLOWED!", cmd)
                            if (verb == "line") { lineOkRisk = ShellGate.risk(cmd); lineOkUntil = android.os.SystemClock.elapsedRealtime() + 6_000L }
                        }
                        say(r + "\n")
                    }
                    "forget" -> { ShellGate.forget(); say("mdx: confirmation forgotten; the next command asks again.\n"); ShellGate.audit(context, "sudo", "FORGET"); done(0) }
                    "shell" -> { host.openShell(); done(0) }
                    "run" -> run(cmd, input, out, ::done)
                    // `tx <command>`: run it in Termux with live output. No password: it stays inside Termux's own
                    // sandbox and only works once the person has switched on Termux's allow-external-apps.
                    "tx" -> tx(cmd, input, out, ::done)
                    // The same with the person's typing forwarded to the command's standard input.
                    "txi" -> tx(cmd, input, out, ::done, forwardInput = true)
                    "txsetup" -> { host.openTermuxSetup(); done(0) }
                    "txshell" -> { host.openTermuxShell(); done(0) }
                }
            } catch (_: Exception) {}
        }
    }

    /** `mdx log [-a] [-n N] [word]`: arguments arrive shell-quoted (backslashes before special characters). */
    @Volatile private var lineOkUntil = 0L
    @Volatile private var lineOkRisk = ShellGate.Risk.NORMAL   // what the approved line was; a harmless one never covers a dangerous program
    private val ignoredExit = setOf("ask", "line", "need", "setpw", "chpw", "authpw", "txneed", "txauth", "bpend", "bauth", "bdeny")
    private val tickets = HashMap<String, Long>()

    private fun key(command: String) =
        MessageDigest.getInstance("SHA-256").digest(command.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun need(cmd: String): String {
        if (!SudoAuth.isSet(context)) return "SET"
        return if (ShellGate.risk(cmd) == ShellGate.Risk.DANGEROUS || !ShellGate.isOpen()) "PW" else "OK"
    }

    @Volatile private var txOpenUntil = 0L

    private fun txNeed(cmd: String): String {
        val level = TermuxGate.level(cmd)
        if (level == TermuxGate.Level.NORMAL) return "OK"
        if (!SudoAuth.isSet(context)) return "SET"
        return if (level == TermuxGate.Level.DANGEROUS || android.os.SystemClock.elapsedRealtime() >= txOpenUntil) "PW" else "OK"
    }

    private fun allowTx(cmd: String) {
        if (TermuxGate.level(cmd) == TermuxGate.Level.DANGEROUS) synchronized(tickets) {
            val now = android.os.SystemClock.elapsedRealtime()
            tickets.entries.removeAll { it.value < now }
            tickets["tx:" + key(cmd)] = now + 10_000L
        } else txOpenUntil = android.os.SystemClock.elapsedRealtime() + ShellGate.GRACE_MS
    }

    /** A good password for [cmd]: open the window, or leave a one-use ticket for a dangerous command. */
    private fun allow(cmd: String) {
        if (ShellGate.risk(cmd) == ShellGate.Risk.DANGEROUS) synchronized(tickets) {
            val now = android.os.SystemClock.elapsedRealtime()
            tickets.entries.removeAll { it.value < now }
            tickets[key(cmd)] = now + 10_000L
        } else ShellGate.grant()
    }

    private fun takeTicket(cmd: String): Boolean = synchronized(tickets) {
        val t = tickets.remove(key(cmd)) ?: return false
        android.os.SystemClock.elapsedRealtime() < t
    }

    private fun answer(r: SudoAuth.Result) = when (r) {
        is SudoAuth.Result.Ok -> "OK"
        is SudoAuth.Result.Bad -> "NO Sorry, try again."
        is SudoAuth.Result.Locked -> "NO Too many wrong passwords; wait ${r.seconds} seconds."
        SudoAuth.Result.NotSet -> "NO No password is set yet."
    }

    private fun logQuery(args: String): String {
        val words = args.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }.map { it.replace(Regex("""['"\\]"""), "") }
        var count = 30; var all = false; var pattern: String? = null
        var i = 0
        while (i < words.size) {
            when (val w = words[i]) {
                "-a", "--all" -> all = true
                "-n" -> { count = words.getOrNull(i + 1)?.toIntOrNull() ?: 30; i++ }
                else -> pattern = if (pattern == null) w else "$pattern $w"
            }
            i++
        }
        return ShellGate.query(context, count, all, pattern)
    }

    private fun words(line: String): List<String> {
        // The client sends its arguments shell-quoted (backslashes before special characters); undo that.
        val r = ArrayList<String>(); val b = StringBuilder(); var started = false; var i = 0; var q = ' '
        while (i < line.length) {
            val ch = line[i]
            when {
                q == '\'' -> if (ch == '\'') q = ' ' else b.append(ch)
                q == '"' -> if (ch == '"') q = ' ' else if (ch == '\\' && i + 1 < line.length) b.append(line[++i]) else b.append(ch)
                ch == '\\' && i + 1 < line.length -> { b.append(line[++i]); started = true }
                ch == '\'' || ch == '"' -> { q = ch; started = true }
                ch.isWhitespace() -> if (started || b.isNotEmpty()) { r.add(b.toString()); b.setLength(0); started = false }
                else -> { b.append(ch); started = true }
            }
            i++
        }
        if (started || b.isNotEmpty()) r.add(b.toString())
        return r
    }

    /** The folder that `tx --put/--get/--ls` use inside Termux. */
    private val EXCHANGE = "mackdex-exchange"
    private val protectedNames = setOf("adb_key", "audit", ".zsh_history", ".sh_history", "selfcheck")
    private val startupNames = setOf(".zshrc", ".zshrc.local", ".zshenv", ".zprofile", ".zlogin", ".mkshrc", ".profile", ".bashrc")

    /** A path the terminal may send or receive: inside MackDex's files or cache folder, and not one of its secrets. */
    private fun allowedLocal(f: File): Boolean {
        val c = try { f.canonicalFile } catch (_: Exception) { return false }
        val roots = listOf(context.filesDir.canonicalFile, context.cacheDir.canonicalFile)
        val root = roots.firstOrNull { c.path == it.path || c.path.startsWith(it.path + "/") } ?: return false
        val rel = c.path.removePrefix(root.path).trimStart('/')
        return rel.isNotEmpty() && rel.split('/').none { it in protectedNames }
    }

    private fun goodName(n: String) = n.isNotEmpty() && n.length <= 100 && !n.startsWith(".") && Regex("""[A-Za-z0-9._ +@=,-]+""").matches(n)

    /** `--put FILE [NAME]`, `--get NAME DEST`, `--ls`: a folder shared with Termux, moved over the same one-use connection. */
    private fun exchange(args: List<String>, out: java.io.OutputStream, done: (Int) -> Unit): Boolean {
        fun say(t: String) { try { out.write(t.toByteArray()); out.flush() } catch (_: Exception) {} }
        val bridge = io.github.mackdex.termux.TermuxBridge
        when (args.firstOrNull()) {
            "--ls" -> {
                ShellGate.audit(context, "tx", "LS", EXCHANGE)
                done(bridge.stream(context, "mkdir -p ~/$EXCHANGE; ls -la ~/$EXCHANGE", out, null)); return true
            }
            "--put" -> {
                val f = File(args.getOrNull(1) ?: ""); val name = args.getOrNull(2) ?: f.name
                if (args.size < 2 || args.size > 3) { say("usage: tx --put FILE [NAME]\n"); done(2); return true }
                if (!f.isFile || !f.canRead() || !allowedLocal(f)) { say("tx: cannot send that file (it must be a readable file in MackDex's own folders, and not one of its secrets).\n"); done(1); return true }
                if (!goodName(name)) { say("tx: the name may use letters, digits and . _ - + @ = , space, and must not start with a dot.\n"); done(2); return true }
                if (f.length() > 64L * 1024 * 1024) { say("tx: files over 64 MB are not sent this way.\n"); done(1); return true }
                ShellGate.audit(context, "tx", "PUT", "${f.name} -> $name")
                val code = bridge.stream(context, "mkdir -p ~/$EXCHANGE && cat > ~/$EXCHANGE/'$name' && echo \"sent ${f.length()} bytes to ~/$EXCHANGE/$name\"", out, null, f.inputStream())
                done(code); return true
            }
            "--get" -> {
                val name = args.getOrNull(1) ?: ""; val dest = File(args.getOrNull(2) ?: "")
                if (args.size != 3) { say("usage: tx --get NAME [DEST]\n"); done(2); return true }
                if (!goodName(name)) { say("tx: that is not a valid name in the exchange folder.\n"); done(2); return true }
                if (dest.exists() || dest.name in startupNames || !allowedLocal(File(dest.parentFile, dest.name.ifEmpty { "x" }))) {
                    say("tx: will not write ${dest.name}: it exists, is a shell start-up file, or is outside MackDex's own folders.\n"); done(1); return true
                }
                val tmp = File(context.cacheDir, ".tx-get-${System.nanoTime()}")
                ShellGate.audit(context, "tx", "GET", "$name -> ${dest.name}")
                val code = try { tmp.outputStream().use { o -> bridge.stream(context, "cat -- ~/$EXCHANGE/'$name'", o, null) } } catch (e: Exception) { 127 }
                if (code == 0) { dest.parentFile?.mkdirs(); if (tmp.renameTo(dest) || (tmp.copyTo(dest, false).exists())) say("received ${dest.length()} bytes into ${dest.path}\n") else say("tx: could not save the file.\n") }
                else say(try { tmp.readText().take(400) } catch (_: Exception) { "tx: failed ($code)\n" })
                tmp.delete(); done(code); return true
            }
        }
        return false
    }

    /** `tx --bridge on|off|status`: the way from Termux back to MackDex's shell level (see BridgeServer). */
    private fun bridgeCommand(sub: String, out: java.io.OutputStream, done: (Int) -> Unit) {
        fun say(t: String) { try { out.write(t.toByteArray()); out.flush() } catch (_: Exception) {} }
        val b = io.github.mackdex.termux.BridgeServer
        when (sub) {
            "on" -> {
                val err = b.enable(context)
                if (err == null) { say("Termux bridge is on. In Termux, `mdx <command>` now asks MackDex (a window on this device, with your password) before it runs anything at shell level. `tx --bridge off` removes it.\n"); done(0) }
                else { say("tx: bridge not turned on: $err\n"); done(1) }
            }
            "off" -> { b.disable(context); say("Termux bridge is off; the mdx program and its secret are removed from Termux.\n"); done(0) }
            "status" -> { say(if (b.isEnabled(context)) "Termux bridge: on (loopback port ${b.port(context)}). Every command asks for your password.\n" else "Termux bridge: off.\n"); done(0) }
            else -> { say("usage: tx --bridge on|off|status\n"); done(2) }
        }
    }

    private fun tx(cmd: String, input: java.io.InputStream, out: java.io.OutputStream, done: (Int) -> Unit, forwardInput: Boolean = false) {
        if (cmd.startsWith("--put ") || cmd.startsWith("--get ") || cmd == "--ls") { exchange(words(cmd), out, done); return }
        if (cmd.isBlank()) { try { out.write("usage: tx <command>   run it in Termux, output live\n       tx --setup     check or finish the Termux setup\n".toByteArray()); out.flush() } catch (_: Exception) {}; done(2); return }
        val level = TermuxGate.level(cmd)
        if (level != TermuxGate.Level.NORMAL) {
            val ticket = synchronized(tickets) { val t = tickets.remove("tx:" + key(cmd)); t != null && android.os.SystemClock.elapsedRealtime() < t }
            if (!ticket && txNeed(cmd) != "OK") {
                ShellGate.audit(context, "tx", "DENIED", cmd)
                try { out.write("tx: this command needs your password; nothing was run.\n".toByteArray()); out.flush() } catch (_: Exception) {}
                done(1); return
            }
        }
        if (words(cmd).firstOrNull() == "--bridge") { bridgeCommand(words(cmd).getOrNull(1) ?: "status", out, done); return }
        // Tab completion lists folders this way many times a minute; those are not worth a line each in the log.
        val quiet = level == TermuxGate.Level.NORMAL && Regex("""ls -1Ap -- \S+""").matches(cmd)
        if (!quiet) ShellGate.audit(context, "tx", if (level == TermuxGate.Level.DANGEROUS) "RUN!" else "RUN", cmd)
        val code = try { io.github.mackdex.termux.TermuxBridge.stream(context, cmd, out, input, null, forwardInput) } catch (e: Exception) { 127 }
        if (!quiet) ShellGate.audit(context, "tx", "EXIT", "$code  $cmd")
        done(code)
    }

    private fun run(cmd: String, input: java.io.InputStream, out: java.io.OutputStream, done: (Int) -> Unit) {
        fun say(t: String) { try { out.write(t.toByteArray()); out.flush() } catch (_: Exception) {} }
        if (cmd.isBlank()) { say("usage: sudo <command>\n"); done(2); return }
        val risk = ShellGate.risk(cmd)
        if (need(cmd) != "OK" && !takeTicket(cmd)) {
            ShellGate.audit(context, "sudo", "DENIED", cmd)
            say("sudo: no valid password for this command; nothing was run.\n"); done(1); return
        }
        ShellGate.audit(context, "sudo", if (risk == ShellGate.Risk.DANGEROUS) "RUN!" else "RUN", cmd)
        val code = try {
            if (!AdbShell.isAvailable()) { say("sudo: shell access is not on (turn on the helper in MackDex).\n"); 127 }
            else {
                // Ctrl+C in the terminal ends the client, which closes this connection: stop the command too,
                // even when it is silent and would never notice a failed write.
                val handle = AdbShell.StreamHandle()
                Thread({ try { while (input.read() >= 0) { /* nothing is expected */ } } catch (_: Exception) {}; handle.cancel() },
                    "MackDex-mdx-watch").apply { isDaemon = true }.start()
                AdbShell.runStream(cmd, handle) { d, n -> out.write(d, 0, n); out.flush() }
            }
        } catch (e: IOException) { 130 }   // the terminal side went away: the command is stopped
        catch (e: Exception) { say("sudo: ${e.message}\n"); 127 }
        ShellGate.audit(context, "sudo", "EXIT", "$code  $cmd")
        done(code)
    }
}
