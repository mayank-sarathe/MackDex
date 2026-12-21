package io.github.mackdex.engine

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import android.os.IBinder
import android.os.Parcel
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * MackDex's helper process. It is started once through MackDex's own adb connection, so it runs as the
 * shell user, and it carries out system-service calls and task snapshots for the app, which on its own
 * is not allowed to make them. It listens on the loopback address only and answers only requests that
 * carry the secret token MackDex gave it at start (Android does not let apps reach a shell-owned unix socket).
 *
 * Runs outside the app (via app_process), so it uses nothing but framework classes.
 */
object EngineMain {
    const val OP_PING = 0
    const val OP_TRANSACT = 1
    const val OP_SNAPSHOT = 2
    const val OP_QUIT = 3
    const val OP_TASKS = 4
    const val OP_BLUETOOTH = 5
    const val OP_BT_CONNECT = 6
    const val OP_WIFI_ENABLE = 7

    /** Raised whenever the conversation with the app changes, so an older helper left running is replaced. */
    const val PROTOCOL = 6
    private const val SERVICE_CLASS = "io.github.mackdex.services.DockService"
    private const val DESKTOP_CLASS = "io.github.mackdex.activities.LauncherActivity"

    fun pidFile(pkg: String) = "/data/local/tmp/mackdex_engine_$pkg.pid"

    private var token = ""
    /** The build of the app that started this helper; told back on every ping. */
    private var buildStamp = 0L
    private val services = HashMap<String, IBinder?>()

    @JvmStatic
    fun main(args: Array<String>) {
        val port = args.getOrNull(0)?.toIntOrNull()
        token = args.getOrNull(1) ?: ""
        if (port == null || token.length < 16) { System.err.println("usage: EngineMain <port> <token>"); return }
        val pkg = args.getOrNull(2) ?: "io.github.mackdex"
        buildStamp = args.getOrNull(3)?.toLongOrNull() ?: 0L
        val server = try { ServerSocket(port, 8, InetAddress.getByName("127.0.0.1")) } catch (e: Exception) { System.err.println("already running"); return }
        println("mackdex engine started on port $port")
        // One helper at a time: the newest one writes its process id here and the others leave.
        val me = android.os.Process.myPid().toString()
        try { java.io.File(pidFile(pkg)).writeText(me) } catch (e: Throwable) { System.err.println("pid file: $e") }
        Thread { watch(pkg, me) }.apply { isDaemon = true; start() }
        // A few workers are plenty for one client; a fixed number also means nothing on the
        // device can make this process start threads without end by opening connections.
        val workers = java.util.concurrent.Executors.newFixedThreadPool(6)
        while (true) {
            val client = server.accept()
            workers.execute { handle(client) }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.use {
                // The secret comes first and at once; only a caller that knows it gets more time.
                it.soTimeout = 2_000
                val input = DataInputStream(it.inputStream)
                if (input.readUTF() != token) return
                it.soTimeout = 10_000
                val output = DataOutputStream(it.outputStream)
                when (input.readInt()) {
                    OP_PING -> { output.writeInt(PROTOCOL); output.writeLong(buildStamp) }
                    OP_TRANSACT -> transact(input, output)
                    OP_SNAPSHOT -> snapshot(input, output)
                    OP_TASKS -> tasks(input, output)
                    OP_BLUETOOTH -> bluetooth(input, output)
                    OP_BT_CONNECT -> btConnect(input, output)
                    OP_WIFI_ENABLE -> wifiEnable(input, output)
                    OP_QUIT -> { output.writeInt(1); output.flush(); Runtime.getRuntime().halt(0) }
                }
                output.flush()
            }
        } catch (e: Throwable) {
            System.err.println("request failed: $e")
        }
    }

    /** Runs a shell command. Null when it could not be run, failed or hung: "no answer", which is not the same as an empty one. */
    private fun sh(command: String): String? = try {
        val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
        val out = StringBuilder()
        val reader = Thread { try { out.append(p.inputStream.bufferedReader().readText()) } catch (_: Throwable) {} }
        reader.start()
        if (!p.waitFor(SH_TIMEOUT_S, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); null }
        else { reader.join(1_000); if (p.exitValue() == 0) out.toString().trim() else null }
    } catch (e: Throwable) { System.err.println("sh failed: $e"); null }

