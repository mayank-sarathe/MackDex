package io.github.mackdex.privileged

import android.content.Context
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec

/**
 * MackDex's own shell-level access: a small client for Android's debug bridge protocol that talks to
 * the device's adb daemon on localhost, so no other app is needed. The daemon has to be listening
 * on TCP (`adb tcpip 5555` once after each boot, from any computer, or Wireless debugging).
 *
 * Written for MackDex from the public adb protocol (AOSP "adb/protocol.txt"); the key format and
 * signing follow AOSP's libadb.
 */
object AdbShell {
    private const val TAG = "MackDex/AdbShell"
    const val DEFAULT_PORT = 5555

    private const val A_CNXN = 0x4e584e43
    private const val A_AUTH = 0x48545541
    private const val A_OPEN = 0x4e45504f
    private const val A_OKAY = 0x59414b4f
    private const val A_CLSE = 0x45534c43
    private const val A_WRTE = 0x45545257
    private const val A_STLS = 0x534C5453
    private const val STLS_VERSION = 0x01000000
    private const val VERSION = 0x01000000
    private const val MAX_DATA = 256 * 1024
    private const val AUTH_TOKEN = 1
    private const val AUTH_SIGNATURE = 2
    private const val AUTH_RSAPUBLICKEY = 3
    private val SHA1_PREFIX = byteArrayOf(
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    )

    @Volatile private var appContext: Context? = null
    @Volatile private var port = DEFAULT_PORT
    private const val PREF_TLS_PORT = "adb_tls_port"
    private const val PREF_TCP_BOOT = "adb_tcp_boot"
    private const val PREF_TCP_PROP_HIDDEN = "adb_tcp_prop_hidden"
    const val PREF_KEEP_TCP = "adb_keep_tcp"

    /** The port the system says the debug daemon listens on in TCP mode, or 0 when it is not in that mode (or will not say). */
    private fun daemonTcpPort(): Int {
        val value = try {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
                .invoke(null, "service.adb.tcp.port") as? String
        } catch (e: Throwable) { null }
            ?: try {
                Runtime.getRuntime().exec(arrayOf("getprop", "service.adb.tcp.port")).inputStream.bufferedReader().use { it.readText() }
            } catch (e: Throwable) { "" }
        return value.trim().toIntOrNull() ?: 0
    }

