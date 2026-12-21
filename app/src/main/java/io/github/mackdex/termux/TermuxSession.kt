package io.github.mackdex.termux

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.termux.terminal.TerminalSession
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * A full interactive Termux shell inside a MackDex terminal tab. Termux runs a small script (through the same
 * "run command" service as `tx`) that starts the shell on a pseudo-terminal of its own (`script`, from util-linux)
 * and relays it over two loopback connections guarded by a random nonce: one carries the keystrokes and the
 * screen, the other carries window-size changes and the close request. Resizing, Ctrl+C, colours and full-screen
 * programs behave as in Termux itself, because the far side is a real pty.
 */
class TermuxSession(private val context: Context) : TerminalSession.Transport {
    @Volatile private var data: Socket? = null
    @Volatile private var ctl: Socket? = null
    @Volatile private var closed = false
    // resize() and close() arrive on the UI thread, where network writes are not allowed.
    private val control = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "MackDex-termux-ctl").apply { isDaemon = true } }

    private fun notice(sink: TerminalSession.Sink, text: String) { val b = (text.replace("\n", "\r\n")).toByteArray(); sink.output(b, b.size) }

    override fun start(columns: Int, rows: Int, sink: TerminalSession.Sink) {
        val c = context
        if (!TermuxBridge.isInstalled(c)) { notice(sink, "Termux is not installed. Open the Termux page from the terminal menu.\n"); sink.exited(127); return }
        if (!TermuxBridge.hasPermission(c)) { notice(sink, "MackDex may not run commands in Termux yet. Open the Termux page from the terminal menu.\n"); sink.exited(126); return }
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        try {
            val port = server.localPort
            val d = '$'
            // $1 columns, $2 rows. The shell is "login", what Termux itself starts. Resizing sets the pty's window
            // size from outside, which makes the kernel send SIGWINCH to the shell's foreground job.
            val script = """
                exec 3<>/dev/tcp/127.0.0.1/$port || exit 125
                echo "$nonce out" >&3
                exec 4<>/dev/tcp/127.0.0.1/$port || exit 125
                echo "$nonce ctl" >&4
                dir=${d}(mktemp -d) || exit 125
                export TERM=xterm-256color COLORTERM=truecolor LANG=en_US.UTF-8
                # Job control, so the background jobs below get normal signal handling: a job started by a script
                # without it ignores SIGINT, and Ctrl+C would never stop anything inside the shell.
                set -m
                script -qfec "echo \${d}\${d} > ${d}dir/pid; tty > ${d}dir/tty; stty cols ${d}1 rows ${d}2; exec ${d}PREFIX/bin/login" /dev/null <&3 >&3 2>&1 &
                s=${d}!
                (
                  while IFS= read -r l <&4; do
                    case ${d}l in
                      "size "*) set -- ${d}l; t=${d}(cat ${d}dir/tty 2>/dev/null); [ -n "${d}t" ] && stty -F "${d}t" cols "${d}2" rows "${d}3" 2>/dev/null;;
                      close) break;;
                    esac
                  done
                  kill -TERM ${d}s 2>/dev/null; sleep 1
                  p=${d}(cat ${d}dir/pid 2>/dev/null); [ -n "${d}p" ] && kill -HUP -- -"${d}p" 2>/dev/null
                ) &
                w=${d}!
                wait ${d}s; c=${d}?
                kill ${d}w 2>/dev/null; rm -rf "${d}dir"
                exec 3>&- 4>&-
                exec 5<>/dev/tcp/127.0.0.1/$port && echo "$nonce exit ${d}c" >&5
            """.trimIndent()
            val intent = Intent("com.termux.RUN_COMMAND")
                .setComponent(ComponentName(TermuxBridge.PKG, "com.termux.app.RunCommandService"))
                .putExtra("com.termux.RUN_COMMAND_PATH", TermuxBridge.BASH)
                .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", script, "mdx-session", columns.toString(), rows.toString()))
                .putExtra("com.termux.RUN_COMMAND_WORKDIR", TermuxBridge.HOME)
                .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            try { c.startForegroundService(intent) }
            catch (e: Exception) { notice(sink, "Could not reach Termux (${e.javaClass.simpleName}). Open the Termux page from the terminal menu.\n"); sink.exited(126); return }

            val out = TermuxBridge.acceptWith(server, nonce, "out", TermuxBridge.START_TIMEOUT_MS)?.first
            val control = if (out != null) TermuxBridge.acceptWith(server, nonce, "ctl", 5_000)?.first else null
            if (out == null || control == null) {
                try { out?.close() } catch (_: Exception) {}
                notice(sink, "Termux did not answer. Open Termux once, make sure allow-external-apps is on, then try again.\n(The Termux page in the terminal menu checks each step.)\n")
                sink.exited(125); return
            }
            data = out; ctl = control
            if (closed) { shutdown(); sink.exited(130); return }
            val buf = ByteArray(8192)
            try {
                val ins = out.getInputStream()
                while (true) { val n = ins.read(buf); if (n < 0) break; sink.output(buf, n) }
            } catch (_: IOException) { /* closed */ }
            val code = if (closed) 0 else TermuxBridge.acceptWith(server, nonce, "exit", 4_000)?.let { (s, line) ->
                try { s.close() } catch (_: Exception) {}
                line.substringAfter("$nonce exit", "").trim().toIntOrNull()
            } ?: 0
            sink.exited(code)
        } finally {
            try { server.close() } catch (_: Exception) {}
            shutdown()
        }
    }

    override fun write(data: ByteArray, offset: Int, count: Int) {
        val s = this.data ?: return
        try { s.getOutputStream().apply { write(data, offset, count); flush() } } catch (_: IOException) {}
    }

    override fun resize(columns: Int, rows: Int) {
        val s = ctl ?: return
        try { control.execute { try { s.getOutputStream().apply { write("size $columns $rows\n".toByteArray()); flush() } } catch (_: Exception) {} } } catch (_: java.util.concurrent.RejectedExecutionException) {}
    }

    override fun close() {
        closed = true
        // Ask the far side to stop the shell, give it a moment, then drop the connections.
        control.execute {
            try { ctl?.getOutputStream()?.apply { write("close\n".toByteArray()); flush() } } catch (_: Exception) {}
            try { Thread.sleep(1500) } catch (_: InterruptedException) {}
            shutdown()
            control.shutdown()
        }
    }

    private fun shutdown() {
        try { data?.close() } catch (_: Exception) {}
        try { ctl?.close() } catch (_: Exception) {}
    }
}
