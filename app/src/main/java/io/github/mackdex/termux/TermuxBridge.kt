package io.github.mackdex.termux

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import io.github.mackdex.privileged.AdbShell
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * Talks to Termux so that `tx <command>` in MackDex's terminal can run a command there and show its output
 * as it arrives. Termux's own "run command" service has no live output, so the command is wrapped: the script
 * Termux runs connects back to a one-use loopback listener here (guarded by a random nonce), sends the output
 * through it, and reports the exit code on a second connection. Closing the terminal side stops the command.
 *
 * Nothing leaves the phone. Termux only obeys another app when the person has switched on
 * "allow-external-apps" in Termux and Android has granted MackDex the RUN_COMMAND permission; the setup page
 * (and MackDex's shell access, for the two steps it can do) walks through both.
 */
object TermuxBridge {
    const val PKG = "com.termux"
    const val PERM = "com.termux.permission.RUN_COMMAND"
    internal const val BASH = "/data/data/com.termux/files/usr/bin/bash"
    internal const val HOME = "/data/data/com.termux/files/home"
    internal const val START_TIMEOUT_MS = 25_000

    /** The one line to paste into Termux when MackDex cannot do it itself. */
    const val ENABLE_COMMAND = "mkdir -p ~/.termux && echo 'allow-external-apps = true' >> ~/.termux/termux.properties"

    fun isInstalled(c: Context) = try { c.packageManager.getPackageInfo(PKG, 0); true } catch (_: Exception) { false }
    fun version(c: Context): String? = try { c.packageManager.getPackageInfo(PKG, 0).versionName } catch (_: Exception) { null }
    fun hasPermission(c: Context) = c.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED

    /** Grants MackDex the RUN_COMMAND permission through its own shell access (what `adb shell pm grant` does). */
    fun grantPermission(c: Context): Boolean = try {
        if (!AdbShell.isAvailable()) false else { AdbShell.run("pm grant ${c.packageName} $PERM", 8_000); hasPermission(c) }
    } catch (_: Exception) { false }

    /** Official GitHub builds of Termux can be entered by the shell user (`run-as`); store builds cannot. */
    fun canEditTermux(): Boolean = try { AdbShell.isAvailable() && AdbShell.run("run-as $PKG id", 6_000).exitOk } catch (_: Exception) { false }

    /** Switches on allow-external-apps in Termux's properties through `run-as`; false when that is not possible. */
    fun enableExternalApps(): Boolean = try {
        if (!canEditTermux()) false else {
            val f = "files/home/.termux/termux.properties"
            val script = "mkdir -p files/home/.termux; touch $f; grep -v '^allow-external-apps' $f > $f.new; " +
                "echo 'allow-external-apps = true' >> $f.new; mv $f.new $f"
            val ok = AdbShell.run("run-as $PKG sh -c \"$script\"", 8_000).exitOk
            // Termux reads its properties when it starts.
            if (ok) AdbShell.run("am force-stop $PKG", 5_000)
            ok
        }
    } catch (_: Exception) { false }

    /** Takes allow-external-apps out of Termux's properties again (the reverse of [enableExternalApps]). */
    fun disableExternalApps(): Boolean = try {
        if (!canEditTermux()) false else {
            val f = "files/home/.termux/termux.properties"
            val ok = AdbShell.run("run-as $PKG sh -c \"if [ -f $f ]; then grep -v '^allow-external-apps' $f > $f.new; mv $f.new $f; fi; true\"", 8_000).exitOk
            if (ok) AdbShell.run("am force-stop $PKG", 5_000)
            ok
        }
    } catch (_: Exception) { false }

    /** Takes the permission away. Android restarts MackDex when it does, so call this last. */
    fun revokePermission(c: Context): Boolean = try {
        if (!AdbShell.isAvailable()) false else { AdbShell.run("pm revoke ${c.packageName} $PERM", 8_000); true }
    } catch (_: Exception) { false }

    class Probe(val ok: Boolean, val message: String)

    /** Runs a harmless command in Termux and says what happened, in words the setup page can show. */
    fun probe(c: Context): Probe {
        if (!isInstalled(c)) return Probe(false, "Termux is not installed.")
        if (!hasPermission(c)) return Probe(false, "MackDex does not have the permission to run commands in Termux yet.")
        val t0 = System.currentTimeMillis()
        val buf = java.io.ByteArrayOutputStream()
        val code = stream(c, "echo mdx-ok", buf, null)
        val text = buf.toString("UTF-8").trim()
        return if (code == 0 && text.contains("mdx-ok")) Probe(true, "Termux answered in ${System.currentTimeMillis() - t0} ms.")
        else Probe(false, text.ifEmpty { "No answer from Termux (code $code)." })
    }

    /**
     * Runs [command] in Termux (as `bash -c`), copying its output to [out] as it arrives. [input] is the client's
     * connection: when it ends the command is stopped. Returns the command's exit code, or 125-127 for a failure
     * before it started (an explanation is written to [out]).
     */
    fun stream(c: Context, command: String, out: OutputStream, input: InputStream?, stdin: InputStream? = null, forwardInput: Boolean = false): Int {
        fun say(t: String) { try { out.write(t.toByteArray()); out.flush() } catch (_: Exception) {} }
        if (!isInstalled(c)) { say("tx: Termux is not installed. Run tx --setup.\n"); return 127 }
        if (!hasPermission(c)) { say("tx: MackDex may not run commands in Termux yet. Run tx --setup.\n"); return 126 }
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        try {
            val port = server.localPort
            val d = '$'
            // $1 is the user's command. It runs in its own process group so that "stop" can end all of it.
            // With [stdin] (a file being sent) the command reads it from the same connection, which the sender ends
            // with a half-close; there is no "stop" line then, because the file bytes would be mistaken for it.
            val feed = stdin != null
            // With [forwardInput] the person's typing reaches the command: a second connection ("in") is its stdin.
            val script = """
                exec 3<>/dev/tcp/127.0.0.1/$port || exit 125
                echo "$nonce out" >&3
                ${if (forwardInput) "exec 4<>/dev/tcp/127.0.0.1/$port || exit 125\n                echo \"$nonce in\" >&4" else ""}
                set -m
                bash -c "${d}1" ${if (feed) "<&3" else if (forwardInput) "<&4" else "</dev/null"} >&3 2>&1 &
                p=${d}!
                ${if (feed) "w=${d}p" else "( read -r _ <&3; kill -TERM -- -${d}p 2>/dev/null; sleep 2; kill -KILL -- -${d}p 2>/dev/null ) &\n                w=${d}!"}
                wait ${d}p; c=${d}?
                kill ${d}w 2>/dev/null
                exec 3>&- 4>&-
                exec 6<>/dev/tcp/127.0.0.1/$port && echo "$nonce exit ${d}c" >&6
            """.trimIndent()
            val intent = Intent("com.termux.RUN_COMMAND")
                .setComponent(ComponentName(PKG, "com.termux.app.RunCommandService"))
                .putExtra("com.termux.RUN_COMMAND_PATH", BASH)
                .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", script, "mdx-tx", command))
                .putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME)
                .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            try { c.startForegroundService(intent) }
            catch (e: SecurityException) { say("tx: Android refused (permission). Run tx --setup.\n"); return 126 }
            catch (e: Exception) { say("tx: could not reach Termux (${e.javaClass.simpleName}). Open Termux once, then try again.\n"); return 126 }

            val data = acceptWith(server, nonce, "out", START_TIMEOUT_MS)?.first
            if (data == null) {
                say("tx: Termux did not answer in ${START_TIMEOUT_MS / 1000} s. Open Termux once, make sure allow-external-apps is on, and let it run in the background. Run tx --setup to check each step.\n")
                return 125
            }
            val inSock: Socket? = if (forwardInput) acceptWith(server, nonce, "in", 4_000)?.first else null
            data.use { s ->
                if (forwardInput && input != null) Thread({
                    // Lines from the client: "i <base64>" is typed input, "e" is end of input. The client going away
                    // (Ctrl+C ends it) stops the command.
                    try {
                        val dec = java.util.Base64.getDecoder()
                        val sink = inSock?.getOutputStream()
                        while (true) {
                            val line = readLineFrom(input, 24_000) ?: break
                            if (line.startsWith("i ")) { try { sink?.write(dec.decode(line.substring(2))); sink?.flush() } catch (_: Exception) {} }
                            else if (line == "e") { try { inSock?.shutdownOutput() } catch (_: Exception) {} }
                        }
                    } catch (_: Exception) {}
                    try { s.getOutputStream().apply { write("stop\n".toByteArray()); flush() } } catch (_: Exception) {}
                }, "MackDex-tx-input").apply { isDaemon = true }.start()
                else if (stdin != null) Thread({
                    try { stdin.use { it.copyTo(s.getOutputStream(), 32 * 1024) }; s.shutdownOutput() } catch (_: Exception) { try { s.close() } catch (_: Exception) {} }
                }, "MackDex-tx-send").apply { isDaemon = true }.start()
                // Ctrl+C in the terminal ends the client connection: tell the script to stop the command.
                else if (input != null) Thread({
                    try { while (input.read() >= 0) { /* nothing is expected */ } } catch (_: Exception) {}
                    try { s.getOutputStream().apply { write("stop\n".toByteArray()); flush() } } catch (_: Exception) {}
                }, "MackDex-tx-watch").apply { isDaemon = true }.start()
                val buf = ByteArray(8192)
                val ins = s.getInputStream()
                try {
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); out.flush()
                    }
                } catch (e: java.io.IOException) {
                    // The terminal side went away (write failed): stop the command.
                    try { s.getOutputStream().apply { write("stop\n".toByteArray()); flush() } } catch (_: Exception) {}
                    return 130
                }
            }
            try { inSock?.close() } catch (_: Exception) {}
            val (exit, line) = acceptWith(server, nonce, "exit", 4_000) ?: return 1
            try { exit.close() } catch (_: Exception) {}
            return line.substringAfter("$nonce exit", "").trim().toIntOrNull() ?: 1
        } finally { try { server.close() } catch (_: Exception) {} }
    }

    private fun readLineFrom(input: InputStream, max: Int): String? {
        val b = java.io.ByteArrayOutputStream()
        while (b.size() <= max) {
            val x = input.read()
            if (x < 0) return null
            if (x == '\n'.code) return b.toString("UTF-8")
            b.write(x)
        }
        return null
    }

    /** Waits for a connection whose first line is "<nonce> <kind>[ ...]"; anything else (stray, wrong nonce) is dropped. */
    internal fun acceptWith(server: ServerSocket, nonce: String, kind: String, timeoutMs: Int): Pair<Socket, String>? {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = (end - System.currentTimeMillis()).toInt()
            if (left <= 0) return null
            server.soTimeout = left
            val s = try { server.accept() } catch (_: Exception) { return null }
            try {
                s.soTimeout = 3_000
                val first = StringBuilder()
                val ins = s.getInputStream()
                while (first.length < 80) { val b = ins.read(); if (b < 0 || b == '\n'.code) break; first.append(b.toChar()) }
                s.soTimeout = 0
                val line = first.toString()
                if (line == "$nonce $kind" || line.startsWith("$nonce $kind ")) return s to line
            } catch (_: Exception) {}
            try { s.close() } catch (_: Exception) {}
        }
    }
}
