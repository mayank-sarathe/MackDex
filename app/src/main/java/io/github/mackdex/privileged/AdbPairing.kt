package io.github.mackdex.privileged

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import org.conscrypt.Conscrypt
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket

/**
 * Pairs MackDex with this device's Wireless debugging, the way a computer does with
 * "Pair device with pairing code": TLS, then a SPAKE2 exchange seeded with the six-digit code,
 * then both sides swap their adb public keys.
 *
 * The packet layout follows AOSP's adb/pairing_connection; the structure of this client follows
 * Shizuku's (Apache-2.0).
 */
object AdbPairing {
    private const val TAG = "MackDex/AdbPairing"
    private const val VERSION: Byte = 1
    private const val TYPE_SPAKE2: Byte = 0
    private const val TYPE_PEER_INFO: Byte = 1
    private const val MAX_PEER_INFO = 8192
    private const val HEADER = 6
    private const val EXPORT_LABEL = "adb-label\u0000"

    class WrongCode : Exception("The pairing code was not accepted")

    /** Blocks. Returns true when the device accepted MackDex. Run off the main thread. */
    fun pair(context: Context, port: Int, code: String): Boolean {
        val key = AdbShell.keyPair(context)
        val tls = AdbTls.context(key)
        Socket("127.0.0.1", port).use { raw ->
            raw.tcpNoDelay = true
            raw.soTimeout = 15_000
            val ssl = tls.socketFactory.createSocket(raw, "127.0.0.1", port, true) as SSLSocket
            ssl.startHandshake()
            val input = DataInputStream(ssl.inputStream)
            val output = DataOutputStream(ssl.outputStream)

            val codeBytes = code.toByteArray()
            val exported = Conscrypt.exportKeyingMaterial(ssl, EXPORT_LABEL, null, 64)
            val password = codeBytes + exported
            val ctx = PairingContext.create(password) ?: error("Could not start the pairing handshake")
            try {
                fun send(type: Byte, payload: ByteArray) {
                    val h = ByteBuffer.allocate(HEADER).order(ByteOrder.BIG_ENDIAN).put(VERSION).put(type).putInt(payload.size)
                    output.write(h.array()); output.write(payload); output.flush()
                }
                fun receive(expected: Byte): ByteArray {
                    val h = ByteArray(HEADER); input.readFully(h)
                    val b = ByteBuffer.wrap(h).order(ByteOrder.BIG_ENDIAN)
                    val version = b.get(); val type = b.get(); val size = b.int
                    if (version != VERSION || type != expected || size <= 0 || size > MAX_PEER_INFO * 2) error("Unexpected pairing packet")
                    return ByteArray(size).also { input.readFully(it) }
                }

                send(TYPE_SPAKE2, ctx.msg)
                if (!ctx.initCipher(receive(TYPE_SPAKE2))) return false

                val info = ByteBuffer.allocate(MAX_PEER_INFO).order(ByteOrder.BIG_ENDIAN)
                info.put(0.toByte()) // ADB_RSA_PUB_KEY
                info.put(AdbShell.publicKeyBlob(key).let { if (it.size > MAX_PEER_INFO - 1) it.copyOf(MAX_PEER_INFO - 1) else it })
                send(TYPE_PEER_INFO, ctx.encrypt(info.array()) ?: return false)

                val theirs = ctx.decrypt(receive(TYPE_PEER_INFO)) ?: throw WrongCode()
                return theirs.size == MAX_PEER_INFO
            } finally {
                ctx.destroy()
            }
        }
    }

    /** Looks for a Wireless debugging service on this device and returns its port, or null. */
    fun discoverPort(context: Context, serviceType: String, timeoutMs: Long = 4_000): Int? {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val latch = CountDownLatch(1)
        val found = java.util.concurrent.atomic.AtomicInteger(0)
        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceResolved(info: NsdServiceInfo) {
                // Any device on the network with Wireless debugging on announces the same service.
                // Only this device's own is of use: its port is the one tried on localhost.
                if (!isThisDevice(info)) return
                found.set(info.port); latch.countDown()
            }
        }
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) { latch.countDown() }
            override fun onStopDiscoveryFailed(type: String, errorCode: Int) {}
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onServiceLost(info: NsdServiceInfo) {}
            @Suppress("DEPRECATION")
            override fun onServiceFound(info: NsdServiceInfo) { try { nsd.resolveService(info, resolveListener) } catch (_: Exception) {} }
        }
        try {
            nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discovery)
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            Log.w(TAG, "Discovery failed", e)
        } finally {
            try { nsd.stopServiceDiscovery(discovery) } catch (_: Exception) {}
        }
        return found.get().takeIf { it != 0 }
    }

    @Suppress("DEPRECATION")
    private fun isThisDevice(info: NsdServiceInfo): Boolean = try {
        val host = info.host
        host != null && (host.isLoopbackAddress || java.net.NetworkInterface.getByInetAddress(host) != null)
    } catch (e: Exception) { false }

    const val PAIRING_SERVICE = "_adb-tls-pairing._tcp"
    const val CONNECT_SERVICE = "_adb-tls-connect._tcp"
}
