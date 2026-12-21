package io.github.mackdex.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.adapters.AppAdapter
import io.github.mackdex.models.App
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.Utils
import java.util.Locale
import android.widget.PopupWindow
import io.github.mackdex.notif.CalendarEvents
import io.github.mackdex.notif.Weather
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.preference.PreferenceManager
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/**
 * The Windows 10 Start menu: a narrow rail of user, files, settings and power on the left,
 * an alphabetical list of every app in the middle, and a block of square tiles on the right.
 */
class Win10StartMenu(
    private val context: Context,
    private val windowManager: WindowManager,
    private val listener: AppAdapter.OnAppClickListener,
    private val callbacks: StartMenu.Callbacks
) {
    private var root: LinearLayout? = null
    private var apps: List<App> = emptyList()
    private var list: RecyclerView? = null
    private lateinit var search: EditText
    private var userIcon: android.graphics.Bitmap? = null

    val isShowing get() = root != null

    fun setUser(@Suppress("UNUSED_PARAMETER") name: String?, icon: android.graphics.Bitmap?) {
        userIcon = icon
    }

    fun setApps(all: List<App>) {
        apps = all.sortedBy { it.name.lowercase(Locale.getDefault()) }
        if (isShowing) refresh()
    }

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    @SuppressLint("ClickableViewAccessibility")
    fun show(taskbarHeight: Int, screenWidth: Int, screenHeight: Int) {
        if (isShowing) return
        val width = dp(820).coerceAtMost(screenWidth)
        val height = dp(600).coerceAtMost(screenHeight - taskbarHeight)
        val params = Utils.makeWindowParams(width, height, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = Gravity.BOTTOM or Gravity.START
        params.y = taskbarHeight
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING

        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xF2202020.toInt())
            elevation = dp(8).toFloat()
        }
        menu.addView(rail(), LinearLayout.LayoutParams(dp(52), -1))

        val middle = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        search = EditText(context).apply {
            hint = context.getString(R.string.win10_search_hint)
            setHintTextColor(0xFF9A9A9A.toInt())
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            setPadding(dp(12), 0, dp(12), 0)
            setBackgroundColor(0xFF333333.toInt())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                // Typing only changes the list of apps: the live tiles (weather, calendar, clock) are left alone.
                override fun afterTextChanged(s: Editable?) = refreshList()
            })
            setOnEditorActionListener { _, _, _ ->
                (results().getOrNull(selected) ?: results().firstOrNull())?.let { listener.onAppClicked(it, this) }
                true
            }
            setOnKeyListener { _, code, e ->
                if (code == KeyEvent.KEYCODE_ESCAPE && e.action == KeyEvent.ACTION_UP) { callbacks.dismiss(); true }
                else if (e.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN) { move(1); true }
                else if (e.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_UP) { move(-1); true }
                else false
            }
        }
        middle.addView(search, LinearLayout.LayoutParams(-1, dp(38)).apply { setMargins(dp(10), dp(10), dp(10), dp(6)) })
        list = RecyclerView(context).apply { layoutManager = LinearLayoutManager(context) }
        middle.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        menu.addView(middle, LinearLayout.LayoutParams(dp(270), -1))

        val tiles = RecyclerView(context).apply {
            val manager = GridLayoutManager(context, SPANS)
            manager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = tileRows.getOrNull(position)?.span ?: SPANS
            }
            layoutManager = manager
            setPadding(dp(14), dp(8), dp(14), dp(14))
            clipToPadding = false
            adapter = TileAdapter()
            tag = "tiles"
        }
        menu.addView(tiles, LinearLayout.LayoutParams(0, -1, 1f))

        menu.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) callbacks.dismiss(); false }
        menu.alpha = 0f
        menu.translationY = dp(40).toFloat()
        windowManager.addView(menu, params)
        menu.animate().alpha(1f).translationY(0f).setDuration(170).setInterpolator(DecelerateInterpolator()).start()
        root = menu
        refresh()
        search.requestFocus()
    }

    fun hide() {
        val menu = root ?: return
        root = null
        try { windowManager.removeView(menu) } catch (_: IllegalArgumentException) {}
    }

    private var selected = -1

    private fun move(delta: Int) {
        val count = results().size
        if (count == 0) return
        selected = if (selected < 0) 0 else (selected + delta).coerceIn(0, count - 1)
        val adapter = list?.adapter as? AppRows ?: return
        adapter.notifyDataSetChanged()
        adapter.positionOf(results()[selected])?.let { list?.scrollToPosition(it) }
    }

    private fun results(): List<App> {
        val q = search.text.toString().trim().lowercase(Locale.getDefault())
        return if (q.isEmpty()) apps else apps.filter { it.name.lowercase(Locale.getDefault()).contains(q) }
    }

    private fun refresh() {
        refreshList()
        rebuildTiles()
    }

    private fun refreshList() {
        selected = -1
        list?.adapter = AppRows(results(), search.text.isEmpty())
    }

    private val railLabels = mutableListOf<TextView>()
    private var railWide = false
    private var railView: LinearLayout? = null

    private fun railRow(icon: Int, label: Int, action: () -> Unit, avatar: android.graphics.Bitmap? = null): View {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            foreground = ripple()
            setOnClickListener { action() }
            contentDescription = context.getString(label)
        }
        row.addView(ImageView(context).apply {
            if (avatar != null) setImageBitmap(avatar) else { setImageResource(icon); setColorFilter(Color.WHITE) }
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }, LinearLayout.LayoutParams(dp(52), dp(48)))
        val text = TextView(context).apply {
            this.text = context.getString(label)
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            visibility = View.GONE
        }
        railLabels.add(text)
        row.addView(text)
        return row
    }

    private fun rail(): View {
        railLabels.clear()
        // The rail is rebuilt narrow every time the menu opens, so the flag starts from there too.
        railWide = false
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF1A1A1A.toInt())
        }
        railView = column
        // The menu button widens the rail so the labels show, as on Windows 10.
        column.addView(railRow(R.drawable.ic_apps_menu, R.string.start_all_apps, {
            railWide = !railWide
            railLabels.forEach { it.visibility = if (railWide) View.VISIBLE else View.GONE }
            root?.let { r -> (r.getChildAt(0).layoutParams as LinearLayout.LayoutParams).width = if (railWide) dp(200) else dp(52); r.requestLayout() }
        }), LinearLayout.LayoutParams(-1, dp(48)))
        column.addView(View(context), LinearLayout.LayoutParams(-1, 0, 1f))
        column.addView(railRow(R.drawable.ic_user, R.string.win10_user, { callbacks.account() }, userIcon), LinearLayout.LayoutParams(-1, dp(48)))
        column.addView(railRow(R.drawable.ic_folder, R.string.win10_files, { callbacks.files() }), LinearLayout.LayoutParams(-1, dp(48)))
        column.addView(railRow(R.drawable.ic_settings, R.string.win10_settings, { callbacks.settings() }), LinearLayout.LayoutParams(-1, dp(48)))
        column.addView(railRow(R.drawable.ic_power, R.string.win10_power, { callbacks.power() }), LinearLayout.LayoutParams(-1, dp(48)))
        return column
    }

    private fun ripple() = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { setColor(Color.WHITE) }
    )

    private inner class Holder(view: View) : RecyclerView.ViewHolder(view)

    /** Alphabetical list with a letter heading before each group (none while searching). */
    private inner class AppRows(apps: List<App>, letters: Boolean) : RecyclerView.Adapter<Holder>() {
        private val rows: List<Any> = buildList {
            var current = ' '
            apps.forEach {
                val first = it.name.firstOrNull()?.uppercaseChar() ?: '#'
                val key = if (first.isLetter()) first else '#'
                if (letters && key != current) { current = key; add(key.toString()) }
                add(it)
            }
        }
        fun positionOf(app: App) = rows.indexOf(app).takeIf { it >= 0 }
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val view: View = if (type == 0) TextView(context).apply {
                setTextColor(0xFF4CA6FF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(14), dp(10), dp(10), dp(4)); layoutParams = ViewGroup.LayoutParams(-1, -2); tag = "label"
            } else LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(6), dp(10), dp(6))
                isClickable = true; isFocusable = true; foreground = ripple()
                layoutParams = ViewGroup.LayoutParams(-1, -2)
                addView(ImageView(context).apply { tag = "icon" }, LinearLayout.LayoutParams(dp(26), dp(26)))
                addView(TextView(context).apply {
                    tag = "label"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(dp(12), 0, 0, 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }
            return Holder(view)
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = rows[position]
            val label = (holder.itemView.findViewWithTag<TextView>("label")) ?: holder.itemView as TextView
            if (row is App) {
                label.text = row.name
                holder.itemView.findViewWithTag<ImageView>("icon").setImageDrawable(row.icon)
                holder.itemView.setOnClickListener { listener.onAppClicked(row, holder.itemView) }
                holder.itemView.setOnLongClickListener {
                    popup(it, listOf(context.getString(R.string.win10_pin) to { pin(row) }, context.getString(R.string.win10_more) to { listener.onAppLongClicked(row, it) }))
                    true
                }
                holder.itemView.setBackgroundColor(if (results().getOrNull(selected) === row) 0xFF3A3A3A.toInt() else 0x00000000)
            } else label.text = row.toString()
        }
    }

    // ------------------------------------------------------------------ tiles

    private companion object {
        const val SPANS = 6
        const val PREF = "win10_tiles"
        val SIZES = listOf("small", "medium", "wide", "large")
    }

    /** One tile on the Start screen: an app, or a live tile (date, weather, clock). */
    private data class Tile(val kind: String, val key: String, var size: String, var group: Int)

    private class TileRow(val header: String?, val tile: Tile?, val span: Int)

    private var tileRows: List<TileRow> = emptyList()
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(context)
    private val groupTitles by lazy { listOf(context.getString(R.string.win10_life), context.getString(R.string.win10_play)) }

    private fun spanOf(size: String) = when (size) { "small" -> 1; "medium" -> 2; else -> 4 }
    private fun rowsOf(size: String) = when (size) { "small" -> 1; "large" -> 4; else -> 2 }

    private fun loadTiles(): MutableList<Tile> {
        val saved = prefs.getString(PREF, null)
        if (!saved.isNullOrEmpty()) {
            val list = saved.split(";").mapNotNull {
                val f = it.split("|")
                if (f.size == 4) Tile(f[0], f[1], f[2], f[3].toIntOrNull() ?: 0) else null
            }.toMutableList()
            // Drop tiles of apps that were uninstalled.
            if (apps.isNotEmpty()) list.removeAll { it.kind == "app" && apps.none { a -> a.packageName == it.key } }
            return list
        }
        val list = mutableListOf(
            Tile("date", "date", "wide", 0), Tile("clock", "clock", "medium", 0), Tile("weather", "weather", "wide", 0)
        )
        val pinned = AppUtils.getPinnedApps(context, AppUtils.PINNED_LIST)
        (if (pinned.isNotEmpty()) pinned.take(12) else AppUtils.suggestedPinned(context, apps, 12)).forEach { list.add(Tile("app", it.packageName, "medium", 1)) }
        return list
    }

    private fun saveTiles(tiles: List<Tile>) {
        prefs.edit().putString(PREF, tiles.joinToString(";") { "${it.kind}|${it.key}|${it.size}|${it.group}" }).apply()
    }

    private fun rebuildTiles() {
        val tiles = loadTiles()
        val rows = mutableListOf<TileRow>()
        for (group in 0..1) {
            val inGroup = tiles.filter { it.group == group }
            if (inGroup.isEmpty() && group == 1) continue
            rows.add(TileRow(groupTitles[group], null, SPANS))
            inGroup.forEach { rows.add(TileRow(null, it, spanOf(it.size))) }
        }
        tileRows = rows
        (root?.findViewWithTag<RecyclerView>("tiles"))?.adapter?.notifyDataSetChanged()
    }

    private fun update(tile: Tile, change: (MutableList<Tile>, Int) -> Unit) {
        val tiles = loadTiles()
        val i = tiles.indexOfFirst { it.kind == tile.kind && it.key == tile.key }
        if (i < 0) return
        change(tiles, i)
        saveTiles(tiles)
        rebuildTiles()
    }

    private fun popup(anchor: View, entries: List<Pair<String, () -> Unit>>) {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF2B2B2B.toInt())
            setPadding(0, dp(4), 0, dp(4))
        }
        val window = PopupWindow(column, dp(200), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply { elevation = dp(8).toFloat() }
        entries.forEach { (label, action) ->
            column.addView(TextView(context).apply {
                text = label
                setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                foreground = ripple()
                setOnClickListener { window.dismiss(); action() }
            })
        }
        window.showAsDropDown(anchor, 0, -anchor.height / 2)
    }

    private fun tileMenu(tile: Tile, anchor: View) {
        val entries = mutableListOf<Pair<String, () -> Unit>>()
        SIZES.filter { it != tile.size && !(tile.kind != "app" && it == "small") }.forEach { size ->
            entries.add(context.getString(R.string.win10_resize, size.replaceFirstChar { it.uppercase() }) to { update(tile) { l, i -> l[i].size = size } })
        }
        entries.add(context.getString(if (tile.group == 0) R.string.win10_move_play else R.string.win10_move_life) to
                { update(tile) { l, i -> l[i].group = 1 - l[i].group } })
        entries.add(context.getString(R.string.win10_move_earlier) to {
            update(tile) { l, i ->
                val j = (i - 1 downTo 0).firstOrNull { l[it].group == l[i].group }
                if (j != null) { val t = l[i]; l[i] = l[j]; l[j] = t }
            }
        })
        entries.add(context.getString(R.string.win10_unpin) to { update(tile) { l, i -> l.removeAt(i) } })
        if (tile.kind == "app") apps.firstOrNull { it.packageName == tile.key }?.let { app ->
            entries.add(context.getString(R.string.win10_more) to { listener.onAppLongClicked(app, anchor) })
        }
        popup(anchor, entries)
    }

    private fun pin(app: App) {
        val tiles = loadTiles()
        if (tiles.none { it.kind == "app" && it.key == app.packageName }) {
            tiles.add(Tile("app", app.packageName, "medium", 1))
            saveTiles(tiles)
            rebuildTiles()
        }
    }

    private inner class TileAdapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = tileRows.size
        override fun getItemViewType(position: Int) = if (tileRows[position].header != null) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val view: View = if (type == 0) TextView(context).apply {
                setTextColor(0xFFCCCCCC.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(4), dp(12), 0, dp(6)); layoutParams = ViewGroup.MarginLayoutParams(-1, -2)
            } else FrameLayout(context).apply { isClickable = true; isFocusable = true; foreground = ripple() }
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = tileRows[position]
            if (row.header != null) { (holder.itemView as TextView).text = row.header; return }
            val tile = row.tile!!
            val unit = dp(68)
            val view = holder.itemView as FrameLayout
            view.removeAllViews()
            view.layoutParams = ViewGroup.MarginLayoutParams(-1, unit * rowsOf(tile.size) + (rowsOf(tile.size) - 1) * 0)
                .apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
            view.setBackgroundColor(if (tile.kind == "app") 0xFF2D2D30.toInt() else 0xFF0078D7.toInt())
            when (tile.kind) {
                "date" -> bindDate(view, tile)
                "clock" -> bindClock(view)
                "weather" -> bindWeather(view)
                else -> bindApp(view, tile)
            }
            view.setOnLongClickListener { tileMenu(tile, it); true }
        }
    }

    private fun bindApp(view: FrameLayout, tile: Tile) {
        val app = apps.firstOrNull { it.packageName == tile.key } ?: return
        val small = tile.size == "small"
        val icon = if (small) dp(30) else if (tile.size == "large") dp(72) else dp(40)
        view.addView(ImageView(context).apply { setImageDrawable(app.icon) }, FrameLayout.LayoutParams(icon, icon, Gravity.CENTER).apply { if (!small) bottomMargin = dp(10) })
        if (!small) view.addView(TextView(context).apply {
            text = app.name; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(8), 0, dp(8), dp(6))
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        view.setOnClickListener { listener.onAppClicked(app, view) }
    }

    /** Live tile: today's weekday and date, then the next event when calendar access is granted. */
    private fun bindDate(view: FrameLayout, tile: Tile) {
        val today = LocalDate.now()
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val big = tile.size == "large" || tile.size == "wide"
        column.addView(TextView(context).apply {
            text = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        })
        column.addView(TextView(context).apply {
            text = today.format(DateTimeFormatter.ofPattern(if (big) "d MMMM" else "d", Locale.getDefault()))
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, if (big) 26f else 30f)
        })
        val eventLine = TextView(context).apply { setTextColor(0xFFE0F0FF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); maxLines = 2 }
        column.addView(eventLine)
        view.addView(column)
        if (CalendarEvents.hasPermission(context)) CoroutineScope(Dispatchers.Main).launch {
            val next = withContext(Dispatchers.IO) { CalendarEvents.on(context, today).firstOrNull() }
            eventLine.text = next?.title ?: context.getString(R.string.win10_no_events)
        }
        view.setOnClickListener { openIntent(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_APP_CALENDAR)) }
    }

    /** Live tile: the time, redrawn every minute while the menu is open. */
    private fun bindClock(view: FrameLayout) {
        val text = TextView(context).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f); gravity = Gravity.CENTER }
        view.addView(text, FrameLayout.LayoutParams(-1, -1))
        val tick = object : Runnable {
            override fun run() {
                if (!view.isAttachedToWindow && view.parent == null) return
                val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "H:mm" else "h:mm\na"
                text.text = java.time.LocalTime.now().format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
                view.postDelayed(this, 15_000)
            }
        }
        view.post(tick)
        view.setOnClickListener { openIntent(android.content.Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) }
    }

    /** Live tile: the temperature and place from the same forecast the notification panel uses. */
    private fun bindWeather(view: FrameLayout) {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)); gravity = Gravity.CENTER_VERTICAL }
        val temp = TextView(context).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f) }
        val place = TextView(context).apply { setTextColor(0xFFE0F0FF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f) }
        column.addView(temp); column.addView(place)
        view.addView(column)
        // The temperature now (not the next hour's), looked up again every ten minutes while the menu is open and
        // again soon after a failure, so a tile that came up without a network recovers by itself.
        val load = object : Runnable {
            override fun run() {
                if (!view.isAttachedToWindow && view.parent == null) return
                val self = this
                CoroutineScope(Dispatchers.Main).launch {
                    var next = 10 * 60_000L
                    when (val state = Weather.load(context)) {
                        is Weather.State.Ready -> {
                            val hour = state.forecast.current ?: state.forecast.hours.first()
                            temp.text = "${hour.temperature}°"
                            place.text = state.forecast.place
                        }
                        Weather.State.Off, Weather.State.NoCity -> { temp.text = context.getString(R.string.win10_weather); place.text = context.getString(R.string.win10_weather_off) }
                        Weather.State.Unavailable -> { temp.text = context.getString(R.string.win10_weather); place.text = context.getString(R.string.win10_weather_failed); next = 30_000L }
                    }
                    view.postDelayed(self, next)
                }
            }
        }
        view.post(load)
        view.setOnClickListener { apps.firstOrNull { it.name.contains("weather", true) }?.let { listener.onAppClicked(it, view) } }
    }

    private fun openIntent(intent: android.content.Intent) {
        callbacks.dismiss()
        try {
            context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
}
