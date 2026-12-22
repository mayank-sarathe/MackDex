package io.github.mackdex.termux

import android.content.Context
import android.content.Intent
import io.github.mackdex.privileged.AdbShell
import io.github.mackdex.privileged.ShellGate
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The way back: a command typed in Termux (`mdx pm list packages`) can reach MackDex's shell level, but only
 * after the person approves it in a MackDex window, with the MackDex password. Off until `tx --bridge on`.
 *
 *  - It listens on 127.0.0.1 only, on a port kept in MackDex's settings.
 *  - A request carries a secret that only Termux's `~/.mackdex/bridge` file and MackDex know (any other app on the
 *    phone that connects without it is dropped without an answer).
 *  - Every command opens the approval window (command text and password). A good password covers harmless commands
 *    for five minutes; dangerous commands (rm -r, reboot, pm uninstall...) ask every single time.
 *  - One question at a time; anything else waiting is turned away. All of it is in `mdx log bridge`.
 */
object BridgeServer {
    private const val PREFS = "termux_bridge"
    private const val WINDOW_MS = ShellGate.GRACE_MS

    @Volatile private var server: ServerSocket? = null
    @Volatile private var openUntil = 0L
    private val asking = java.util.concurrent.atomic.AtomicBoolean(false)

    class Pending(val command: String, val dangerous: Boolean) {
        val latch = CountDownLatch(1)
        @Volatile var approved = false
    }
    @Volatile var pending: Pending? = null

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun isEnabled(c: Context) = prefs(c).getBoolean("on", false)
    fun port(c: Context) = prefs(c).getInt("port", 0)
    private fun token(c: Context) = prefs(c).getString("token", null)

    /** Starts listening when the bridge is switched on (called when MackDex starts and from `tx --bridge on`). */
    @Synchronized fun startIfEnabled(c: Context) {
        if (!isEnabled(c) || server != null) return
        val ctx = c.applicationContext
        val tok = token(ctx) ?: return
        val port = port(ctx)
        val s = try { ServerSocket(port, 4, InetAddress.getByName("127.0.0.1")) }
                catch (e: IOException) { ShellGate.audit(ctx, "bridge", "NOLISTEN", "port $port busy"); return }
        server = s
        Thread({
            while (!s.isClosed) {
                val sock = try { s.accept() } catch (_: Exception) { break }
                Thread({ handle(ctx, sock, tok) }, "MackDex-bridge").apply { isDaemon = true }.start()
            }
        }, "MackDex-bridge-accept").apply { isDaemon = true }.start()
    }

    @Synchronized fun stop() { try { server?.close() } catch (_: Exception) {}; server = null; openUntil = 0L }

    /** Switches it on: new secret and port, then the files in Termux. Returns an error text or null. */
    fun enable(c: Context): String? {
        val ctx = c.applicationContext
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val tok = bytes.joinToString("") { "%02x".format(it) }
        val port = (40000 + SecureRandom().nextInt(20000))
        stop()
        prefs(ctx).edit().putBoolean("on", true).putInt("port", port).putString("token", tok).apply()
        val err = installInTermux(ctx, port, tok)
        if (err != null) { disable(ctx); return err }
        startIfEnabled(ctx)
        ShellGate.audit(ctx, "bridge", "ON", "port $port")
        return null
    }

    fun disable(c: Context) {
        val ctx = c.applicationContext
        stop()
        prefs(ctx).edit().clear().apply()
        try { TermuxBridge.stream(ctx, "rm -f ~/.mackdex/bridge; if grep -q 'Installed by .tx --bridge on' \"\$PREFIX/bin/mdx\" 2>/dev/null; then rm -f \"\$PREFIX/bin/mdx\"; fi", java.io.ByteArrayOutputStream(), null) } catch (_: Exception) {}
        ShellGate.audit(ctx, "bridge", "OFF")
    }

    private val CLIENT = """#!/data/data/com.termux/files/usr/bin/bash
# mdx: run a command at Android shell level through MackDex. MackDex asks for its password in a window on the
# device each time. Installed by `tx --bridge on` in MackDex; removed by `tx --bridge off`.
f=${'$'}HOME/.mackdex/bridge
[ -r "${'$'}f" ] || { echo "mdx: not set up. In MackDex's terminal run: tx --bridge on" >&2; exit 127; }
[ ${'$'}# -gt 0 ] || { echo "usage: mdx <command>   (MackDex asks for its password; see tx --bridge)" >&2; exit 2; }
read -r port token < "${'$'}f"
if [ ${'$'}# -eq 1 ]; then cmd=${'$'}1; else cmd=${'$'}(printf '%q ' "${'$'}@"); fi
nonce=${'$'}(od -An -N8 -tx1 /dev/urandom | tr -d ' \n')
exec 3<>/dev/tcp/127.0.0.1/${'$'}port 2>/dev/null || { echo "mdx: MackDex is not answering (is MackDex running?)" >&2; exit 125; }
len=${'$'}(printf %s "${'$'}cmd" | wc -c)
printf '%s %s %s\n%s' "${'$'}token" "${'$'}nonce" "${'$'}len" "${'$'}cmd" >&3
code=125
while IFS= read -r line || [ -n "${'$'}line" ]; do
  case ${'$'}line in "${'$'}nonce:"[0-9]*) code=${'$'}{line#*:}; break;; esac
  printf '%s\n' "${'$'}line"
done <&3
exit ${'$'}code
"""

