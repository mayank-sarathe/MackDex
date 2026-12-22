package io.github.mackdex.utils

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Oh My Zsh, fetched only when the person asks for it (Terminal menu, Oh My Zsh). The Android phone has no
 * git, so this downloads the project's source archive over HTTPS and unpacks it itself, refusing any entry
 * that would land outside the target folder. The archive is not pinned to a checksum: it follows the
 * project's default branch, like `git clone` would.
 */
object OhMyZsh {
    const val URL = "https://codeload.github.com/ohmyzsh/ohmyzsh/tar.gz/refs/heads/master"
    private const val MAX_DOWNLOAD = 60L * 1024 * 1024
    private const val MAX_UNPACKED = 200L * 1024 * 1024

    fun dir(context: Context) = File(context.filesDir, ".oh-my-zsh")
    fun isInstalled(context: Context) = File(dir(context), "oh-my-zsh.sh").isFile

    fun remove(context: Context) { dir(context).deleteRecursively() }

    /** The two plugins most people add: grey history suggestions, and colouring of the line being typed. */
    val PLUGINS = listOf("zsh-autosuggestions", "zsh-syntax-highlighting")
    private fun pluginDir(context: Context, name: String) = File(dir(context), "custom/plugins/$name")
    fun pluginsInstalled(context: Context) = PLUGINS.all { File(pluginDir(context, it), "$it.plugin.zsh").isFile }

    /** Downloads each plugin's source archive (github.com/zsh-users) into Oh My Zsh's custom/plugins. Null on success. */
    fun installPlugins(context: Context, progress: (String) -> Unit): String? {
        if (!isInstalled(context)) return "Oh My Zsh is not installed"
        for (name in PLUGINS) {
            if (File(pluginDir(context, name), "$name.plugin.zsh").isFile) continue
            val tmp = File(context.cacheDir, "$name.tar.gz")
            val stage = File(context.filesDir, ".$name.new")
            try {
                progress("Downloading $name...")
                val c = URL("https://codeload.github.com/zsh-users/$name/tar.gz/refs/heads/master").openConnection() as HttpURLConnection
                c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
                if (c.responseCode != 200) return "$name: download failed (HTTP ${c.responseCode})"
                var got = 0L
                c.inputStream.use { i -> tmp.outputStream().use { o ->
                    val buf = ByteArray(32 * 1024)
                    while (true) { val n = i.read(buf); if (n < 0) break; got += n; if (got > 5L * 1024 * 1024) return "$name: download is larger than expected; stopped"; o.write(buf, 0, n) }
                } }
                stage.deleteRecursively(); stage.mkdirs()
                GZIPInputStream(tmp.inputStream().buffered()).use { untar(it, stage) }
                if (!File(stage, "$name.plugin.zsh").isFile) { stage.deleteRecursively(); return "$name: the archive did not look right" }
                val target = pluginDir(context, name)
                target.deleteRecursively(); target.parentFile?.mkdirs()
                if (!stage.renameTo(target)) return "$name: could not put it in place"
            } catch (e: Exception) {
                stage.deleteRecursively(); return "$name: ${e.message ?: e.javaClass.simpleName}"
            } finally { tmp.delete() }
        }
        return null
    }

    /** Downloads and unpacks. Returns null on success, else a short reason. Run on a background thread. */
    fun install(context: Context, progress: (String) -> Unit): String? {
        val tmpFile = File(context.cacheDir, "ohmyzsh.tar.gz")
        val stage = File(context.filesDir, ".oh-my-zsh.new")
        try {
            progress("Downloading...")
            val c = URL(URL).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
            if (c.responseCode != 200) return "download failed (HTTP ${c.responseCode})"
            var got = 0L
            c.inputStream.use { i -> tmpFile.outputStream().use { o ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = i.read(buf); if (n < 0) break
                    got += n; if (got > MAX_DOWNLOAD) return "download is larger than expected; stopped"
                    o.write(buf, 0, n)
                }
            } }
            progress("Unpacking...")
            stage.deleteRecursively(); stage.mkdirs()
            GZIPInputStream(tmpFile.inputStream().buffered()).use { untar(it, stage) }
            if (!File(stage, "oh-my-zsh.sh").isFile) { stage.deleteRecursively(); return "the archive did not look like Oh My Zsh" }
            dir(context).deleteRecursively()
            if (!stage.renameTo(dir(context))) return "could not put it in place"
            return null
        } catch (e: Exception) {
            stage.deleteRecursively()
            return e.message ?: e.javaClass.simpleName
        } finally { tmpFile.delete() }
    }

    private fun readFully(i: InputStream, b: ByteArray): Boolean {
        var o = 0
        while (o < b.size) { val n = i.read(b, o, b.size - o); if (n < 0) return if (o == 0) false else throw EOFException("cut-off archive"); o += n }
        return true
    }

    private fun text(h: ByteArray, off: Int, len: Int): String {
        var e = off; while (e < off + len && h[e].toInt() != 0) e++
        return String(h, off, e - off, Charsets.UTF_8)
    }

    private fun skip(i: InputStream, n: Long) { var left = n; val b = ByteArray(8192); while (left > 0) { val r = i.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (r < 0) throw EOFException(); left -= r } }

    /** A small tar reader: files and folders only (links are skipped), first path part stripped, no escapes. */
    private fun untar(input: InputStream, root: File) {
        val rootPath = root.canonicalPath
        val h = ByteArray(512)
        var longName: String? = null
        var total = 0L
        while (readFully(input, h)) {
            if (h.all { it.toInt() == 0 }) break
            val size = text(h, 124, 12).trim().ifEmpty { "0" }.toLong(8)
            val type = h[156].toInt().toChar()
            val padded = (size + 511) / 512 * 512
            when (type) {
                'L' -> { val b = ByteArrayOutputStream(); val d = ByteArray(size.toInt()); readFully(input, d); b.write(d); skip(input, padded - size); longName = String(b.toByteArray(), Charsets.UTF_8).trimEnd('\u0000'); continue }
                'x', 'g' -> { skip(input, padded); continue }   // extended headers: names in this archive are ordinary
            }
            var name = longName ?: text(h, 0, 100).let { n -> text(h, 345, 155).let { p -> if (p.isNotEmpty()) "$p/$n" else n } }
            longName = null
            val parts = name.split('/').filter { it.isNotEmpty() }.drop(1)   // drop "ohmyzsh-master"
            val ok = parts.isNotEmpty() && parts.none { it == ".." || it == "." }
            if (!ok || (type != '0' && type != '\u0000' && type != '5')) { skip(input, padded); continue }
            val out = File(root, parts.joinToString("/"))
            if (!out.canonicalPath.startsWith("$rootPath/")) { skip(input, padded); continue }
            if (type == '5') { out.mkdirs(); skip(input, padded); continue }
            total += size; if (total > MAX_UNPACKED) throw java.io.IOException("unpacked size is larger than expected")
            out.parentFile?.mkdirs()
            out.outputStream().use { o ->
                var left = size; val b = ByteArray(32 * 1024)
                while (left > 0) { val r = input.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (r < 0) throw EOFException(); o.write(b, 0, r); left -= r }
            }
            skip(input, padded - size)
        }
    }
}
