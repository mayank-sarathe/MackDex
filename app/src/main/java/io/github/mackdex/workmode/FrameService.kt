package io.github.mackdex.workmode

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.preference.PreferenceManager
import io.github.mackdex.privileged.AdbShell

/**
 * Screen frames for the standalone MackDex Browser (see docs/BROWSER_IPC.md for the full contract).
 *
 * The browser binds to this service and asks, with [MSG_OPEN], for a stream of the screen. MackDex's helper (the
 * built-in adb engine) runs `screenrecord` and pours raw H.264 (Annex-B) into a pipe whose read end is sent back.
 *
 * Three independent gates, all of which must hold, or the answer is [MSG_DENIED] and nothing is captured:
 *  1. the platform: the service demands a signature-level permission ([PERMISSION]), so only apps signed with
 *     MackDex's own certificate can even bind;
 *  2. the caller: its uid must belong to [WorkMode.BROWSER_PACKAGE] and that package's certificate must equal
 *     MackDex's (checked here on every message; onBind cannot know the caller);
 *  3. the user: Settings > Work Mode > "Let MackDex Browser share the screen" must be on (off by default).
 * One stream at a time. The stream ends when the browser sends [MSG_CLOSE], closes the pipe, or dies.
 */
class FrameService : Service() {
    companion object {
        const val PERMISSION = "io.github.mackdex.permission.SCREEN_FRAMES"
        const val ACTION = "io.github.mackdex.action.SCREEN_FRAMES"
        const val PREF_ALLOW = "work_mode_allow_frames"
        const val MSG_OPEN = 1      // client -> service; replyTo = client messenger; data: "width","height","bitrate" (optional)
        const val MSG_OPENED = 2    // service -> client; data: "pfd" (ParcelFileDescriptor, read end), "width","height"
        const val MSG_DENIED = 3    // service -> client; arg1 = DENY_*
        const val MSG_CLOSE = 4     // client -> service
        const val MSG_ENDED = 5     // service -> client; arg1 = END_*
        const val DENY_CALLER = 1; const val DENY_SWITCH_OFF = 2; const val DENY_HELPER = 3; const val DENY_BUSY = 4; const val DENY_BAD_REQUEST = 5
        const val END_CLOSED = 1; const val END_CAPTURE_FAILED = 2
        private const val TAG = "MackDex/Frames"
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var active: Session? = null

    private class Session(val handle: AdbShell.StreamHandle, val sink: ParcelFileDescriptor, val client: Messenger?) {
        var death: IBinder.DeathRecipient? = null
    }

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            val uid = m.sendingUid
            when (m.what) {
                MSG_OPEN -> open(m, uid)
                MSG_CLOSE -> if (callerOk(uid)) endSession(END_CLOSED, notify = false)
                else -> {}
            }
        }
    })

    // The caller cannot be identified here (Binder.getCallingUid() inside onBind is the system server). The signature
    // permission on the service keeps every other app out; each message is checked again by sendingUid in handleMessage.
    override fun onBind(intent: Intent?): IBinder? { Log.i(TAG, "bound"); return messenger.binder }

    override fun onDestroy() { endSession(END_CLOSED, notify = false); super.onDestroy() }

    /** The uid belongs to the MackDex Browser package, and that package carries MackDex's certificate. */
    private fun callerOk(uid: Int): Boolean {
        val pm = packageManager
        val pkgs = pm.getPackagesForUid(uid) ?: return false
        if (WorkMode.BROWSER_PACKAGE !in pkgs) return false
        return pm.checkSignatures(packageName, WorkMode.BROWSER_PACKAGE) == PackageManager.SIGNATURE_MATCH &&
            pm.checkSignatures(uid, Process_myUid()) == PackageManager.SIGNATURE_MATCH
    }

    @Suppress("FunctionName") private fun Process_myUid() = android.os.Process.myUid()

    private fun deny(to: Messenger?, reason: Int) {
        Log.i(TAG, "denied: $reason")
        try { to?.send(Message.obtain(null, MSG_DENIED, reason, 0)) } catch (_: Exception) {}
    }

    private fun open(m: Message, uid: Int) {
        val to = m.replyTo
        Log.i(TAG, "open requested by uid $uid")
        if (!callerOk(uid)) { Log.w(TAG, "refused uid $uid"); return deny(to, DENY_CALLER) }
        if (!PreferenceManager.getDefaultSharedPreferences(this).getBoolean(PREF_ALLOW, false)) return deny(to, DENY_SWITCH_OFF)
        if (active != null) return deny(to, DENY_BUSY)
        val d = m.data
        val w = d.getInt("width", 1280).coerceIn(320, 1920)
        val h = d.getInt("height", 800).coerceIn(200, 1200)
        val bit = d.getInt("bitrate", 3_000_000).coerceIn(500_000, 8_000_000)
        val pipe = try { ParcelFileDescriptor.createPipe() } catch (_: Exception) { return deny(to, DENY_BAD_REQUEST) }
        val handle = AdbShell.StreamHandle()
        val session = Session(handle, pipe[1], to)
        active = session
        // If the browser dies without sending MSG_CLOSE, stop screenrecord and free the pipe at once.
        val recipient = IBinder.DeathRecipient { main.post { if (active === session) { Log.i(TAG, "client died"); endSession(END_CLOSED, notify = false) } } }
        try { to?.binder?.linkToDeath(recipient, 0); session.death = recipient }
        catch (_: Exception) { active = null; try { pipe[0].close(); pipe[1].close() } catch (_: Exception) {}; return deny(to, DENY_CALLER) }
        Log.i(TAG, "stream started for $uid (${w}x$h, $bit bit/s)")
        val reply = Message.obtain(null, MSG_OPENED).apply { data = Bundle().apply { putParcelable("pfd", pipe[0]); putInt("width", w); putInt("height", h) } }
        try { to?.send(reply) } catch (_: Exception) { endSession(END_CLOSED, false); return } finally { try { pipe[0].close() } catch (_: Exception) {} }
        Thread {
            var failed = false
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(session.sink).use { out ->
                    // screenrecord stops after its time limit; start it again until the browser closes the stream.
                    while (active === session && !handle.cancelled) {
                        AdbShell.runStream("screenrecord --output-format=h264 --size ${w}x$h --bit-rate $bit --time-limit 170 -", handle) { buf, len -> out.write(buf, 0, len) }
                    }
                }
            } catch (e: Exception) { failed = !handle.cancelled; Log.i(TAG, "stream ended: $e") }
            main.post { if (active === session) endSession(if (failed) END_CAPTURE_FAILED else END_CLOSED, notify = true) }
        }.apply { isDaemon = true; name = "mdx-frames" }.start()
    }

    private fun endSession(why: Int, notify: Boolean) {
        val s = active ?: return
        active = null
        s.death?.let { try { s.client?.binder?.unlinkToDeath(it, 0) } catch (_: Exception) {} }
        s.handle.cancel()
        try { s.sink.close() } catch (_: Exception) {}
        if (notify) try { s.client?.send(Message.obtain(null, MSG_ENDED, why, 0)) } catch (_: Exception) {}
        Log.i(TAG, "stream closed ($why)")
    }
}
