package io.github.mackdex.spotlight

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.models.App
import io.github.mackdex.utils.Utils
import java.util.Locale

/**
 * Spotlight: one search field for applications, System Settings, quick sums and the web.
 * Return opens the highlighted result, the arrow keys move the highlight, Escape closes.
 */
class Spotlight(
    private val context: Context,
    private val windowManager: WindowManager,
    private val apps: () -> List<App>,
    private val launch: (App) -> Unit,
    private val open: (Intent) -> Unit
) {
    private class Row(
        val title: String,
        val subtitle: String?,
        val kind: String,
        val icon: Drawable?,
        val action: () -> Unit
    )

    private var root: View? = null
    private var field: EditText? = null
    private var list: RecyclerView? = null
    private var divider: View? = null
    private var rows: List<Row> = emptyList()
    private var selected = 0
    private val adapter = ResultAdapter()

    val isShowing get() = root != null

    fun toggle() = if (isShowing) hide() else show()

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    fun show() {
        if (isShowing) return
        val themed = ContextThemeWrapper(context, R.style.AppTheme_Dock)
        val view = LayoutInflater.from(themed).inflate(R.layout.spotlight, null)
        val card = view.findViewById<View>(R.id.spotlight_card)
        val screenWidth = context.resources.displayMetrics.widthPixels
        card.layoutParams = (card.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
            width = minOf(Utils.dpToPx(context, 640), (screenWidth * 0.9f).toInt())
        }
        val edit = view.findViewById<EditText>(R.id.spotlight_et)
        val results = view.findViewById<RecyclerView>(R.id.spotlight_results)
        results.layoutManager = LinearLayoutManager(context)
        results.adapter = adapter
        divider = view.findViewById(R.id.spotlight_divider)
        field = edit
        list = results
        // Tapping the dimmed screen around the card closes it.
        view.setOnClickListener { hide() }
        edit.addTextChangedListener { search(it?.toString().orEmpty()) }
        edit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) { runSelected(); true } else false
        }
        edit.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { move(1); true }
                KeyEvent.KEYCODE_DPAD_UP -> { move(-1); true }
                KeyEvent.KEYCODE_ENTER -> { runSelected(); true }
                KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK -> { hide(); true }
                else -> false
            }
        }

        val params = Utils.makeWindowParams(-1, -1, context)
        params.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        params.gravity = Gravity.TOP or Gravity.START
        windowManager.addView(view, params)
        root = view
        edit.requestFocus()
        search("")
        edit.post {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun hide() {
        val view = root ?: return
        root = null
        field = null
        // The adapter outlives each opening; a list still attached to it would be kept alive
        // (with its whole window) and would go on receiving every later update.
        list?.adapter = null
        list = null
        divider = null
        rows = emptyList()
        generation++
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun move(by: Int) {
        if (rows.isEmpty()) return
        val old = selected
        selected = (selected + by).coerceIn(0, rows.size - 1)
        adapter.notifyItemChanged(old)
        adapter.notifyItemChanged(selected)
        list?.scrollToPosition(selected)
    }

    private fun runSelected() {
        val row = rows.getOrNull(selected) ?: return
        hide()
        row.action()
    }

    private val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var generation = 0

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun show(newRows: List<Row>) {
        rows = newRows
        selected = 0
        adapter.notifyDataSetChanged()
        val any = rows.isNotEmpty()
        list?.isVisible = any
        divider?.isVisible = any
    }

    private fun search(query: String) {
        val id = ++generation
        if (query.isBlank()) {
            show(emptyList())
            if (prefs.getBoolean("spotlight_recents", false)) worker.execute {
                val recent = recentApps()
                main.post { if (id == generation && isShowing) show(recent) }
            }
            return
        }
        val text = query.trim()
        val quick = buildResults(text)
        show(quick)
        // Contacts and files take a moment, so they join the list when they arrive.
        val wantContacts = prefs.getBoolean("spotlight_contacts", false) &&
                granted(android.Manifest.permission.READ_CONTACTS)
        val wantFiles = prefs.getBoolean("spotlight_files", false)
        if (!wantContacts && !wantFiles) return
        worker.execute {
            // The user has typed on: this query's answer is no longer wanted.
            if (id != generation) return@execute
            val extra = ArrayList<Row>()
            if (wantContacts) extra += contacts(text)
            if (wantFiles) extra += files(text)
            if (extra.isEmpty()) return@execute
            main.post {
                if (id != generation || !isShowing) return@post
                // Slot them in ahead of System Settings and the web row.
                val web = quick.lastOrNull()
                val base = quick.dropLast(1)
                val settings = base.filter { it.kind == context.getString(R.string.spotlight_kind_settings) }
                val head = base - settings.toSet()
                show(head + extra + settings + listOfNotNull(web))
            }
        }
    }

    private fun contacts(query: String): List<Row> = try {
        val uri = android.provider.ContactsContract.Contacts.CONTENT_FILTER_URI.buildUpon()
            .appendPath(query).build()
        val out = ArrayList<Row>()
        val icon = ContextCompat.getDrawable(context, R.drawable.ic_user)
        context.contentResolver.query(
            uri,
            arrayOf(
                android.provider.ContactsContract.Contacts._ID,
                android.provider.ContactsContract.Contacts.LOOKUP_KEY,
                android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
            ), null, null, android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
        )?.use { c ->
            while (c.moveToNext() && out.size < 4) {
                val lookup = android.provider.ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1))
                out += Row(c.getString(2).orEmpty(), null, context.getString(R.string.spotlight_kind_contact), icon) {
                    open(Intent(Intent.ACTION_VIEW, lookup).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        out
    } catch (_: Exception) {
        emptyList()
    }

    private fun files(query: String): List<Row> = try {
        val out = ArrayList<Row>()
        val base = android.provider.MediaStore.Files.getContentUri("external")
        val escaped = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val icon = ContextCompat.getDrawable(context, R.drawable.ic_folder)
        context.contentResolver.query(
            base,
            arrayOf(
                android.provider.MediaStore.Files.FileColumns._ID,
                android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME,
                android.provider.MediaStore.Files.FileColumns.MIME_TYPE,
                android.provider.MediaStore.Files.FileColumns.RELATIVE_PATH
            ),
            "${android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\' AND " +
                    "${android.provider.MediaStore.Files.FileColumns.MIME_TYPE} IS NOT NULL",
            arrayOf("%$escaped%"),
            "${android.provider.MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < 5) {
                val file = android.content.ContentUris.withAppendedId(base, c.getLong(0))
                val mime = c.getString(2)
                out += Row(c.getString(1).orEmpty(), c.getString(3), context.getString(R.string.spotlight_kind_file), icon) {
                    open(
                        Intent(Intent.ACTION_VIEW).setDataAndType(file, mime)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    )
                }
            }
        }
        out
    } catch (_: Exception) {
        emptyList()
    }

    /** The apps used most recently, newest first. Needs usage access. */
    private fun recentApps(): List<Row> = try {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(now - 7L * 24 * 3600 * 1000, now)
        val last = LinkedHashMap<String, Long>()
        val event = android.app.usage.UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED)
                last[event.packageName] = event.timeStamp
        }
        val installed = apps().associateBy { it.packageName }
        last.entries.sortedByDescending { it.value }
            .mapNotNull { installed[it.key] }
            .filter { it.packageName != context.packageName }
            .take(6)
            .map { app -> Row(app.name, null, context.getString(R.string.spotlight_kind_recent), app.icon) { launch(app) } }
    } catch (_: Exception) {
        emptyList()
    }

    private fun buildResults(query: String): List<Row> {
        val out = ArrayList<Row>()
        val lower = query.lowercase(Locale.getDefault())

        Calculator.evaluate(query)?.let { value ->
            out += Row(value, query, context.getString(R.string.spotlight_kind_calc), null) {
                val clip = ClipData.newPlainText("result", value)
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
                Toast.makeText(context, context.getString(R.string.spotlight_copied, value), Toast.LENGTH_SHORT).show()
            }
        }

        val matches = apps().filter { it.name.lowercase(Locale.getDefault()).contains(lower) }
            .sortedWith(compareBy({ !it.name.lowercase(Locale.getDefault()).startsWith(lower) }, { it.name.lowercase(Locale.getDefault()) }))
            .take(6)
        for (app in matches)
            out += Row(app.name, null, context.getString(R.string.spotlight_kind_app), app.icon) { launch(app) }

        val settingIcon = ContextCompat.getDrawable(context, R.drawable.ic_settings)
        for ((nameRes, action) in SETTINGS) {
            val name = context.getString(nameRes)
            if (!name.lowercase(Locale.getDefault()).contains(lower)) continue
            // A page this device's Settings app does not have is not offered.
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (context.packageManager.resolveActivity(intent, 0) == null) continue
            out += Row(name, settingState(action), context.getString(R.string.spotlight_kind_settings), settingIcon) { open(intent) }
        }

        out += Row(
            context.getString(R.string.spotlight_web, query), null,
            context.getString(R.string.spotlight_kind_web), ContextCompat.getDrawable(context, R.drawable.ic_search)
        ) {
            open(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return out
    }

    private inner class ResultAdapter : RecyclerView.Adapter<ResultAdapter.Holder>() {
        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.sp_icon)
            val title: TextView = view.findViewById(R.id.sp_title)
            val subtitle: TextView = view.findViewById(R.id.sp_subtitle)
            val kind: TextView = view.findViewById(R.id.sp_kind)
        }

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
            LayoutInflater.from(parent.context).inflate(R.layout.spotlight_row, parent, false)
        )

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = rows[position]
            holder.title.text = row.title
            holder.subtitle.isVisible = row.subtitle != null
            holder.subtitle.text = row.subtitle
            holder.kind.text = row.kind
            holder.icon.setImageDrawable(row.icon)
            holder.icon.isVisible = row.icon != null
            holder.itemView.setBackgroundResource(
                if (position == selected) R.drawable.spotlight_row_selected else 0
            )
            holder.itemView.setOnClickListener {
                selected = holder.adapterPosition
                runSelected()
            }
        }
    }

    /** What a setting is at the moment, for the ones that have a state worth showing. */
    private fun settingState(action: String): String? = try {
        fun onOff(on: Boolean) = context.getString(if (on) R.string.spot_state_on else R.string.spot_state_off)
        when (action) {
            Settings.ACTION_WIFI_SETTINGS ->
                onOff((context.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).isWifiEnabled)
            Settings.ACTION_BLUETOOTH_SETTINGS ->
                onOff(context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled == true)
            Settings.ACTION_AIRPLANE_MODE_SETTINGS ->
                onOff(Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1)
            Intent.ACTION_POWER_USAGE_SUMMARY ->
                context.getString(R.string.spot_state_battery, context.getSystemService(android.os.BatteryManager::class.java).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY))
            else -> null
        }
    } catch (_: Exception) { null }

    private companion object {
        val SETTINGS = listOf(
            R.string.spot_set_wifi to Settings.ACTION_WIFI_SETTINGS,
            R.string.spot_set_bluetooth to Settings.ACTION_BLUETOOTH_SETTINGS,
            R.string.spot_set_network to Settings.ACTION_WIRELESS_SETTINGS,
            R.string.spot_set_airplane to Settings.ACTION_AIRPLANE_MODE_SETTINGS,
            R.string.spot_set_display to Settings.ACTION_DISPLAY_SETTINGS,
            R.string.spot_set_sound to Settings.ACTION_SOUND_SETTINGS,
            R.string.spot_set_battery to Intent.ACTION_POWER_USAGE_SUMMARY,
            R.string.spot_set_apps to Settings.ACTION_APPLICATION_SETTINGS,
            R.string.spot_set_storage to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
            R.string.spot_set_datetime to Settings.ACTION_DATE_SETTINGS,
            R.string.spot_set_locale to Settings.ACTION_LOCALE_SETTINGS,
            R.string.spot_set_keyboard to Settings.ACTION_INPUT_METHOD_SETTINGS,
            R.string.spot_set_accessibility to Settings.ACTION_ACCESSIBILITY_SETTINGS,
            R.string.spot_set_location to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            R.string.spot_set_privacy to Settings.ACTION_PRIVACY_SETTINGS,
            R.string.spot_set_developer to Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
            R.string.spot_set_syssettings to Settings.ACTION_SETTINGS
        )
    }
}
