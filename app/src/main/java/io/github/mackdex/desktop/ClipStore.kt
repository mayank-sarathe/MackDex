package io.github.mackdex.desktop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * What the clipboard history remembers: text and pictures, newest first, each of which can be pinned
 * (kept at the top), starred (kept when the history is cleared) or deleted. Pictures live as files in
 * the app's own storage; the list itself is a small piece of JSON in the preferences.
 *
 * It also keeps `clipboard_history`, the plain list of recent texts, which the clipboard widget reads.
 */
class ClipStore(private val context: Context) {

    class Item(
        val id: Long,
        /** The text, or null for a picture. */
        var text: String?,
        /** The picture's file name inside the clip folder, or null for text. */
        val image: String?,
        var pinned: Boolean = false,
        var starred: Boolean = false,
        val width: Int = 0,
        val height: Int = 0
    ) {
        val isImage get() = image != null
    }

    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val folder = File(context.filesDir, "clip").apply { mkdirs() }
    val items = ArrayList<Item>()

    /** Whether pictures are remembered at all (text always is, unless Private mode is on). */
    var keepImages: Boolean
        get() = prefs.getBoolean(KEEP_IMAGES, true)
        set(value) = prefs.edit { putBoolean(KEEP_IMAGES, value) }

    /** How many entries the history holds before the oldest unpinned, unstarred one goes. */
    var limit: Int
        get() = prefs.getInt(LIMIT, 40).coerceIn(10, 200)
        set(value) = prefs.edit { putInt(LIMIT, value) }

    /** Whether Clear history also removes pinned and starred entries. */
    var clearKeepsMarked: Boolean
        get() = prefs.getBoolean(CLEAR_KEEPS, true)
        set(value) = prefs.edit { putBoolean(CLEAR_KEEPS, value) }

    /** While on, nothing new is remembered. */
    var private: Boolean
        get() = prefs.getBoolean(PRIVATE, false)
        set(value) = prefs.edit { putBoolean(PRIVATE, value) }

    init { load() }

    fun file(item: Item): File? = item.image?.let { File(folder, it) }

    private fun load() {
        items.clear()
        try {
            val v2 = prefs.getString(KEY_V2, null)
            if (v2 != null) {
                val a = JSONArray(v2)
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val image = o.optString("image").ifEmpty { null }
                    // A picture whose file is gone is dropped rather than shown blank.
                    if (image != null && !File(folder, image).exists()) continue
                    items.add(Item(o.getLong("id"), o.optString("text").ifEmpty { null }.takeIf { image == null }, image,
                        o.optBoolean("pinned"), o.optBoolean("starred"), o.optInt("w"), o.optInt("h")))
                }
            } else {
                // The earlier history was a plain list of texts.
                val old = JSONArray(prefs.getString(KEY_V1, "[]"))
                for (i in 0 until old.length()) items.add(Item(System.nanoTime() + i, old.getString(i), null))
            }
        } catch (_: Exception) {}
    }

    private var saveScheduled = false

    fun save() {
        val a = JSONArray()
        items.forEach {
            a.put(JSONObject().put("id", it.id).put("text", it.text ?: "").put("image", it.image ?: "")
                .put("pinned", it.pinned).put("starred", it.starred).put("w", it.width).put("h", it.height))
        }
        val texts = JSONArray(); items.mapNotNull { it.text }.forEach { texts.put(it) }
        prefs.edit { putString(KEY_V2, a.toString()); putString(KEY_V1, texts.toString()) }
    }

    /** Newest first, with pinned ones above the rest. */
    fun sorted(): List<Item> = items.filter { it.pinned } + items.filter { !it.pinned }

    /** Remembers [text]. An earlier copy of the same text moves to the top and keeps its pin and star. */
    fun addText(text: String) {
        if (private || text.isBlank()) return
        val existing = items.firstOrNull { it.text == text }
        if (existing != null) { items.remove(existing); items.add(0, existing) }
        else items.add(0, Item(System.nanoTime(), text, null))
        trim(); save()
    }

    /** Remembers a picture, scaled down so that many of them do not fill the storage. */
    fun addImage(bitmap: Bitmap) {
        if (private || !keepImages) return
        val scaled = scale(bitmap, MAX_SIDE)
        val bytes = java.io.ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val digest = hash(bytes)
        // The same picture copied again moves to the top instead of being stored twice.
        val existing = items.firstOrNull { it.image == "$digest.png" }
        if (existing != null) { items.remove(existing); items.add(0, existing); save(); return }
        val name = "$digest.png"
        try { File(folder, name).writeBytes(bytes) } catch (_: Exception) { return }
        items.add(0, Item(System.nanoTime(), null, name, width = scaled.width, height = scaled.height))
        trim(); save()
    }

    fun delete(item: Item) {
        items.remove(item)
        item.image?.let { name -> if (items.none { it.image == name }) File(folder, name).delete() }
        save()
    }

    /**
     * Clears the history. Pinned and starred entries stay unless the setting says otherwise.
     * Returns how many entries were removed and how many were kept.
     */
    fun clear(): Pair<Int, Int> {
        val victims = items.filter { !clearKeepsMarked || (!it.pinned && !it.starred) }.toList()
        victims.forEach { items.remove(it) }
        // Picture files go once nothing refers to them.
        victims.forEach { v -> v.image?.let { name -> if (items.none { it.image == name }) File(folder, name).delete() } }
        save()
        return victims.size to items.size
    }

    private fun trim() {
        // The oldest go first, but never something pinned or starred.
        while (items.size > limit) {
            val victim = items.lastOrNull { !it.pinned && !it.starred } ?: break
            delete(victim)
        }
    }

    private fun scale(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val f = maxSide / longest.toFloat()
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
    }

    private fun hash(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }.take(24)

    /** A small copy of a stored picture for the list. */
    fun thumbnail(item: Item, size: Int): Bitmap? {
        val f = file(item) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        val sample = (maxOf(bounds.outWidth, bounds.outHeight) / size).coerceAtLeast(1)
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        private const val KEY_V1 = "clipboard_history"
        private const val KEY_V2 = "clipboard_items_v2"
        private const val PRIVATE = "clipboard_private"
        private const val KEEP_IMAGES = "clipboard_keep_images"
        private const val LIMIT = "clipboard_limit"
        private const val CLEAR_KEEPS = "clipboard_clear_keeps_marked"
        private const val MAX_SIDE = 1600
    }
}
