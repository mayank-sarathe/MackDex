package io.github.mackdex.privileged

import android.content.Context
import java.io.ByteArrayOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The password prompt of MackShell, drawn in the terminal itself like `sudo`/`login` on Linux: nothing is
 * echoed while you type, Backspace works, Ctrl+C or Ctrl+D gives up. The terminal feeds the typed bytes in
 * with [feed]; [authenticate] blocks the thread that starts the session until the person is in or out.
 */
class TerminalLogin(private val context: Context, private val user: String, private val label: String = "mackshell", private val shellLevel: Boolean = true) {
    private val typed = LinkedBlockingQueue<Int>()

    fun feed(data: ByteArray, offset: Int, count: Int) { for (i in offset until offset + count) typed.offer(data[i].toInt() and 0xff) }

    fun authenticate(say: (String) -> Unit): Boolean {
        if (!SudoAuth.isSet(context)) return create(say)
        if (shellLevel && ShellGate.isOpen()) return true
        repeat(3) {
            val pw = read(say, "[$label] password for $user: ") ?: return false
            when (val r = SudoAuth.verify(context, pw)) {
                is SudoAuth.Result.Ok -> { if (shellLevel) ShellGate.grant(); return true }
                is SudoAuth.Result.Bad -> say("Sorry, try again.\r\n")
                is SudoAuth.Result.Locked -> { say("Too many wrong passwords; wait ${r.seconds} seconds.\r\n"); return false }
                else -> return false
            }
        }
        say("$label: 3 incorrect password attempts\r\n")
        return false
    }

    private fun create(say: (String) -> Unit): Boolean {
        say("MackDex has no password yet. Create one (6 or more characters; kept only as a salted hash).\r\n")
        val a = read(say, "New password: ") ?: return false
        val b = read(say, "Retype new password: ") ?: return false
        if (a != b || a.length < SudoAuth.MIN_LENGTH || !SudoAuth.setFirst(context, a)) {
            say("The passwords differ or are too short; no password was set.\r\n"); return false
        }
        if (shellLevel) ShellGate.grant()
        return true
    }

    /** One hidden line, or null on Ctrl+C / Ctrl+D / two minutes of silence. */
    private fun read(say: (String) -> Unit, prompt: String): String? {
        say(prompt)
        val buf = ByteArrayOutputStream()
        var stars = 0   // one "*" per character typed, so the person can see the keys are being taken
        fun bytes() = buf.toByteArray()
        while (true) {
            val b = typed.poll(120, TimeUnit.SECONDS) ?: run { say("\r\n"); return null }
            when (b) {
                13, 10 -> { say("\r\n"); return bytes().toString(Charsets.UTF_8) }
                3, 4 -> { say("\r\n"); return null }
                8, 127 -> {
                    var cur = bytes()
                    if (cur.isNotEmpty()) {
                        var n = cur.size - 1
                        while (n > 0 && (cur[n].toInt() and 0xC0) == 0x80) n--   // drop a whole UTF-8 character
                        buf.reset(); buf.write(cur, 0, n)
                        if (stars > 0) { stars--; say("\b \b") }
                    }
                }
                27 -> {   // an arrow key or similar: swallow the rest of the sequence
                    val c = typed.poll(50, TimeUnit.MILLISECONDS)
                    if (c == '['.code || c == 'O'.code) while (true) {
                        val x = typed.poll(50, TimeUnit.MILLISECONDS) ?: break
                        if (x in 0x40..0x7e) break
                    }
                }
                else -> if (b >= 32 && buf.size() < 256) {
                    buf.write(b)
                    if ((b and 0xC0) != 0x80) { stars++; say("*") }   // a UTF-8 continuation byte is not a new character
                }
            }
        }
    }
}