    private fun installInTermux(ctx: Context, port: Int, tok: String): String? {
        if (!TermuxBridge.isInstalled(ctx)) return "Termux is not installed."
        val sink = java.io.ByteArrayOutputStream()
        // The secret goes in over the connection, never on a command line.
        var rc = TermuxBridge.stream(ctx, "umask 077; mkdir -p ~/.mackdex && cat > ~/.mackdex/bridge", sink, null, java.io.ByteArrayInputStream("$port $tok\n".toByteArray()))
        if (rc != 0) return "Could not write to Termux (${sink.toString().trim().take(200)}). Run tx --setup first."
        val check = java.io.ByteArrayOutputStream()
        rc = TermuxBridge.stream(ctx, "if [ -e \"\$PREFIX/bin/mdx\" ] && ! grep -q 'Installed by .tx --bridge on' \"\$PREFIX/bin/mdx\"; then echo EXISTS; else cat > \"\$PREFIX/bin/mdx\" && chmod 700 \"\$PREFIX/bin/mdx\" && echo OK; fi", check, null, java.io.ByteArrayInputStream(CLIENT.toByteArray()))
        val r = check.toString().trim()
        if (r == "EXISTS") return "Termux already has a different program called mdx; remove it first."
        if (rc != 0 || r != "OK") return "Could not install the mdx program in Termux ($r)."
        return null
    }

    private fun handle(ctx: Context, s: Socket, tok: String) {
        s.use {
            try {
                s.soTimeout = 5_000
                val input = java.io.BufferedInputStream(s.getInputStream())
                val out = s.getOutputStream()
                val head = readLine(input, 200) ?: return
                val p = head.split(' ')
                if (p.size != 3) return
                if (!MessageDigest.isEqual(p[0].toByteArray(), tok.toByteArray())) return   // not our client: no answer at all
                val nonce = p[1]
                if (!Regex("[0-9a-f]{16}").matches(nonce)) return
                val len = p[2].trim().toIntOrNull() ?: return
                if (len !in 1..600) return   // the approval window shows the whole command, so nothing can hide past its end
                val cmd = ByteArray(len).also { var o = 0; while (o < len) { val n = input.read(it, o, len - o); if (n < 0) return; o += n } }
                    .toString(Charsets.UTF_8)
                s.soTimeout = 0
                var last = '\n'.code
                fun say(t: String) { try { out.write(t.toByteArray()); out.flush(); last = t.last().code } catch (_: Exception) {} }
                fun finish(code: Int) { say((if (last != '\n'.code) "\n" else "") + "$nonce:$code\n") }
                val risk = ShellGate.risk(cmd)
                val dangerous = risk == ShellGate.Risk.DANGEROUS
                if (!AdbShell.isAvailable()) { say("mdx: shell access is not on in MackDex.\n"); finish(127); return }
                val covered = false   // every command is approved on its own; nothing a script sends rides on an earlier yes
                if (!covered) {
                    if (!asking.compareAndSet(false, true)) { ShellGate.audit(ctx, "bridge", "BUSY", cmd.take(200)); say("mdx: MackDex is already asking about another command.\n"); finish(1); return }
                    say("mdx: waiting for your approval in a MackDex terminal (type the password there)...\n")
                    val ok = try { ask(ctx, cmd, dangerous) } finally { asking.set(false) }
                    if (!ok) { ShellGate.audit(ctx, "bridge", "DENIED", cmd.take(200)); say("mdx: not approved in MackDex; nothing was run.\n"); finish(1); return }
                }
                ShellGate.audit(ctx, "bridge", if (dangerous) "RUN!" else "RUN", cmd.take(400))
                val handle = AdbShell.StreamHandle()
                // The connection closing (Ctrl+C in Termux ends the client) stops the command.
                Thread({ try { while (input.read() >= 0) { } } catch (_: Exception) {}; handle.cancel() }, "MackDex-bridge-watch").apply { isDaemon = true }.start()
                val code = try { AdbShell.runStream(cmd, handle) { d, n -> out.write(d, 0, n); out.flush(); if (n > 0) last = d[n - 1].toInt() } }
                           catch (e: IOException) { 130 } catch (e: Exception) { say("mdx: ${e.message}\n"); 127 }
                ShellGate.audit(ctx, "bridge", "EXIT", "$code  ${cmd.take(200)}")
                finish(code)
            } catch (_: Exception) {}
        }
    }

    /** Puts the command up for approval and waits up to two minutes for `mdx approve` in a MackDex terminal. */
    private fun ask(ctx: Context, cmd: String, dangerous: Boolean): Boolean {
        val p = Pending(cmd, dangerous)
        pending = p
        try {
            // The password is asked inside a MackDex terminal, like sudo: a new window opens and types `mdx approve`
            // (or run it in any MackDex terminal you already have open).
            ctx.startActivity(Intent(ctx, io.github.mackdex.activities.TerminalActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK).putExtra("bridge_approve", true))
            p.latch.await(120, TimeUnit.SECONDS)
        } catch (_: Exception) {}
        finally { if (pending === p) pending = null }
        return p.approved
    }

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
}
