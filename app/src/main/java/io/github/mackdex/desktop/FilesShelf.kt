package io.github.mackdex.desktop

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.privileged.ShizukuManager
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Two cards of files for the desktop, after the ChromeOS shelf's tray: "Pinned files" (the ones the
 * user pinned, with suggestions from the recent files under them) and "Screen captures" (the latest
 * screenshots and snips). It is shown by the ChromeOS shelf and under the clipboard history in every
 * layout. Press and hold a suggested file to pin it, and a pinned one to unpin it.
 */
class FilesShelf(private val context: Context, private val layout: () -> ShellLayout, private val open: (Intent) -> Unit) {

    private class FileEntry(val uri: Uri, val name: String, val mime: String?)

    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var pinned = ArrayList<FileEntry>()
    private var suggested = emptyList<FileEntry>()
    private var captures = emptyList<FileEntry>()
    private var suggestedOpen = true
    private var host: LinearLayout? = null
    private var accessAsked = false

    /** Follows the device's files while the cards are open: a new screenshot or download appears, a deleted file goes. */
    private val observer = object : android.database.ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            main.removeCallbacks(refresh)
            main.postDelayed(refresh, 500)
        }
    }
    private val refresh = Runnable { if (host != null) reload() }

    /** Watches what the cards show that is not in the device's files: favourite apps, pinned files, and Clear history. */
    private var lastSignature = ""
    private val watch = object : Runnable {
        override fun run() {
            if (host == null) return
            val sig = signature()
            if (sig != lastSignature) {
                lastSignature = sig
                val fromPrefs = loadPinned()
                if (fromPrefs.map { it.uri } != pinned.map { it.uri }) pinned = fromPrefs
                reload(); render()
            }
            main.postDelayed(this, 1500)
        }
    }

    private fun signature(): String =
        (prefs.getString(PINNED, "") ?: "") + "|" + favoritesText() + "|" + prefs.getLong(CLEARED_AT, 0)

    private fun favoritesText(): String = try { java.io.File(context.filesDir, AppUtils.PINNED_LIST).readText() } catch (_: Exception) { "" }

    /** Clear history: the capture and suggestion cards start empty again; only what is made from now on shows. */
    fun clearAll() {
        prefs.edit { putLong(CLEARED_AT, System.currentTimeMillis() / 1000) }
        captures = emptyList(); suggested = emptyList()
        lastSignature = signature()
        render()
    }

    private fun dp(v: Int) = Utils.dpToPx(context, v)
    private val accent get() = WinStyle(layout()).accent

    /** The two cards, filled in as soon as the files are read. */
    fun build(): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        host = column
        pinned = loadPinned()
        render()
        reload()
        try {
            context.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer)
        } catch (_: Exception) {}
        lastSignature = signature()
        main.postDelayed(watch, 1500)
        return column
    }

    /** Drops the view and stops waiting for results. */
    fun release() {
        host = null
        main.removeCallbacks(refresh); main.removeCallbacks(watch)
        try { context.contentResolver.unregisterContentObserver(observer) } catch (_: Exception) {}
        worker.shutdownNow()
    }

    // Reading the files -----------------------------------------------------------------------------

    private fun hasAccess() = Environment.isExternalStorageManager()

    private fun reload() {
        if (host == null || worker.isShutdown) return   // closed while the permission was being granted
        if (!hasAccess()) {
            // Reading files takes the all-files permission. It is given once, through MackDex's own
            // helper, the first time a card that lists files is opened.
            if (!accessAsked) {
                accessAsked = true
                CoroutineScope(Dispatchers.IO).launch {
                    ShizukuManager.exec("appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow")
                    ShizukuManager.exec("pm grant ${context.packageName} android.permission.READ_MEDIA_IMAGES")
                    main.post { reload() }
                }
            }
            return
        }
        worker.execute {
            val recent = recentFiles(24)
            val shots = screenCaptures(3)
            // A pinned file that has been deleted or moved since is let go rather than shown as a dead button.
            val alive = pinned.filter { exists(it.uri) }
            main.post {
                if (host == null) return@post
                if (alive.size != pinned.size) {
                    android.util.Log.w("MackDex/Files", "Dropping pinned files that no longer exist: ${pinned.filter { p -> alive.none { it.uri == p.uri } }.map { it.uri }}")
                    pinned = ArrayList(alive); savePinned()
                }
                val keep = pinned.map { it.uri }.toSet()
                suggested = recent.filter { it.uri !in keep }.take(4)
                captures = shots
                render()
            }
        }
    }

    private fun exists(uri: Uri): Boolean = try {
        if (uri.authority == MediaStore.AUTHORITY)
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: true
        else context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (_: SecurityException) { true } catch (_: Exception) { false }

    private fun recentFiles(limit: Int): List<FileEntry> = try {
        val base = MediaStore.Files.getContentUri("external")
        val out = ArrayList<FileEntry>()
        context.contentResolver.query(
            base,
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MIME_TYPE),
            "${MediaStore.Files.FileColumns.MIME_TYPE} IS NOT NULL AND ${MediaStore.Files.FileColumns.SIZE} > 0 AND " +
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} NOT LIKE '.%' AND ${MediaStore.Files.FileColumns.DATE_ADDED} > ?",
            arrayOf(prefs.getLong(CLEARED_AT, 0).toString()),
            "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                val mime = c.getString(2)
                val id = c.getLong(0)
                // Pictures are asked for through the pictures collection, so that they have a thumbnail.
                val uri = if (mime?.startsWith("image/") == true) ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                else ContentUris.withAppendedId(base, id)
                out += FileEntry(uri, c.getString(1).orEmpty(), mime)
            }
        }
        out
    } catch (_: Exception) { emptyList() }

    private fun screenCaptures(limit: Int): List<FileEntry> = try {
        val out = ArrayList<FileEntry>()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.MIME_TYPE),
            "(${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?) AND ${MediaStore.Images.Media.DISPLAY_NAME} NOT LIKE '.%' AND ${MediaStore.Images.Media.DATE_ADDED} > ?",
            arrayOf("%Screenshot%", "%MackDex%", prefs.getLong(CLEARED_AT, 0).toString()),
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < limit)
                out += FileEntry(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)), c.getString(1).orEmpty(), c.getString(2))
        }
        out
    } catch (_: Exception) { emptyList() }

    // Pinned files are remembered by their address; one that has been deleted since is dropped when read.
    private fun loadPinned(): ArrayList<FileEntry> {
        val out = ArrayList<FileEntry>()
        try {
            val a = JSONArray(prefs.getString(PINNED, "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { out += FileEntry(Uri.parse(it.getString("uri")), it.getString("name"), it.optString("mime").ifEmpty { null }) }
        } catch (_: Exception) {}
        return out
    }

    private fun savePinned() {
        val a = JSONArray()
        pinned.forEach { a.put(JSONObject().put("uri", it.uri.toString()).put("name", it.name).put("mime", it.mime ?: "")) }
        prefs.edit { putString(PINNED, a.toString()) }
    }

    private fun toggle(entry: FileEntry) {
        val existing = pinned.firstOrNull { it.uri == entry.uri }
        if (existing != null) pinned.remove(existing) else pinned.add(0, entry)
        savePinned()
        suggested = suggested.filter { s -> pinned.none { it.uri == s.uri } }
        reload()
        render()
    }

    // Drawing ----------------------------------------------------------------------------------------

    private fun card(title: String, content: LinearLayout.() -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(0x22FFFFFF); cornerRadius = dp(18).toFloat() }
        setPadding(dp(14), dp(12), dp(14), dp(14))
        addView(TextView(context).apply {
            text = title; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setTypeface(typeface, Typeface.BOLD)
        })
        content()
    }

    private fun small(text: String, color: Int = 0xCCFFFFFF.toInt(), sp: Float = 12.5f) = TextView(context).apply {
        this.text = text; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    }

    private fun thumb(entry: FileEntry, size: Int): View {
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true }
        if (entry.mime?.startsWith("image/") == true) {
            image.background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dp(size / 2).toFloat() }
            worker.execute {
                val bmp = try { context.contentResolver.loadThumbnail(entry.uri, Size(size * 2, size * 2), null) } catch (_: Exception) { null }
                main.post { if (host != null && bmp != null) image.setImageBitmap(bmp) }
            }
        } else {
            image.scaleType = ImageView.ScaleType.CENTER_INSIDE
            image.setPadding(dp(5), dp(5), dp(5), dp(5))
            image.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_file)?.mutate()?.apply { setTint(accent) })
        }
        return image
    }

    private fun chip(entry: FileEntry, isPinned: Boolean) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(7), dp(6), dp(7))
        background = GradientDrawable().apply { setColor(if (isPinned) (accent and 0x00FFFFFF) or 0x33000000 else 0x22FFFFFF); cornerRadius = dp(12).toFloat() }
        addView(thumb(entry, 24).apply { }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
        addView(small(entry.name, Color.WHITE, 12f).apply {
            isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }, LinearLayout.LayoutParams(0, -2, 1f))
        // A visible pin: it pins a suggestion, and unpins a pinned file.
        addView(ImageView(context).apply {
            setImageResource(if (isPinned) R.drawable.ic_unpin else R.drawable.ic_pin)
            setColorFilter(0xCCFFFFFF.toInt()); setPadding(dp(4), dp(4), dp(4), dp(4)); isClickable = true
            contentDescription = context.getString(if (isPinned) R.string.unpin else R.string.pin)
            setOnClickListener { toggle(entry) }
        }, LinearLayout.LayoutParams(dp(26), dp(26)))
        isClickable = true
        setOnClickListener { open(Intent(Intent.ACTION_VIEW).setDataAndType(entry.uri, entry.mime).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        setOnLongClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); toggle(entry); true }
    }

    private fun grid(entries: List<FileEntry>, isPinned: Boolean) = GridLayout(context).apply {
        columnCount = 2
        entries.forEach { e ->
            addView(chip(e, isPinned), GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
    }

    private fun render() {
        val column = host ?: return
        column.removeAllViews()
        column.addView(card(context.getString(R.string.files_pinned)) {
            val favorites = favoriteApps()
            if (pinned.isEmpty() && favorites.isEmpty()) addView(small(context.getString(R.string.files_pinned_help)).apply { setPadding(0, dp(8), 0, dp(6)) })
            if (favorites.isNotEmpty()) addView(appIcons(favorites), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(2) })
            if (pinned.isNotEmpty()) addView(grid(pinned, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            addView(small(context.getString(R.string.files_pin_file), accent, 12.5f).apply {
                setPadding(0, dp(10), 0, dp(2)); isClickable = true
                setOnClickListener { open(Intent(context, io.github.mackdex.activities.PinFileActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            })
            // The suggestions fold away like the ChromeOS card's arrow.
            val head = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, dp(4)) }
            head.addView(small(context.getString(R.string.files_suggested)), LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(TextView(context).apply { text = if (suggestedOpen) "⌃" else "⌄"; setTextColor(0xCCFFFFFF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) })
            head.setOnClickListener { suggestedOpen = !suggestedOpen; render() }
            addView(head)
            if (suggestedOpen) {
                if (suggested.isEmpty()) addView(small(context.getString(if (hasAccess()) R.string.files_none else R.string.files_waiting), 0x99FFFFFF.toInt(), 12f).apply {
                    setPadding(0, dp(4), 0, 0)
                    // Without access the hint is also the way to give it: it opens the all-files setting for MackDex.
                    if (!hasAccess()) setOnClickListener {
                        open(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                })
                else addView(grid(suggested, false))
            }
        })
        column.addView(card(context.getString(R.string.files_captures)) {
            if (captures.isEmpty()) addView(small(context.getString(R.string.files_no_captures), 0x99FFFFFF.toInt(), 12f).apply { setPadding(0, dp(8), 0, 0) })
            else {
                val row = LinearLayout(context)
                captures.forEach { shot ->
                    row.addView(thumbRect(shot), LinearLayout.LayoutParams(0, dp(78), 1f).apply { marginEnd = dp(8) })
                }
                addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun thumbRect(entry: FileEntry): View = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
        background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dp(10).toFloat() }
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(10).toFloat()) }
        }
        worker.execute {
            val bmp = try { context.contentResolver.loadThumbnail(entry.uri, Size(400, 260), null) } catch (_: Exception) { null }
            main.post { if (host != null && bmp != null) setImageBitmap(bmp) }
        }
        setOnClickListener { open(Intent(Intent.ACTION_VIEW).setDataAndType(entry.uri, entry.mime).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    }

    /** The apps the person pinned to favourites (from any app's menu), in the order they were pinned. */
    private fun favoriteApps(): List<io.github.mackdex.models.App> = try { AppUtils.getPinnedApps(context, AppUtils.PINNED_LIST) } catch (_: Exception) { emptyList() }

    private fun appIcons(apps: List<io.github.mackdex.models.App>) = LinearLayout(context).apply {
        apps.take(8).forEach { app ->
            addView(ImageView(context).apply {
                setImageDrawable(app.icon)
                contentDescription = app.name
                isClickable = true
                setOnClickListener { context.packageManager.getLaunchIntentForPackage(app.packageName)?.let { open(io.github.mackdex.workmode.WorkMode.withLayout(context, it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) } }
                // Press and hold takes it off the favourites.
                setOnLongClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    AppUtils.unpinApp(context, app.packageName, AppUtils.PINNED_LIST)
                    lastSignature = ""; true
                }
            }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(12) })
        }
    }

    companion object { private const val PINNED = "pinned_files"; private const val CLEARED_AT = "files_shelf_cleared_at" }
}
