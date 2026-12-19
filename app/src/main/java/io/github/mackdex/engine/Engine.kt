package io.github.mackdex.engine

import android.content.Context
import java.net.InetSocketAddress
import java.net.Socket
import android.os.IBinder
import android.os.IInterface
import android.os.Parcel
import android.os.Process
import android.util.Log
import io.github.mackdex.privileged.AdbShell
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileDescriptor

/** The app's side of the helper process: starts it through the built-in adb connection and talks to it. */
object Engine {
    private const val TAG = "MackDex/Engine"
    const val SHELL_UID = 2000

    @Volatile private var appContext: Context? = null
    @Volatile private var lastPing = 0L
    @Volatile private var lastAlive = false
    private val readyListeners = ArrayList<() -> Unit>()

    fun addReadyListener(l: () -> Unit) { synchronized(readyListeners) { readyListeners.add(l) } }

    /** True when the helper answers. Cached for a couple of seconds. */
    fun isRunning(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastPing < 2_000) return lastAlive
        lastAlive = try { loopback { connect().use { s -> DataOutputStream(s.getOutputStream()).apply { writeInt(EngineMain.OP_PING); flush() }; DataInputStream(s.getInputStream()).readInt() == 1 } } } catch (e: Exception) { false }
        lastPing = now
        return lastAlive
    }

    /**
     * The window code calls into the helper from the main thread. These are loopback calls answered in a
     * millisecond or two, the same cost as the binder calls they replace, so StrictMode is told so.
     */
    private inline fun <T> loopback(block: () -> T): T {
        val old = android.os.StrictMode.getThreadPolicy()
        android.os.StrictMode.setThreadPolicy(android.os.StrictMode.ThreadPolicy.Builder(old).permitNetwork().build())
        try { return block() } finally { android.os.StrictMode.setThreadPolicy(old) }
    }

    private fun prefs() = appContext?.getSharedPreferences("engine", Context.MODE_PRIVATE)

    /** Opens a connection and sends the secret token; the first thing the helper expects. */
    private fun connect(): Socket {
        val p = prefs() ?: throw IllegalStateException("Engine not initialised")
        val port = p.getInt("port", 0); val token = p.getString("token", null) ?: throw IllegalStateException("no token")
        return Socket().apply {
            tcpNoDelay = true
            connect(InetSocketAddress("127.0.0.1", port), 500)
            soTimeout = 4_000
            DataOutputStream(getOutputStream()).apply { writeUTF(token); flush() }
        }
    }

    /** Starts the helper if needed. Blocks; run off the main thread. Needs the built-in adb connection. */
    fun ensureStarted(context: Context): Boolean {
        appContext = context.applicationContext
        if (isRunning()) return true
        if (!AdbShell.connectNow(context)) return false
        val apk = context.applicationInfo.sourceDir
        val rnd = java.security.SecureRandom()
        val port = 41000 + rnd.nextInt(10000)
        val token = java.math.BigInteger(128, rnd).toString(16).padStart(32, '0')
        prefs()!!.edit().putInt("port", port).putString("token", token).apply()
        lastPing = 0
        // A helper from an earlier start (different token) may still be running: stop it first.
        AdbShell.run("pkill -f io.github.mackdex.engine.EngineMain", 3_000)
        AdbShell.run(
            "CLASSPATH=$apk nohup setsid app_process /system/bin --nice-name=mackdex_engine " +
                    "io.github.mackdex.engine.EngineMain $port $token >/data/local/tmp/mackdex_engine.log 2>&1 &", 5_000
        )
        repeat(20) {
            Thread.sleep(250)
            lastPing = 0
            if (isRunning()) {
                Log.i(TAG, "Helper started")
                synchronized(readyListeners) { readyListeners.toList() }.forEach { it() }
                return true
            }
        }
        Log.w(TAG, "Helper did not start; see /data/local/tmp/mackdex_engine.log")
        return false
    }

    /** The running tasks, rebuilt from the fields the helper sends. Null if the helper cannot be reached. */
    fun tasks(max: Int): List<android.app.ActivityManager.RunningTaskInfo>? = try { loopback {
        connect().use { s ->
            val out = DataOutputStream(s.outputStream); out.writeInt(EngineMain.OP_TASKS); out.writeInt(max); out.flush()
            val input = DataInputStream(s.inputStream)
            val n = input.readInt()
            if (n < 0) return@loopback null
            val result = ArrayList<android.app.ActivityManager.RunningTaskInfo>(n)
            repeat(n) {
                val info = android.app.ActivityManager.RunningTaskInfo()
                val c = android.app.ActivityManager.RunningTaskInfo::class.java
                val id = input.readInt()
                val base = android.content.ComponentName.unflattenFromString(input.readUTF())
                val top = android.content.ComponentName.unflattenFromString(input.readUTF())
                val running = input.readBoolean(); val activities = input.readInt(); val mode = input.readInt()
                set(info, "taskId", id); set(info, "id", id)
                set(info, "baseActivity", base); set(info, "topActivity", top)
                set(info, "isRunning", running); set(info, "numActivities", activities)
                try {
                    val conf = c.getField("configuration").get(info)
                    val wc = conf.javaClass.getField("windowConfiguration").get(conf)
                    wc.javaClass.getMethod("setWindowingMode", Int::class.javaPrimitiveType).invoke(wc, mode)
                } catch (e: Throwable) { Log.w(TAG, "windowing mode not set", e) }
                result.add(info)
            }
            result
        }
    } } catch (e: Exception) { Log.w(TAG, "tasks failed", e); null }

    private fun set(target: Any, field: String, value: Any?) {
        try { target.javaClass.getField(field).set(target, value) } catch (e: Throwable) { Log.w(TAG, "cannot set $field", e) }
    }

    /** A JPEG of the task's last picture, or null. */
    fun snapshot(taskId: Int): ByteArray? = try { loopback {
        connect().use { s ->
            val out = DataOutputStream(s.outputStream); out.writeInt(EngineMain.OP_SNAPSHOT); out.writeInt(taskId); out.flush()
            val n = DataInputStream(s.inputStream).let { i -> val len = i.readInt(); if (len > 0) ByteArray(len).also { b -> i.readFully(b) } else null }
            n
        }
    } } catch (e: Exception) { Log.w(TAG, "snapshot failed", e); null }

    /** A binder for [service] that sends every call through the helper, which makes it as the shell user. */
    fun binderFor(service: String): IBinder = RemoteBinder(service)

    private class RemoteBinder(private val service: String) : IBinder {
        override fun getInterfaceDescriptor(): String? = null
        override fun pingBinder() = isRunning()
        override fun isBinderAlive() = isRunning()
        override fun queryLocalInterface(descriptor: String): IInterface? = null
        override fun dump(fd: FileDescriptor, args: Array<out String>?) {}
        override fun dumpAsync(fd: FileDescriptor, args: Array<out String>?) {}
        override fun linkToDeath(recipient: IBinder.DeathRecipient, flags: Int) {}
        override fun unlinkToDeath(recipient: IBinder.DeathRecipient, flags: Int) = true

        override fun transact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = loopback {
            val bytes = data.marshall()
            connect().use { s ->
                val out = DataOutputStream(s.outputStream)
                out.writeInt(EngineMain.OP_TRANSACT); out.writeUTF(service); out.writeInt(code); out.writeInt(flags)
                out.writeInt(bytes.size); out.write(bytes); out.flush()
                val input = DataInputStream(s.inputStream)
                when (input.readInt()) {
                    0 -> {
                        val ok = input.readBoolean()
                        val replyBytes = ByteArray(input.readInt()).also { input.readFully(it) }
                        if (reply != null) { reply.unmarshall(replyBytes, 0, replyBytes.size); reply.setDataPosition(0) }
                        return@loopback ok
                    }
                    1 -> throw android.os.RemoteException(input.readUTF())
                    else -> throw android.os.RemoteException("service $service not found")
                }
            }
        }
    }
}