    private fun bootCount(context: Context): Int =
        android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)

    /**
     * Whether whatever listens on the plain port can be taken for the debug daemon. The plain
     * protocol has no way for the daemon to prove who it is, so another app that took the port
     * first (after a restart, before the daemon is in TCP mode) would be handed MackDex's
     * commands. The system's own record of the daemon's port settles it; on a device that hides
     * that record, the port is trusted only for the boot in which MackDex itself moved the
     * daemon there.
     */
    private fun plainPortTrusted(): Boolean {
        if (daemonTcpPort() == DEFAULT_PORT) return true
        val ctx = appContext ?: return false
        val prefs = android.preference.PreferenceManager.getDefaultSharedPreferences(ctx)
        return prefs.getBoolean(PREF_TCP_PROP_HIDDEN, false) && prefs.getInt(PREF_TCP_BOOT, -2) == bootCount(ctx)
    }

    private val candidatePorts: List<Int> get() = buildList {
        if (plainPortTrusted()) add(DEFAULT_PORT)
        val saved = appContext?.let { android.preference.PreferenceManager.getDefaultSharedPreferences(it).getInt(PREF_TLS_PORT, 0) } ?: 0
        if (saved != 0) add(saved)
    }
    @Volatile private var lastCheck = 0L
    @Volatile private var lastResult = false

    fun init(context: Context) { appContext = context.applicationContext }

    /** Remembers the port of this device's Wireless debugging service, found by discovery. */
    fun rememberTlsPort(p: Int) {
        appContext?.let { android.preference.PreferenceManager.getDefaultSharedPreferences(it).edit().putInt(PREF_TLS_PORT, p).apply() }
        lastCheck = 0
    }

    /** Tries the known ports, then looks for the Wireless debugging port. Blocks; run off the main thread. */
    fun connectNow(context: Context): Boolean {
        init(context)
        if (refresh()) return true
        val p = AdbPairing.discoverPort(context, AdbPairing.CONNECT_SERVICE) ?: return false
        rememberTlsPort(p)
        return refresh()
    }

    /** True when the debug daemon answers on localhost and accepts MackDex's key. Cached for a few seconds. */
    fun isAvailable(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastCheck < 4_000) return lastResult
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            // Network calls are not allowed on the main thread: answer from the last check and refresh.
            lastCheck = now
            Thread { refresh() }.start()
            return lastResult
        }
        return refresh()
    }

    private fun refresh(): Boolean {
        lastResult = try { run("true", 2_500).exitOk } catch (e: Exception) { Log.d(TAG, "not available: ${e.javaClass.simpleName}: ${e.message}"); false }
        Log.d(TAG, "available=$lastResult")
        lastCheck = System.currentTimeMillis()
        return lastResult
    }

    class Output(val text: String, val exitOk: Boolean)

    /** Runs one shell command as the shell user. Throws on connection or authentication failure. */
    fun run(command: String, timeoutMs: Int = 8_000): Output {
        var last: Exception? = null
        for (p in candidatePorts) {
            port = p
            try { return runOn(command, timeoutMs) } catch (e: java.net.ConnectException) { last = e }
        }
        throw last ?: IllegalStateException("no adb port")
    }

    /** True when the last connection used the Wireless debugging port rather than the plain TCP port. */
    val viaWirelessDebugging: Boolean get() = port != DEFAULT_PORT

    /**
     * Makes the debug daemon listen on plain TCP [DEFAULT_PORT] (what `adb tcpip` does). Unlike Wireless
     * debugging this keeps working when Wi-Fi is switched off or changes network, until the device restarts.
     * The daemon restarts itself, so anything started through the old connection must be started again after.
     */
    fun enableTcp(): Boolean {
        try { runOn("tcpip:$DEFAULT_PORT", 3_000, raw = true) } catch (e: Exception) { Log.d(TAG, "tcpip request ended: ${e.javaClass.simpleName}") }
        repeat(20) {
            Thread.sleep(500)
            port = DEFAULT_PORT
            try {
                if (runOn("true", 2_000).exitOk) {
                    lastResult = true; lastCheck = System.currentTimeMillis()
                    // Remember that this was MackDex's doing in this boot, and whether the system confirms it.
                    appContext?.let { ctx ->
                        android.preference.PreferenceManager.getDefaultSharedPreferences(ctx).edit()
                            .putInt(PREF_TCP_BOOT, bootCount(ctx))
                            .putBoolean(PREF_TCP_PROP_HIDDEN, daemonTcpPort() != DEFAULT_PORT).apply()
                    }
                    return true
                }
            } catch (_: Exception) {}
        }
        return false
    }

    /** One authenticated connection to the debug daemon: framing and the handshake, nothing else. */
    class Link internal constructor(val socket: Socket, internal var input: DataInputStream, internal var output: java.io.OutputStream) : java.io.Closeable {
        class Msg(val cmd: Int, val a0: Int, val a1: Int, val data: ByteArray)

        @Synchronized fun send(cmd: Int, a0: Int, a1: Int, data: ByteArray = ByteArray(0)) {
            val b = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            var sum = 0
            data.forEach { sum += it.toInt() and 0xFF }
            b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.size).putInt(sum).putInt(cmd xor -1).put(data)
            output.write(b.array()); output.flush()
        }

        fun read(): Msg {
            val h = ByteArray(24); input.readFully(h)
            val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = b.int; val a0 = b.int; val a1 = b.int; val len = b.int
            if (len < 0 || len > 4 * MAX_DATA) throw java.io.IOException("bad adb frame length $len")
            val data = ByteArray(len); if (len > 0) input.readFully(data)
            return Msg(cmd, a0, a1, data)
        }

        override fun close() { try { socket.close() } catch (_: Exception) {} }
    }

    /** Connects to the daemon on [port] and authenticates. The caller owns (and must close) the link. */
    private fun connectLink(port: Int, timeoutMs: Int): Link {
        val ctx = appContext ?: throw IllegalStateException("AdbShell.init was not called")
        val key = key(ctx)
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress("127.0.0.1", port), 1_500)
            socket.soTimeout = timeoutMs
            val link = Link(socket, DataInputStream(socket.getInputStream()), socket.getOutputStream())
            link.send(A_CNXN, VERSION, MAX_DATA, "host::mackdex\u0000".toByteArray())
            var msg = link.read()
            if (msg.cmd == A_STLS) {
                // Wireless debugging: switch the connection to TLS, using the certificate of the paired key.
                link.send(A_STLS, STLS_VERSION, 0)
                val ssl = AdbTls.context(key).socketFactory.createSocket(socket, "127.0.0.1", port, true) as javax.net.ssl.SSLSocket
                ssl.startHandshake()
                link.input = DataInputStream(ssl.inputStream)
                link.output = ssl.outputStream
                msg = link.read()
            }
            var triedKey = false
            while (msg.cmd == A_AUTH && msg.a0 == AUTH_TOKEN) {
                if (!triedKey) {
                    triedKey = true
                    link.send(A_AUTH, AUTH_SIGNATURE, 0, sign(key, msg.data))
                } else {
                    // Unknown key: offer it; the device asks the person to allow it once.
                    socket.soTimeout = 60_000
                    link.send(A_AUTH, AUTH_RSAPUBLICKEY, 0, publicKeyBlob(key))
                }
                msg = link.read()
            }
            if (msg.cmd != A_CNXN) throw IllegalStateException("adb did not accept the connection")
            socket.soTimeout = timeoutMs
            return link
        } catch (e: Throwable) {
            try { socket.close() } catch (_: Exception) {}
            throw e
        }
    }

    /**
     * Opens an interactive shell with a pseudo-terminal, as the shell user. [onOutput] gets the screen
     * bytes, [onExit] is called once with the exit code. Throws if the daemon is not reachable.
     */
    fun openPty(command: String, columns: Int, rows: Int, onOutput: (ByteArray, Int) -> Unit, onExit: (Int) -> Unit): PtyShell {
        var last: Exception? = null
        for (p in candidatePorts) {
            port = p
            try {
                val link = connectLink(p, 10_000); link.socket.soTimeout = 0   // an idle shell is not an error
                return PtyShell(link, command, columns, rows, onOutput, onExit)
            } catch (e: java.net.ConnectException) { last = e }
        }
        throw last ?: IllegalStateException("no adb port")
    }

    /**
     * Runs one command as the shell user and hands its output (stdout and stderr together) to [onData] as it
     * arrives. Returns the exit code. If [onData] throws, the connection is dropped, which stops the command.
     */
    class StreamHandle { @Volatile var link: Link? = null; @Volatile var cancelled = false
        fun cancel() { cancelled = true; link?.close() } }

    fun runStream(command: String, handle: StreamHandle = StreamHandle(), onData: (ByteArray, Int) -> Unit): Int {
        var last: Exception? = null
        for (p in candidatePorts) {
            port = p
            try {
                connectLink(p, 10_000).use { link ->
                    handle.link = link
                    if (handle.cancelled) return 130
                    link.socket.soTimeout = 0
                    link.send(A_OPEN, 1, 0, "shell,v2,raw:$command\u0000".toByteArray())
                    var msg = link.read()
                    if (msg.cmd != A_OKAY) throw IllegalStateException("adb refused the shell")
                    val remote = msg.a0
                    var exit = 0
                    var buf = ByteArray(0)
                    while (true) {
                        msg = link.read()
                        if (msg.cmd == A_CLSE) { try { link.send(A_CLSE, 1, remote) } catch (_: Exception) {}; break }
                        if (msg.cmd != A_WRTE) continue
                        link.send(A_OKAY, 1, remote)
                        buf += msg.data
                        var i = 0
                        while (i + 5 <= buf.size) {
                            val id = buf[i].toInt()
                            val len = ByteBuffer.wrap(buf, i + 1, 4).order(ByteOrder.LITTLE_ENDIAN).int
                            if (len < 0 || len > 4 * MAX_DATA) throw java.io.IOException("bad shell frame")
                            if (i + 5 + len > buf.size) break
                            when (id) {
                                1, 2 -> onData(buf.copyOfRange(i + 5, i + 5 + len), len)
                                3 -> if (len > 0) exit = buf[i + 5].toInt() and 0xFF
                            }
                            i += 5 + len
                        }
                        buf = buf.copyOfRange(i, buf.size)
                    }
                    return exit
                }
            } catch (e: java.net.ConnectException) { last = e }
        }
        throw last ?: IllegalStateException("no adb port")
    }

    /** A live shell with a pseudo-terminal (shell v2 protocol: stdin 0, stdout 1, exit 3, resize 5). */
    class PtyShell internal constructor(
        private val link: Link, command: String, columns: Int, rows: Int,
        private val onOutput: (ByteArray, Int) -> Unit, private val onExit: (Int) -> Unit
    ) {
        @Volatile private var remote = 0
        @Volatile private var closed = false
        private val ended = java.util.concurrent.atomic.AtomicBoolean()

        init {
            link.send(A_OPEN, 1, 0, "shell,v2,pty:$command\u0000".toByteArray())
            val m = link.read()
            if (m.cmd != A_OKAY) { link.close(); throw IllegalStateException("adb refused the shell") }
            remote = m.a0
            resize(columns, rows)
            Thread({ pump() }, "MackDex-adb-pty").apply { isDaemon = true }.start()
        }

        private fun finish(code: Int) { if (ended.compareAndSet(false, true)) { link.close(); onExit(code) } }

        private fun pump() {
            var exit = 0
            var buf = ByteArray(0)
            try {
                while (true) {
                    val msg = link.read()
                    when (msg.cmd) {
                        A_WRTE -> {
                            link.send(A_OKAY, 1, remote)
                            // Frames can be split across messages: keep what is left over.
                            buf += msg.data
                            var i = 0
                            while (i + 5 <= buf.size) {
                                val id = buf[i].toInt()
                                val len = ByteBuffer.wrap(buf, i + 1, 4).order(ByteOrder.LITTLE_ENDIAN).int
                                if (len < 0 || len > MAX_DATA) throw java.io.IOException("bad shell frame")
                                if (i + 5 + len > buf.size) break
                                when (id) {
                                    1, 2 -> onOutput(buf.copyOfRange(i + 5, i + 5 + len), len)
                                    3 -> if (len > 0) exit = buf[i + 5].toInt() and 0xFF
                                }
                                i += 5 + len
                            }
                            buf = buf.copyOfRange(i, buf.size)
                        }
                        A_CLSE -> { try { link.send(A_CLSE, 1, remote) } catch (_: Exception) {}; break }
                        else -> {}
                    }
                }
            } catch (e: Exception) {
                if (!closed) exit = 255
            }
            finish(exit)
        }

        private fun frame(id: Int, data: ByteArray) {
            val b = ByteBuffer.allocate(5 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            b.put(id.toByte()).putInt(data.size).put(data)
            link.send(A_WRTE, 1, remote, b.array())
        }

        /** Keystrokes. Written whole; the daemon answers each write with an OKAY that the pump consumes. */
        fun write(data: ByteArray, offset: Int, count: Int) {
            if (closed) return
            var o = offset; var left = count
            while (left > 0) {
                val n = minOf(left, 4096)
                frame(0, data.copyOfRange(o, o + n)); o += n; left -= n
            }
        }

        fun resize(columns: Int, rows: Int) {
            if (closed) return
            try { frame(5, "${rows}x${columns},0x0".toByteArray()) } catch (_: Exception) {}
        }

        fun close() {
            if (closed) return
            closed = true
            try { link.send(A_CLSE, 1, remote) } catch (_: Exception) {}
            finish(0)
        }
    }

    private fun runOn(command: String, timeoutMs: Int, raw: Boolean = false): Output {
        connectLink(port, timeoutMs).use { link ->
            fun send(cmd: Int, a0: Int, a1: Int, data: ByteArray = ByteArray(0)) = link.send(cmd, a0, a1, data)
            fun read() = link.read()
            var msg: Link.Msg

            send(A_OPEN, 1, 0, (if (raw) command else "shell,v2,raw:$command").plus("\u0000").toByteArray())
            msg = read()
            if (raw) {
                // A plain service such as "tcpip:5555": it answers with a line of text, then the daemon closes the link.
                val text = StringBuilder()
                try { while (true) { val m = read(); if (m.cmd == A_WRTE) text.append(String(m.data)) else if (m.cmd == A_CLSE) break } } catch (_: Exception) {}
                return Output(text.toString(), true)
            }
            if (msg.cmd != A_OKAY) throw IllegalStateException("adb refused the shell")
            val remote = msg.a0
            val out = ByteArrayOutputStream()
            var exit = 0
            while (true) {
                msg = read()
                when (msg.cmd) {
                    A_WRTE -> {
                        send(A_OKAY, 1, remote)
                        // shell v2 framing: 1 byte id (1 stdout, 2 stderr, 3 exit), 4 byte length, payload.
                        var i = 0
                        val d = msg.data
                        while (i + 5 <= d.size) {
                            val id = d[i].toInt()
                            val len = ByteBuffer.wrap(d, i + 1, 4).order(ByteOrder.LITTLE_ENDIAN).int
                            if (i + 5 + len > d.size) break
                            when (id) {
                                1, 2 -> out.write(d, i + 5, len)
                                3 -> if (len > 0) exit = d[i + 5].toInt()
                            }
                            i += 5 + len
                        }
                    }
                    A_CLSE -> { send(A_CLSE, 1, remote); break }
                    else -> {}
                }
            }
            return Output(out.toString("UTF-8"), exit == 0)
        }
    }

    fun keyPair(context: Context): KeyPair = key(context)

    @Volatile private var cachedKey: KeyPair? = null

    /**
     * The key, read from private storage once. Synchronised: two threads asking at the same time when no
     * key exists yet (a connection check and a pairing, say) must not each make a different one, or the one
     * that was paired would be overwritten by the other.
     */
    @Synchronized private fun key(context: Context): KeyPair {
        cachedKey?.let { return it }
        val file = File(context.filesDir, "adb_key")
        if (file.exists()) {
            try {
                val bytes = file.readBytes()
                val len = ByteBuffer.wrap(bytes, 0, 4).int
                val priv = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(bytes.copyOfRange(4, 4 + len)))
                val pubBytes = bytes.copyOfRange(4 + len, bytes.size)
                val pub = KeyFactory.getInstance("RSA").generatePublic(java.security.spec.X509EncodedKeySpec(pubBytes))
                return KeyPair(pub, priv).also { cachedKey = it }
            } catch (e: Exception) { Log.w(TAG, "Stored key unreadable, making a new one", e) }
        }
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val priv = pair.private.encoded; val pub = pair.public.encoded
        file.writeBytes(ByteBuffer.allocate(4).putInt(priv.size).array() + priv + pub)
        file.setReadable(false, false); file.setReadable(true, true)
        cachedKey = pair
        return pair
    }

    /** This install's public key as the debug daemon lists it (base64, without the name). */
    private fun ownKeyBase64(context: Context): String = String(publicKeyBlob(key(context))).substringBefore(' ')

    /**
     * Forgets every older "mackdex@tablet" in the Paired devices list, so reinstalling does not leave a
     * new entry behind each time. Needs shell access; blocks; run off the main thread. Returns how many were removed.
     */
    fun forgetOldPairings(context: Context): Int = synchronized(tidyLock) { forgetOldPairingsLocked(context) }

    private val tidyLock = Any()

    private fun forgetOldPairingsLocked(context: Context): Int = try {
        val apk = context.applicationInfo.sourceDir
        val out = run("CLASSPATH=$apk app_process /system/bin io.github.mackdex.engine.PairedDevices ${ownKeyBase64(context)}", 15_000).text.trim()
        Log.i(TAG, "Paired devices tidy-up (own key ${ownKeyBase64(context).take(12)}..): $out")
        out.removePrefix("removed ").substringBefore(',').toIntOrNull() ?: 0
    } catch (e: Exception) { Log.w(TAG, "Paired devices tidy-up failed: ${e.javaClass.simpleName}"); 0 }

    private fun sign(key: KeyPair, token: ByteArray): ByteArray =
        Signature.getInstance("NONEwithRSA").run {
            initSign(key.private); update(SHA1_PREFIX + token); sign()
        }

    /** The public key in the layout adbd expects: a C struct of 32-bit words, then " name", base64 encoded. */
    internal fun publicKeyBlob(key: KeyPair): ByteArray {
        val pub = key.public as RSAPublicKey
        val n = pub.modulus
        val words = 64
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = n.mod(r32).modInverse(r32).negate().mod(r32).toInt()
        val rr = BigInteger.ONE.shiftLeft(2048 * 2).mod(n)
        val b = ByteBuffer.allocate(4 + 4 + 4 * words + 4 * words + 4).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(words).putInt(n0inv)
        fun putWords(v: BigInteger) {
            var x = v
            repeat(words) { b.putInt(x.mod(r32).toInt()); x = x.shiftRight(32) }
        }
        putWords(n); putWords(rr)
        b.putInt(pub.publicExponent.toInt())
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " mackdex@tablet\u0000").toByteArray()
    }
}
