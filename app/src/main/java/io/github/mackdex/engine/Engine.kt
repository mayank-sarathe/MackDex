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

    fun addReadyListener(l: () -> Unit) { synchronized(readyListeners) { if (l !in readyListeners) readyListeners.add(l) } }
    fun removeReadyListener(l: () -> Unit) { synchronized(readyListeners) { readyListeners.remove(l) } }

    @Volatile private var restarting = false
    @Volatile private var retrying = false

    /**
     * Starts the helper, and keeps trying in the background if it cannot yet: right after a restart the
     * network, and with it Wireless debugging, comes up some time after MackDex does.
     */
    fun startWithRetry(context: Context) {
        appContext = context.applicationContext
        if (retrying) return
        retrying = true
        Thread {
            try {
                var attempt = 0
                while (true) {
                    val ok = ensureStarted(context)
                    // Only keep watching on a device that has worked before; otherwise pairing is still to be done.
                    if (prefs()?.getBoolean("everWorked", false) != true) break
                    if (ok) { attempt = 0; Thread.sleep(30_000) }
                    else { attempt++; Thread.sleep(if (attempt < 20) 15_000L else 120_000L) }
                }
            } finally { retrying = false }
        }.start()
    }

    /** Called when a call to the helper failed: tries to bring it back, at most once at a time. */
    private fun scheduleRestart() {
        val ctx = appContext ?: return
        if (restarting) return
        restarting = true
        Thread {
            try { Thread.sleep(1_000); ensureStarted(ctx) } finally { restarting = false }
        }.start()
    }

    @Volatile private var lastLoss = -60_000L
    /** Notes a failed call (one log line per outage, not one per call) and brings the helper back. */
    private fun lostHelper(what: String, e: Exception) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastLoss > 30_000) Log.w(TAG, "Helper call failed ($what): ${e.javaClass.simpleName} ${e.message}; restarting it")
        lastLoss = now
        // A helper that did not answer is not asked again for a moment. The window code calls
        // from the main thread, and waiting out one timeout after another there freezes the shell.
        lastAlive = false
        lastPing = now
        failFastUntil = now + FAIL_FAST_MS
        if (appContext != null) scheduleRestart()
    }

    @Volatile private var failFastUntil = 0L
    private const val FAIL_FAST_MS = 1_500L
    /** How long a call may wait for an answer: short on the main thread, where a wait is a frozen screen. */
    private const val MAIN_THREAD_TIMEOUT_MS = 700
    private const val WORKER_TIMEOUT_MS = 4_000

    /** Identifies this installed build, so a helper started by an older one is replaced after an update. */
    private fun buildStamp(context: Context): Long = try {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    } catch (e: Exception) { 0L }

    /** True when the helper answers. Cached for a couple of seconds. */
    fun isRunning(): Boolean {
        if (android.os.SystemClock.elapsedRealtime() - lastPing < 2_000) return lastAlive
        val stamp = appContext?.let { buildStamp(it) } ?: 0L
        lastAlive = try {
            loopback {
                connect(probe = true).use { s ->
                    DataOutputStream(s.getOutputStream()).apply { writeInt(EngineMain.OP_PING); flush() }
                    val input = DataInputStream(s.getInputStream())
                    // Same conversation and started by this very build: anything else is replaced.
                    input.readInt() == EngineMain.PROTOCOL && input.readLong() == stamp
                }
            }
        } catch (e: Exception) { false }
        // Stamped after the call: a slow failure must not look like an expired answer straight away.
        lastPing = android.os.SystemClock.elapsedRealtime()
        if (!lastAlive && appContext != null && prefs()?.getInt("port", 0) != 0) scheduleRestart()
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
    private fun connect(probe: Boolean = false): Socket {
        if (!probe && android.os.SystemClock.elapsedRealtime() < failFastUntil) throw java.io.IOException("helper not answering")
        val p = prefs() ?: throw IllegalStateException("Engine not initialised")
        val port = p.getInt("port", 0); val token = p.getString("token", null) ?: throw IllegalStateException("no token")
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress("127.0.0.1", port), 500)
            socket.soTimeout = if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) MAIN_THREAD_TIMEOUT_MS else WORKER_TIMEOUT_MS
            DataOutputStream(socket.getOutputStream()).apply { writeUTF(token); flush() }
            return socket
        } catch (e: Exception) {
            // Not left for the garbage collector: this path runs for every call while the helper is down.
            try { socket.close() } catch (_: Exception) {}
            throw e
        }
    }

    /** Starts the helper if needed. Blocks; run off the main thread. Needs the built-in adb connection. */
    @Synchronized fun ensureStarted(context: Context): Boolean {
        appContext = context.applicationContext
        if (isRunning()) return true
        // The debug daemon can go away at any step (it restarts when it is moved to TCP, Wi-Fi
        // drops, debugging is switched off). That is a failed attempt to retry, not a crash.
        return try { startHelper(context) } catch (e: Exception) {
            Log.w(TAG, "Could not start the helper: ${e.javaClass.simpleName} ${e.message}")
            false
        }
    }

    private fun startHelper(context: Context): Boolean {
        if (!AdbShell.connectNow(context)) {
            // Wireless debugging is switched off again by every restart. With the secure-settings permission
            // MackDex can switch it back on itself; the pairing stays valid.
            val cr = context.contentResolver
            if (context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
            // Writing the value again (off, then on) also wakes it when the system missed the first write, as can happen early after boot.
            val wifi = context.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            if (!wifi.isWifiEnabled) return false
            Log.i(TAG, "Switching Wireless debugging on")
            if (android.provider.Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1) {
                android.provider.Settings.Global.putInt(cr, "adb_wifi_enabled", 0)
                Thread.sleep(1_000)
            }
            android.provider.Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
            Thread.sleep(4_000)
            if (!AdbShell.connectNow(context)) return false
        }
        // Wireless debugging disappears when Wi-Fi is switched off or changes network, taking the helper's
        // starter with it. Move the daemon to plain TCP once, before starting the helper (which a restart would end).
        val keepTcp = android.preference.PreferenceManager.getDefaultSharedPreferences(context).getBoolean(AdbShell.PREF_KEEP_TCP, true)
        if (AdbShell.viaWirelessDebugging && keepTcp) {
            if (AdbShell.enableTcp()) Log.i(TAG, "Debug daemon moved to TCP; independent of Wi-Fi now")
            else Log.w(TAG, "Could not move the debug daemon to TCP")
        }
        val apk = context.applicationInfo.sourceDir
        val rnd = java.security.SecureRandom()
        val port = 41000 + rnd.nextInt(10000)
        val token = java.math.BigInteger(128, rnd).toString(16).padStart(32, '0')
        prefs()!!.edit().putInt("port", port).putString("token", token).apply()
        lastPing = 0
        // Helpers from earlier starts (different token, or an older version) may still be running:
        // stop them first. They show up as "mackdex_engine"; the bracket keeps the pattern from
        // matching the shell that runs this very command.
        AdbShell.run("pkill -f '[m]ackdex_engine'; pkill -f '[E]ngineMain'; true", 3_000)
        AdbShell.run(
            "CLASSPATH=$apk nohup setsid app_process /system/bin --nice-name=mackdex_engine " +
                    "io.github.mackdex.engine.EngineMain $port $token ${context.packageName} ${buildStamp(context)} >/data/local/tmp/mackdex_engine.log 2>&1 &", 5_000
        )
        repeat(20) {
            Thread.sleep(250)
            lastPing = 0
            if (isRunning()) {
                Log.i(TAG, "Helper started")
                prefs()?.edit()?.putBoolean("everWorked", true)?.apply()
                // Drop the older "mackdex@tablet" entries that earlier installs left in the Paired devices list.
                Thread { AdbShell.forgetOldPairings(context) }.start()
                io.github.mackdex.desktop.DesktopModeTileService.moveToFront(context)
                synchronized(readyListeners) { readyListeners.toList() }.forEach { it() }
                runCatching { kotlinx.coroutines.runBlocking { io.github.mackdex.privileged.ShizukuManager.grantAll(context) } }
                debugSelfCheck(context)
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
                val visible = input.readBoolean()
                val bounds = android.graphics.Rect(input.readInt(), input.readInt(), input.readInt(), input.readInt())
                set(info, "taskId", id); set(info, "id", id); set(info, "isVisible", visible)
                set(info, "baseActivity", base); set(info, "topActivity", top)
                set(info, "isRunning", running); set(info, "numActivities", activities)
                try {
                    val conf = c.getField("configuration").get(info)
                    val wc = conf.javaClass.getField("windowConfiguration").get(conf)
                    wc.javaClass.getMethod("setWindowingMode", Int::class.javaPrimitiveType).invoke(wc, mode)
                    wc.javaClass.getMethod("setBounds", android.graphics.Rect::class.java).invoke(wc, bounds)
                } catch (e: Throwable) { Log.w(TAG, "windowing mode not set", e) }
                result.add(info)
            }
            result
        }
    } } catch (e: Exception) { lostHelper("tasks", e); null }

    private fun set(target: Any, field: String, value: Any?) {
        try { target.javaClass.getField(field).set(target, value) } catch (e: Throwable) { Log.w(TAG, "cannot set $field", e) }
    }

    /** Developer aid: a file named `selfcheck` in the app's files folder makes the next start log a full check. */
    private fun debugSelfCheck(context: Context) {
        val flag = java.io.File(context.filesDir, "selfcheck")
        if (!flag.exists()) return
        flag.delete()
        SelfCheck.run(context).forEach { Log.i("MackDex/SelfCheck", (if (it.ok) "PASS " else "FAIL ") + it.name + " - " + it.detail) }
    }

    /** Turns Bluetooth on or off through the helper. True if the system accepted the request. */
    fun setBluetooth(enable: Boolean): Boolean = try { loopback {
        connect().use { s ->
            val out = DataOutputStream(s.outputStream); out.writeInt(EngineMain.OP_BLUETOOTH); out.writeBoolean(enable); out.flush()
            DataInputStream(s.inputStream).readInt() == 1
        }
    } } catch (e: Exception) { lostHelper("bluetooth", e); false }

    /** Connects or disconnects a paired Bluetooth device through the helper. */
    fun bluetoothConnect(mac: String, connect: Boolean): Boolean = try { loopback {
        connect().use { s ->
            val out = DataOutputStream(s.outputStream); out.writeInt(EngineMain.OP_BT_CONNECT); out.writeUTF(mac); out.writeBoolean(connect); out.flush()
            s.soTimeout = 20_000
            DataInputStream(s.inputStream).readInt() == 1
        }
    } } catch (e: Exception) { Log.w(TAG, "bluetooth connect failed", e); false }

    /** Joins a saved Wi-Fi network. */
    fun wifiEnable(networkId: Int): Boolean = try { loopback {
        connect().use { s ->
            val out = DataOutputStream(s.outputStream); out.writeInt(EngineMain.OP_WIFI_ENABLE); out.writeInt(networkId); out.flush()
            DataInputStream(s.inputStream).readInt() == 1
        }
    } } catch (e: Exception) { Log.w(TAG, "wifi enable failed", e); false }

    /** Switches Wi-Fi on or off. */
    fun setWifi(on: Boolean): Boolean = try { AdbShell.run("svc wifi " + if (on) "enable" else "disable", 5_000).exitOk } catch (e: Exception) { false }

    /** A JPEG of the task's last picture, or null. */
    fun snapshot(taskId: Int): ByteArray? = try { loopback {
        connect().use { s ->
            val out = DataOutputStream(s.outputStream); out.writeInt(EngineMain.OP_SNAPSHOT); out.writeInt(taskId); out.flush()
            val n = DataInputStream(s.inputStream).let { i -> val len = i.readInt(); if (len > 0) ByteArray(len).also { b -> i.readFully(b) } else null }
            n
        }
    } } catch (e: Exception) { lostHelper("snapshot", e); null }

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

        override fun transact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = try { transactOnce(code, data, reply, flags) } catch (e: java.io.IOException) {
            lastPing = 0; scheduleRestart(); throw android.os.RemoteException("helper unreachable: ${e.message}")
        }

        private fun transactOnce(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = loopback {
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
