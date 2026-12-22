package io.github.mackdex.launchpad

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import io.github.mackdex.models.App
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * How the user arranged Launchpad: the order of the items and the folders they made.
 * Apps that were never moved fall in alphabetically after the arranged ones.
 */
class LaunchpadLayout(context: Context) {
    class Folder(val id: String, var name: String, val apps: MutableList<String>)

    sealed class Entry {
        abstract val key: String
        abstract val name: String

        class Single(val app: App) : Entry() {
            override val key get() = keyOf(app)
            override val name get() = app.name
        }

        class Group(val folder: Folder, val apps: List<App>) : Entry() {
            override val key get() = KEY_PREFIX + folder.id
            override val name get() = folder.name
        }
    }

    private val file = File(context.filesDir, "launchpad.json")
    private val order = ArrayList<String>()
    val folders = LinkedHashMap<String, Folder>()

    init {
        try {
            if (file.exists()) {
                val root = JSONObject(file.readText())
                root.optJSONArray("order")?.let { for (i in 0 until it.length()) order += it.getString(i) }
                root.optJSONArray("folders")?.let {
                    for (i in 0 until it.length()) {
                        val f = it.getJSONObject(i)
                        val apps = ArrayList<String>()
                        f.getJSONArray("apps").let { a -> for (j in 0 until a.length()) apps += a.getString(j) }
                        folders[f.getString("id")] = Folder(f.getString("id"), f.getString("name"), apps)
                    }
                }
            }
        } catch (_: Exception) {
            order.clear(); folders.clear()
        }
    }

    fun save() {
        val root = JSONObject()
        root.put("order", JSONArray(order))
        root.put("folders", JSONArray().also { list ->
            folders.values.forEach { f ->
                list.put(JSONObject().put("id", f.id).put("name", f.name).put("apps", JSONArray(f.apps)))
            }
        })
        file.writeText(root.toString())
    }

    /** The items to show, in order: folders with their apps, and the apps that are not in one. */
    fun arrange(all: List<App>): List<Entry> {
        val byPackage = LinkedHashMap<String, App>()
        all.forEach { byPackage.putIfAbsent(keyOf(it), it) }
        // A folder left with fewer than two apps dissolves; apps that were uninstalled drop out.
        folders.values.forEach { it.apps.retainAll(byPackage.keys) }
        // The one app left in a dissolved folder takes the folder's place instead of dropping to the end.
        for (f in folders.values.filter { it.apps.size < 2 }.toList()) {
            val at = order.indexOf(KEY_PREFIX + f.id)
            val last = f.apps.firstOrNull()
            if (at >= 0 && last != null) order[at] = last else if (at >= 0) order.removeAt(at)
            folders.remove(f.id)
        }
        val inFolders = folders.values.flatMap { it.apps }.toSet()
        val entries = LinkedHashMap<String, Entry>()
        for (key in order) {
            if (key.startsWith(KEY_PREFIX)) {
                folders[key.removePrefix(KEY_PREFIX)]?.let { f ->
                    entries[key] = Entry.Group(f, f.apps.mapNotNull { byPackage[it] })
                }
            } else if (key !in inFolders) byPackage[key]?.let { entries[key] = Entry.Single(it) }
        }
        folders.values.filter { KEY_PREFIX + it.id !in entries }.forEach {
            entries[KEY_PREFIX + it.id] = Entry.Group(it, it.apps.mapNotNull { p -> byPackage[p] })
        }
        byPackage.values.filter { keyOf(it) !in inFolders && keyOf(it) !in entries }
            .sortedBy { it.name.lowercase() }
            .forEach { entries[keyOf(it)] = Entry.Single(it) }
        return entries.values.toList()
    }

    /** Moves [key] next to [targetKey] in [current], the keys as they are shown now. */
    fun reorder(current: List<String>, key: String, targetKey: String, after: Boolean) {
        val list = current.toMutableList()
        list.remove(key)
        val at = list.indexOf(targetKey).let { if (it < 0) list.size else if (after) it + 1 else it }
        list.add(at, key)
        order.clear(); order.addAll(list)
        save()
    }

    /** Puts [dragged] on top of [target]: a new folder, or into the folder it landed on. */
    fun merge(current: List<String>, dragged: String, target: String) {
        if (target.startsWith(KEY_PREFIX)) {
            folders[target.removePrefix(KEY_PREFIX)]?.apps?.add(dragged)
            order.clear(); order.addAll(current.filter { it != dragged })
        } else {
            val id = System.currentTimeMillis().toString(36)
            folders[id] = Folder(id, "Folder", mutableListOf(target, dragged))
            val list = current.filter { it != dragged }.toMutableList()
            val at = list.indexOf(target).coerceAtLeast(0)
            list.removeAll { it == target }
            list.add(at.coerceAtMost(list.size), KEY_PREFIX + id)
            order.clear(); order.addAll(list)
        }
        save()
    }

    fun removeFromFolder(folderId: String, packageName: String, current: List<String>) {
        folders[folderId]?.apps?.remove(packageName)
        val list = current.toMutableList()
        val at = list.indexOf(KEY_PREFIX + folderId).let { if (it < 0) list.size else it + 1 }
        list.add(at, packageName)
        order.clear(); order.addAll(list)
        save()
    }

    fun rename(folderId: String, name: String) {
        folders[folderId]?.name = name.ifBlank { "Folder" }
        save()
    }

    companion object {
        /** Work Mode Browser (and the older Meetings entry) is a second launcher entry of MackDex's package; it needs a key of its own. */
        fun keyOf(app: App): String =
            if (app.componentName?.className?.endsWith("MeetingActivity") == true) app.packageName + "/meeting"
            else if (app.componentName?.className?.endsWith("WorkBrowserActivity") == true) app.packageName + "/browser" else app.packageName

        const val KEY_PREFIX = "folder:"
    }
}

/** The tile of a folder: a frosted square holding up to nine small icons. */
class FolderIconDrawable(private val icons: List<Drawable>) : Drawable() {
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val radius = b.width() * 0.22f
        canvas.drawRoundRect(RectF(b), radius, radius, back)
        val pad = b.width() * 0.1f
        // Up to four apps fill the tile two by two; more are shown three by three.
        val across = if (icons.size <= 4) 2 else 3
        val cell = (b.width() - pad * 2) / across
        icons.take(9).forEachIndexed { i, icon ->
            val d = icon.constantState?.newDrawable()?.mutate() ?: icon
            val x = b.left + pad + (i % across) * cell
            val y = b.top + pad + (i / across) * cell
            val inset = cell * 0.08f
            d.setBounds((x + inset).toInt(), (y + inset).toInt(), (x + cell - inset).toInt(), (y + cell - inset).toInt())
            d.draw(canvas)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth() = 128
    override fun getIntrinsicHeight() = 128
}
