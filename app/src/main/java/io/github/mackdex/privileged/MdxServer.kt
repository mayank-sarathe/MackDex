package io.github.mackdex.privileged

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors

/**
 * The other end of `sudo` and `mdx` in MackDex's normal terminal. The shell there runs with MackDex's
 * own permissions; `sudo pm list packages` makes it call this server, which asks the person (the
 * [Host]), and only on a yes runs the command at shell level through the helper and streams the output
 * back. A fresh random token per terminal window is handed to that window's shell through its
 * environment, so another app that finds the loopback port still cannot use it.
 */
class MdxServer(private val context: Context, private val host: Host) {
    interface Host {
        /** Asks the person; blocks (not on the main thread) until they answer. */
        fun consent(command: String, risk: ShellGate.Risk): Boolean
        fun openShell()
    }

    private val token = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "MackDex-mdx").apply { isDaemon = true } }
    private val ask = Any()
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
                val exitFile = File(if (verb == "ask" || verb == "line") "${context.cacheDir.path}/ignored" else parts[2])
                val cache = context.cacheDir.canonicalFile
                if (!exitFile.canonicalFile.path.startsWith(cache.path + "/")) return   // only a file in MackDex's cache
                val cmd = ByteArray(len).also { var o = 0; while (o < len) { val n = input.read(it, o, len - o); if (n < 0) return; o += n } }
                    .toString(Charsets.UTF_8)
                c.soTimeout = 0

                fun say(t: String) { out.write(t.toByteArray()); out.flush() }
                fun done(code: Int) { try { exitFile.writeText(code.toString()) } catch (_: Exception) {} }

                when (verb) {
                    "log" -> { say(logQuery(cmd) + "\n"); done(0) }
                    "ask", "line" -> {
                        // From inside MackShell: may this command run? "ask" comes from the wrappers, "line" from the
                        // zsh hook that sees whatever was typed, full paths included. The answer is one word.
                        val risk = ShellGate.risk(cmd)
                        val now = android.os.SystemClock.elapsedRealtime()
                        // A typed line the person just approved also covers the programs it starts (settings runs cmd settings).
                        val pre = verb == "ask" && now < lineOkUntil
                        val yes = pre || synchronized(ask) { host.consent(cmd, risk) }
                        if (!pre && (risk == ShellGate.Risk.DANGEROUS || !yes)) ShellGate.audit(context, "mackshell", if (yes) "ALLOWED!" else "REFUSED", cmd)
                        if (yes && verb == "line") lineOkUntil = android.os.SystemClock.elapsedRealtime() + 6_000L
                        say(if (yes) "OK\n" else "NO\n")
                    }
                    "forget" -> { ShellGate.forget(); say("mdx: confirmation forgotten; the next command asks again.\n"); ShellGate.audit(context, "sudo", "FORGET"); done(0) }
                    "shell" -> { host.openShell(); done(0) }
                    "run" -> run(cmd, input, out, ::done)
                }
            } catch (_: Exception) {}
        }
    }

    /** `mdx log [-a] [-n N] [word]`: arguments arrive shell-quoted (backslashes before special characters). */
    @Volatile private var lineOkUntil = 0L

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

    private fun run(cmd: String, input: java.io.InputStream, out: java.io.OutputStream, done: (Int) -> Unit) {
        fun say(t: String) { try { out.write(t.toByteArray()); out.flush() } catch (_: Exception) {} }
        if (cmd.isBlank()) { say("usage: sudo <command>\n"); done(2); return }
        val risk = ShellGate.risk(cmd)
        val yes = synchronized(ask) { host.consent(cmd, risk) }
        if (!yes) {
            ShellGate.audit(context, "sudo", "DENIED", cmd)
            say("sudo: not confirmed; nothing was run.\n"); done(1); return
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