    private const val SH_TIMEOUT_S = 10L
    private const val WATCH_PERIOD_MS = 4_000L
    private const val FIRST_RETRY_MS = 15_000L
    private const val LONGEST_RETRY_MS = 5 * 60_000L
    /** How long after the app comes back the helper also checks that the desktop, not the stock launcher, is in front. */
    private const val RECOVERY_WINDOW_MS = 60_000L

    private fun processName(pid: Int): String = try {
        java.io.File("/proc/$pid/cmdline").readText().substringBefore('\u0000').trim()
    } catch (e: Throwable) { "" }

    /** The app's process id, or -1. Looked for in /proc directly: no process is started to find out. */
    private fun findProcess(name: String): Int {
        val entries = java.io.File("/proc").list() ?: return -1
        for (entry in entries) {
            val pid = entry.toIntOrNull() ?: continue
            if (processName(pid) == name) return pid
        }
        return -1
    }

    /** True when MackDex is the home screen and one of the device's own launchers is what is in front. */
    private fun stockHomeInFront(pkg: String): Boolean {
        val top = sh("dumpsys activity activities | grep -m1 topResumedActivity").orEmpty()
        if (top.isEmpty() || top.contains("$pkg/")) return false
        val homes = sh("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
            .orEmpty().lines().map { it.trim().substringBefore('/') }.filter { it.contains('.') && it != pkg }
        if (homes.none { top.contains("$it/") }) return false
        val home = sh("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
            ?.lines()?.lastOrNull().orEmpty()
        return home.startsWith("$pkg/")
    }

    /**
     * Keeps the desktop alive from outside the app. Some systems (HyperOS among them) kill or
     * force-stop apps on their own and then do not start them again; a force-stop also removes
     * the dock service from the enabled accessibility services. The app cannot do anything about
     * that while it is not running, but this process, which runs as the shell user, can: when
     * desktop mode is on and MackDex has been gone for a few seconds, it lets the system start
     * the app again, writes the dock service back, and, if the device's own launcher has been
     * left in front, opens the desktop.
     *
     * While the app is running a check is one small file read. Shell commands are only run
     * once it is gone, and a command that gives no answer never counts as an answer: the
     * accessibility list in particular is only rewritten after it was read successfully, so
     * other apps' services are never dropped from it.
     */
    private fun watch(pkg: String, me: String) {
        var appPid = -1
        var gone = 0
        var notInstalled = 0
        var retryDelay = FIRST_RETRY_MS
        var lastPid = -1
        var recoverUntil = 0L
        var stockSeen = 0
        while (true) {
            try {
                Thread.sleep(WATCH_PERIOD_MS)
                // A newer helper has taken over: leave.
                val owner = try { java.io.File(pidFile(pkg)).readText().trim() } catch (e: Throwable) { me }
                if (owner != me) Runtime.getRuntime().halt(0)
                if (appPid <= 0 || processName(appPid) != pkg) appPid = findProcess(pkg)
                if (appPid > 0) {
                    gone = 0; notInstalled = 0; retryDelay = FIRST_RETRY_MS
                    if (appPid != lastPid) { lastPid = appPid; recoverUntil = System.currentTimeMillis() + RECOVERY_WINDOW_MS; stockSeen = 0 }
                    if (System.currentTimeMillis() < recoverUntil) {
                        // The app is back, but the system may hold its dock service off for a while after it was killed
                        // (it waits longer after every kill), and then nothing inside the app notices that the device's
                        // own launcher is showing. For a minute after each start, look from here.
                        if (stockHomeInFront(pkg)) {
                            if (++stockSeen >= 2) {
                                System.err.println("the device's own launcher is in front while MackDex is the home screen; opening the desktop")
                                sh("am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $pkg/$DESKTOP_CLASS")
                                stockSeen = 0
                            }
                        } else stockSeen = 0
                    }
                    continue
                }
                if (++gone < 2) continue
                // MackDex was uninstalled: leave. Asked several times, so one failed command is not taken for it.
                val path = sh("pm path $pkg 2>/dev/null; true")
                if (path != null && path.isEmpty()) { if (++notInstalled >= 3) { restoreNavigation(pkg); tidyUp(pkg); Runtime.getRuntime().halt(0) }; continue }
                notInstalled = 0
                val home = sh("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
                    ?.lines()?.lastOrNull().orEmpty()
                // Desktop mode is off (another launcher is the home screen): nothing to keep alive.
                if (!home.startsWith("$pkg/")) { gone = 0; continue }
                val listed = sh("settings get secure enabled_accessibility_services")
                if (listed == null) { System.err.println("could not read the accessibility services; trying again later"); continue }
                System.err.println("MackDex is not running while desktop mode is on; bringing it back")
                // Xiaomi's Autostart switch and the battery whitelist, in case they were reset.
                sh("appops set $pkg 10008 allow; cmd deviceidle whitelist +$pkg; true")
                val service = "$pkg/$SERVICE_CLASS"
                val others = listed.split(':').map { it.trim() }.filter { it.isNotEmpty() && it != "null" && it != service }
                // Written without the service and then with it, so the system binds it afresh.
                sh("settings put secure enabled_accessibility_services '${others.joinToString(":")}'")
                Thread.sleep(700)
                sh("settings put secure enabled_accessibility_services '${(others + service).joinToString(":")}'; settings put secure accessibility_enabled 1")
                Thread.sleep(4_000)
                // Only when a home screen is what the user is looking at: never pull them out of an app.
                val top = sh("dumpsys activity activities | grep -m1 topResumedActivity").orEmpty()
                val homes = sh("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
                    .orEmpty().lines().map { it.trim().substringBefore('/') }.filter { it.contains('.') && it != pkg }
                if (!top.contains("$pkg/") && homes.any { top.contains("$it/") })
                    sh("am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $pkg/$DESKTOP_CLASS")
                gone = 0
                // If the app cannot stay up, try less and less often instead of for ever at full pace.
                Thread.sleep(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(LONGEST_RETRY_MS)
            } catch (e: Throwable) {
                System.err.println("watch: $e")
            }
        }
    }

    /**
     * MackDex is gone. If desktop mode had switched navigation to buttons, put the user's own style back
     * (the app wrote it to a file for this): Xiaomi's gesture switch, or the standard navigation overlay.
     * Xiaomi changes navigation a moment after the home screen changes, so the value is written, checked
     * and written again a few times.
     */
    private fun restoreNavigation(pkg: String) {
        val file = java.io.File("/data/local/tmp/mackdex_restore_$pkg")
        val lines = try { file.readLines() } catch (e: Throwable) { return }
        val fsg = lines.firstOrNull { it.startsWith("fsg=") }?.removePrefix("fsg=")?.trim()?.toIntOrNull()
        val overlay = lines.firstOrNull { it.startsWith("overlay=") }?.removePrefix("overlay=")?.trim()
            ?.takeIf { it.startsWith("com.android.internal.systemui.navbar.") && it.all { c -> c.isLetterOrDigit() || c == '.' } }
        val autoRot = lines.firstOrNull { it.startsWith("autorot=") }?.removePrefix("autorot=")?.trim()?.toIntOrNull()?.takeIf { it in 0..1 }
        val userRot = lines.firstOrNull { it.startsWith("userrot=") }?.removePrefix("userrot=")?.trim()?.toIntOrNull()?.takeIf { it in 0..3 }
        if (autoRot != null && userRot != null) { sh("settings put system user_rotation $userRot"); sh("settings put system accelerometer_rotation $autoRot") }
        System.err.println("MackDex was uninstalled; restoring navigation (fsg=$fsg overlay=$overlay)")
        repeat(4) {
            if (fsg != null && sh("settings get global force_fsg_nav_bar") != fsg.toString()) sh("settings put global force_fsg_nav_bar $fsg")
            if (overlay != null) sh("cmd overlay enable-exclusive --category $overlay")
            try { Thread.sleep(1_500) } catch (_: InterruptedException) {}
        }
        try { file.delete() } catch (_: Throwable) {}
    }

    /** MackDex is gone for good: leave nothing of ours behind in /data/local/tmp. */
    private fun tidyUp(pkg: String) {
        for (f in listOf(pidFile(pkg), "/data/local/tmp/mackdex_engine.log")) try { java.io.File(f).delete() } catch (_: Throwable) {}
    }

    private fun service(name: String): IBinder? = synchronized(services) {
        services[name]?.takeIf { it.isBinderAlive } ?: run {
            val sm = Class.forName("android.os.ServiceManager")
            val b = sm.getMethod("getService", String::class.java).invoke(null, name) as IBinder?
            services[name] = b
            b
        }
    }

    private fun transact(input: DataInputStream, output: DataOutputStream) {
        val name = input.readUTF()
        val code = input.readInt()
        val flags = input.readInt()
        val bytes = ByteArray(input.readInt()).also { input.readFully(it) }
        val binder = service(name)
        if (binder == null) { output.writeInt(2); return }
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        try {
            data.unmarshall(bytes, 0, bytes.size); data.setDataPosition(0)
            val ok = binder.transact(code, data, reply, flags)
            val out = reply.marshall()
            output.writeInt(0); output.writeBoolean(ok); output.writeInt(out.size); output.write(out)
        } catch (e: Throwable) {
            output.writeInt(1); output.writeUTF(e.toString())
        } finally { data.recycle(); reply.recycle() }
    }

    /**
     * The running tasks, reduced to the fields the app reads. The framework's own task objects carry
     * binders, which cannot be copied across processes, so they are rebuilt on the other side.
     */
    private fun tasks(input: DataInputStream, output: DataOutputStream) {
        val max = input.readInt()
        val raw = service("activity") ?: run { output.writeInt(-1); return }
        val am = Class.forName("android.app.IActivityManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, raw)!!
        val list = am.javaClass.getMethod("getTasks", Int::class.javaPrimitiveType).invoke(am, max) as List<*>
        output.writeInt(list.size)
        for (t in list) {
            val c = t!!.javaClass
            val taskId = c.getField("taskId").getInt(t)
            val base = c.getField("baseActivity").get(t) as android.content.ComponentName?
            val top = c.getField("topActivity").get(t) as android.content.ComponentName?
            val running = c.getField("isRunning").getBoolean(t)
            val activities = c.getField("numActivities").getInt(t)
            val mode = try { c.getMethod("getWindowingMode").invoke(t) as Int } catch (e: Throwable) { 1 }
            // Whether the task is on screen and where: the app decides from these which window is
            // in front and where its frame goes. Without them every task looks hidden and placeless.
            val visible = try { c.getField("isVisible").getBoolean(t) } catch (e: Throwable) { true }
            val bounds = try {
                val conf = c.getField("configuration").get(t)
                val wc = conf.javaClass.getField("windowConfiguration").get(conf)
                wc.javaClass.getMethod("getBounds").invoke(wc) as android.graphics.Rect
            } catch (e: Throwable) { android.graphics.Rect() }
            output.writeInt(taskId)
            output.writeUTF(base?.flattenToString() ?: "")
            output.writeUTF(top?.flattenToString() ?: "")
            output.writeBoolean(running); output.writeInt(activities); output.writeInt(mode)
            output.writeBoolean(visible)
            output.writeInt(bounds.left); output.writeInt(bounds.top); output.writeInt(bounds.right); output.writeInt(bounds.bottom)
        }
    }

    /** Turns Bluetooth on or off. The call needs an attribution object that carries a binder, so it is built here. */
    private fun bluetooth(input: DataInputStream, output: DataOutputStream) {
        val enable = input.readBoolean()
        try {
            val raw = service("bluetooth_manager") ?: run { output.writeInt(-1); return }
            val mgr = Class.forName("android.bluetooth.IBluetoothManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, raw)!!
            val source = android.content.AttributionSource.Builder(2000).setPackageName("com.android.shell").build()
            val name = if (enable) "enable" else "disable"
            val m = mgr.javaClass.methods.first { it.name == name }
            val result = when (m.parameterTypes.size) {
                1 -> m.invoke(mgr, source)
                else -> m.invoke(mgr, source, true)
            }
            output.writeInt(if (result == false) 0 else 1)
        } catch (e: Throwable) {
            System.err.println("bluetooth: $e")
            output.writeInt(-2)
        }
    }

    /** Connects or disconnects a paired Bluetooth device. The calls are closed to apps, open to the shell user. */
    private fun btConnect(input: DataInputStream, output: DataOutputStream) {
        val mac = input.readUTF(); val connect = input.readBoolean()
        try {
            val adapter = Class.forName("android.bluetooth.BluetoothAdapter").getMethod("getDefaultAdapter").invoke(null)!!
            val device = adapter.javaClass.getMethod("getRemoteDevice", String::class.java).invoke(adapter, mac)!!
            val r = device.javaClass.getMethod(if (connect) "connect" else "disconnect").invoke(device)
            // BluetoothStatusCodes.SUCCESS is 0
            output.writeInt(if (r == 0) 1 else 0)
            if (r != 0) System.err.println("bt connect($connect) returned $r")
        } catch (e: Throwable) {
            System.err.println("btConnect: ${e.cause ?: e}")
            output.writeInt(-1)
        }
    }

    /** Joins a saved Wi-Fi network by its id. */
    private fun wifiEnable(input: DataInputStream, output: DataOutputStream) {
        val id = input.readInt()
        try {
            val raw = service("wifi") ?: run { output.writeInt(-1); return }
            val w = Class.forName("android.net.wifi.IWifiManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, raw)!!
            val m = w.javaClass.methods.first { it.name == "enableNetwork" }
            val r = if (m.parameterTypes.size == 3) m.invoke(w, id, true, "com.android.shell") else m.invoke(w, id, true)
            output.writeInt(if (r == true) 1 else 0)
        } catch (e: Throwable) {
            System.err.println("wifiEnable: ${e.cause ?: e}")
            output.writeInt(-1)
        }
    }

    private fun snapshot(input: DataInputStream, output: DataOutputStream) {
        val taskId = input.readInt()
        val bytes = try { takeSnapshot(taskId) } catch (e: Throwable) { System.err.println("snapshot: $e"); if (!snapshotTraceShown) { snapshotTraceShown = true; e.printStackTrace() }; null }
        if (bytes == null) output.writeInt(0) else { output.writeInt(bytes.size); output.write(bytes) }
    }

    private var snapshotTraceShown = false

    /**
     * The task's saved picture. Android up to 16 has IActivityTaskManager.getTaskSnapshot; newer versions moved it to a
     * separate manager (getTaskSnapshotManager), so that is tried when the old method is not there.
     */
    private fun fetchSnapshot(manager: Any, taskId: Int): Any? {
        val old = sequenceOf(Class.forName("android.app.IActivityTaskManager"), manager.javaClass)
            .flatMap { it.methods.asSequence() }.filter { it.name == "getTaskSnapshot" }.maxByOrNull { it.parameterCount }
        if (old != null) {
            val args = when (old.parameterTypes.size) {
                2 -> arrayOf<Any>(taskId, false)
                3 -> arrayOf<Any>(taskId, false, true)
                else -> arrayOf<Any>(taskId)
            }
            return old.invoke(manager, *args)
        }
        val split = Class.forName("android.app.IActivityTaskManager").methods.firstOrNull { it.name == "getTaskSnapshotManager" && it.parameterCount == 0 }
        val snapshots = split?.invoke(manager)
        val carousel = snapshots?.let { Class.forName("android.window.ITaskSnapshotManager").methods.firstOrNull { m -> m.name == "getTaskSnapshotForCarousel" && m.parameterCount == 1 } }
        if (snapshots == null || carousel == null) {
            System.err.println("snapshot: this system has no way to read a task picture that MackDex knows (sdk ${android.os.Build.VERSION.SDK_INT})")
            return null
        }
        val iface = Class.forName("android.window.ITaskSnapshotManager")
        val viaCarousel = carousel.invoke(snapshots, taskId)
        if (viaCarousel != null) return viaCarousel
        // The picture the system keeps for a task that is not on screen may need to be asked for in another way.
        val get = iface.methods.firstOrNull { it.name == "getTaskSnapshot" && it.parameterCount == 3 }
        for (resolution in 1..3) {
            val viaGet = try { get?.invoke(snapshots, taskId, 0L, resolution) } catch (e: Throwable) { System.err.println("snapshot: getTaskSnapshot($resolution) failed: ${e.cause ?: e}"); null }
            if (viaGet != null) return viaGet
        }
        val take = iface.methods.firstOrNull { it.name == "takeTaskSnapshot" && it.parameterCount == 4 }
        return try { take?.invoke(snapshots, taskId, false, false, false) } catch (e: Throwable) { System.err.println("snapshot: takeTaskSnapshot failed for $taskId: ${e.cause ?: e}"); null }
    }

    private fun takeSnapshot(taskId: Int): ByteArray? {
        val raw = service("activity_task") ?: return null
        val manager = Class.forName("android.app.IActivityTaskManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, raw)!!
        val snapshot = fetchSnapshot(manager, taskId) ?: return null
        val buffer = snapshot.javaClass.getMethod("getHardwareBuffer").invoke(snapshot) as? HardwareBuffer ?: return null
        // A screen-sized picture is tens of megabytes; released here, not whenever this process next collects garbage.
        var hw: Bitmap? = null
        var soft: Bitmap? = null
        try {
            hw = Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB)) ?: return null
            soft = hw.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            val out = ByteArrayOutputStream()
            soft.compress(Bitmap.CompressFormat.JPEG, 80, out)
            return out.toByteArray()
        } finally {
            soft?.recycle(); hw?.recycle()
            try { buffer.close() } catch (_: Throwable) {}
        }
    }
}
