package io.github.mackdex.desktop

import android.Manifest
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.CalendarContract
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.notif.Weather
import io.github.mackdex.services.NotificationService
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.TimeZone

/**
 * The cards behind the desktop widgets. They follow the macOS widget gallery: clock, world clock,
 * calendar, up next, weather, battery, storage and memory, notes, reminders and now playing.
 * Each card draws its own state and stops its timers and listeners when it leaves the screen.
 */
class WidgetCards(private val context: Context, private val accent: Int) {
    enum class Kind(val key: String, val title: Int, val width: Int, val height: Int) {
        CLOCK("builtin_clock", R.string.widget_clock, 260, 130),
        ANALOG("analog_clock", R.string.widget_analog, 150, 150),
        WORLD("world_clock", R.string.widget_world, 320, 140),
        CALENDAR("builtin_calendar", R.string.widget_calendar, 240, 210),
        UP_NEXT("up_next", R.string.widget_up_next, 260, 150),
        WEATHER("weather", R.string.widget_weather, 320, 150),
        BATTERY("battery", R.string.widget_battery, 150, 150),
        STORAGE("storage", R.string.widget_storage, 260, 140),
        NOTES("notes", R.string.widget_notes, 230, 230),
        REMINDERS("reminders", R.string.widget_reminders, 250, 240),
        NOW_PLAYING("now_playing", R.string.widget_now_playing, 320, 130),
        FOCUS("focus_timer", R.string.widget_focus, 220, 170),
        CLIPBOARD("clipboard", R.string.widget_clipboard, 280, 190),
        CALCULATOR("calculator", R.string.widget_calculator, 220, 280),
        NETWORK("network", R.string.widget_network, 320, 190),
        NETWORK_GAUGE("network_gauge", R.string.widget_network_gauge, 180, 180);

        companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
    }

    private companion object {
        const val FOCUS_MS = 25 * 60_000L
        const val BREAK_MS = 5 * 60_000L
        /** How often a card that is not being looked at checks whether it is shown again. */
        const val HIDDEN_PERIOD_MS = 15_000L
        /** Samples the network graph keeps: one a second, so a minute. */
        const val POINTS = 60
    }

    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val main = Handler(Looper.getMainLooper())

    private fun dp(v: Int) = Utils.dpToPx(context, v)
    private fun dpf(v: Float) = v * context.resources.displayMetrics.density

    // Cards wear the corners of the desktop in use: soft on macOS, medium on Windows 11, nearly
    // square on Windows 10, very round on ChromeOS.
    private val layout = ShellLayout.from(prefs)
    private val cornerDp = when (layout) {
        ShellLayout.BAR_DOCK -> 22; ShellLayout.CENTERED -> 12; ShellLayout.CLASSIC -> 2; ShellLayout.SHELF -> 28
    }

    private fun background(radius: Int = cornerDp) = GradientDrawable().apply {
        setColor(0xD9202124.toInt()); cornerRadius = dp(radius).toFloat()
    }

    private fun text(value: String, sp: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(context).apply {
        text = value; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); includeFontPadding = false
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun title(value: Int) = text(context.getString(value).uppercase(), 11f, accent, true)

    private fun column(pad: Int = 14) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; background = background(); setPadding(dp(pad), dp(pad - 2), dp(pad), dp(pad - 2))
    }

    /** Builds a card. [id] keys any content the card keeps (notes, reminders). */
    fun create(kind: Kind, id: Int): View = when (kind) {
        Kind.CLOCK -> digitalClock()
        Kind.ANALOG -> AnalogClock(ZoneId.systemDefault(), true).let { clock ->
            LinearLayout(context).apply { background = background(); gravity = Gravity.CENTER; setPadding(dp(10), dp(10), dp(10), dp(10)); addView(clock, LinearLayout.LayoutParams(-1, -1)) }
        }
        Kind.WORLD -> worldClock()
        Kind.CALENDAR -> calendar()
        Kind.UP_NEXT -> upNext()
        Kind.WEATHER -> weather()
        Kind.BATTERY -> battery()
        Kind.STORAGE -> storage()
        Kind.NOTES -> notes(id)
        Kind.REMINDERS -> reminders(id)
        Kind.NOW_PLAYING -> nowPlaying()
        Kind.FOCUS -> focusTimer(id)
        Kind.CLIPBOARD -> clipboard()
        Kind.CALCULATOR -> calculator()
        Kind.NETWORK -> network()
        Kind.NETWORK_GAUGE -> networkGauge()
    }

    /** Forgets what a removed widget saved. */
    fun forget(id: Int) { prefs.edit().remove("widget_note_$id").remove("widget_todo_$id").remove("widget_focus_$id").apply() }

    // Clock ---------------------------------------------------------------------------------------------

    private fun digitalClock(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = background()
        addView(TextClock(context).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 46f); gravity = Gravity.CENTER
        })
        addView(TextClock(context).apply {
            format12Hour = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEdMMMM"); format24Hour = format12Hour
            setTextColor(0xFFB0B0B0.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); gravity = Gravity.CENTER
        })
    }

    /** A round clock face; the second hand is the accent colour. */
    private inner class AnalogClock(private val zone: ZoneId, private val seconds: Boolean) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private val tick = Runnable { invalidate() }

        override fun onDraw(canvas: Canvas) {
            val r = minOf(width, height) / 2f
            val cx = width / 2f; val cy = height / 2f
            paint.style = Paint.Style.FILL; paint.color = 0xFF2B2D31.toInt(); canvas.drawCircle(cx, cy, r, paint)
            paint.color = 0xFFEDEDED.toInt()
            for (i in 0 until 12) {
                val a = Math.toRadians(i * 30.0)
                val len = if (i % 3 == 0) r * 0.12f else r * 0.06f
                paint.strokeWidth = if (i % 3 == 0) r * 0.045f else r * 0.025f
                canvas.drawLine(cx + Math.sin(a).toFloat() * (r * 0.9f - len), cy - Math.cos(a).toFloat() * (r * 0.9f - len),
                    cx + Math.sin(a).toFloat() * r * 0.9f, cy - Math.cos(a).toFloat() * r * 0.9f, paint)
            }
            val now = ZonedDateTime.now(zone)
            val sec = now.second + now.nano / 1e9
            val min = now.minute + sec / 60
            val hour = (now.hour % 12) + min / 60
            hand(canvas, cx, cy, hour * 30.0, r * 0.5f, r * 0.07f, Color.WHITE)
            hand(canvas, cx, cy, min * 6.0, r * 0.75f, r * 0.05f, Color.WHITE)
            if (seconds) hand(canvas, cx, cy, sec * 6.0, r * 0.82f, r * 0.02f, accent)
            paint.style = Paint.Style.FILL; paint.color = if (seconds) accent else Color.WHITE
            canvas.drawCircle(cx, cy, r * 0.045f, paint)
            if (seconds) { removeCallbacks(tick); postDelayed(tick, 1000L - System.currentTimeMillis() % 1000) }
        }

        private fun hand(canvas: Canvas, cx: Float, cy: Float, degrees: Double, length: Float, width: Float, color: Int) {
            val a = Math.toRadians(degrees)
            paint.color = color; paint.strokeWidth = width
            canvas.drawLine(cx, cy, cx + Math.sin(a).toFloat() * length, cy - Math.cos(a).toFloat() * length, paint)
        }

        override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    }

    private fun worldClock(): View {
        val saved = prefs.getString("world_clocks", "").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .mapNotNull { try { ZoneId.of(it) } catch (_: Exception) { null } }
        val zones = (saved.ifEmpty { listOf(ZoneId.systemDefault(), ZoneId.of("Europe/London"), ZoneId.of("America/New_York"), ZoneId.of("Asia/Tokyo")) }).take(5)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; background = background(); setPadding(dp(8), dp(12), dp(8), dp(12)) }
        val here = ZonedDateTime.now(ZoneId.systemDefault()).offset.totalSeconds
        zones.forEach { zone ->
            val diff = (ZonedDateTime.now(zone).offset.totalSeconds - here) / 3600.0
            val offset = when {
                diff == 0.0 -> context.getString(R.string.widget_today)
                else -> (if (diff > 0) "+" else "") + (if (diff % 1.0 == 0.0) diff.toInt().toString() else diff.toString()) + "h"
            }
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            col.addView(AnalogClock(zone, false), LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(4), 0, dp(4), dp(6)) })
            val name = if (zone == ZoneId.systemDefault()) context.getString(R.string.widget_here) else zone.id.substringAfterLast('/').replace('_', ' ')
            col.addView(text(name, 12f, Color.WHITE, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            col.addView(text(offset, 11f, 0xFFA0A0A0.toInt()))
            row.addView(col, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return row
    }

    // Calendar ------------------------------------------------------------------------------------------

    private fun calendar(): View = column().apply {
        // Drawn again every minute, so the highlighted day and the month move on at midnight, and the week starts on the
        // day (and the days are named in the language) the device is set to.
        fun draw() {
            removeAllViews()
            val cal = java.util.Calendar.getInstance()
            addView(text(android.text.format.DateFormat.format("MMMM yyyy", cal).toString().uppercase(), 12f, accent, true))
            val firstDay = java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek
            val first = (cal.clone() as java.util.Calendar).apply { set(java.util.Calendar.DAY_OF_MONTH, 1) }
            // Calendar's Sunday is 1 and java.time's is 7: both are brought to a Monday-is-0 count.
            val firstWeekday = (first.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
            val offset = (firstWeekday - (firstDay.value - 1) + 7) % 7
            val days = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
            val today = cal.get(java.util.Calendar.DAY_OF_MONTH)
            val grid = android.widget.GridLayout(context).apply { columnCount = 7 }
            for (i in 0 until 7) {
                val day = firstDay.plus(i.toLong())
                grid.addView(cell(day.getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.getDefault()), false, 0xFF909090.toInt()))
            }
            repeat(offset) { grid.addView(cell("", false, 0)) }
            for (d in 1..days) grid.addView(cell(d.toString(), d == today, Color.WHITE))
            addView(grid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        }
        draw()
        refreshWhileShown(this, 60_000) { draw() }
    }

    private fun cell(value: String, today: Boolean, color: Int) = TextView(context).apply {
        text = value; setTextColor(if (today) Color.BLACK else color); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); gravity = Gravity.CENTER
        if (today) background = GradientDrawable().apply { setColor(accent); shape = GradientDrawable.OVAL }
        layoutParams = android.widget.GridLayout.LayoutParams().apply { width = dp(26); height = dp(22) }
    }

    private data class Event(val title: String, val start: Long, val allDay: Boolean)

    private fun upcomingEvents(): List<Event>? {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath(now.toString()).appendPath((now + 7 * 86_400_000L).toString()).build()
        return try {
            context.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.END),
                null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                val out = ArrayList<Event>()
                while (c.moveToNext() && out.size < 3) {
                    if (c.getLong(3) < now) continue
                    out.add(Event(c.getString(0).orEmpty().ifBlank { context.getString(R.string.widget_untitled) }, c.getLong(1), c.getInt(2) == 1))
                }
                out
            } ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    private fun upNext(): View = column().apply {
        addView(title(R.string.widget_up_next))
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        fun fill() {
            body.removeAllViews()
            val events = upcomingEvents()
            when {
                events == null -> body.addView(text(context.getString(R.string.widget_calendar_access), 13f, 0xFFA0A0A0.toInt()))
                events.isEmpty() -> body.addView(text(context.getString(R.string.widget_no_events), 14f, 0xFFA0A0A0.toInt()))
                else -> events.forEach { e ->
                    val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(3), 0, dp(3)) }
                    row.addView(View(context).apply { background = GradientDrawable().apply { setColor(accent); cornerRadius = dp(2).toFloat() } }, LinearLayout.LayoutParams(dp(3), dp(30)).apply { marginEnd = dp(8) })
                    val lines = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    lines.addView(text(e.title, 14f, Color.WHITE, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    val whenText = if (e.allDay) context.getString(R.string.widget_all_day) else android.text.format.DateUtils.formatDateTime(context, e.start,
                        android.text.format.DateUtils.FORMAT_SHOW_TIME or android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY)
                    lines.addView(text(whenText, 12f, 0xFFA0A0A0.toInt()))
                    row.addView(lines)
                    body.addView(row)
                }
            }
        }
        fill()
        refreshWhileShown(this, 60_000) { fill() }
    }

    // Weather -------------------------------------------------------------------------------------------

    private fun weather(): View = column().apply {
        val heading = title(R.string.widget_weather)
        addView(heading)
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        body.addView(text(context.getString(R.string.widget_loading), 13f, 0xFFA0A0A0.toInt()))
        val scope = scopeFor(this)
        fun load() = scope.launch(Dispatchers.Main) {
            body.removeAllViews()
            when (val state = Weather.load(context)) {
                Weather.State.Off -> body.addView(text(context.getString(R.string.nc_weather_off), 13f, 0xFFA0A0A0.toInt()))
                Weather.State.NoCity -> body.addView(text(context.getString(R.string.nc_weather_no_city), 13f, 0xFFA0A0A0.toInt()))
                Weather.State.Unavailable -> body.addView(text(context.getString(R.string.nc_weather_failed), 13f, 0xFFA0A0A0.toInt()))
                is Weather.State.Ready -> {
                    heading.text = state.forecast.place.uppercase()
                    val now = state.forecast.current ?: state.forecast.hours.firstOrNull()
                    if (now != null) {
                        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                        top.addView(text("${now.temperature}°", 34f, Color.WHITE))
                        top.addView(ImageView(context).apply { setImageResource(now.icon); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(10) })
                        top.addView(text(now.condition, 14f, 0xFFD0D0D0.toInt()), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
                        body.addView(top)
                    }
                    val row = LinearLayout(context).apply { setPadding(0, dp(6), 0, 0) }
                    state.forecast.hours.forEach { hour ->
                        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                        col.addView(text(hour.label, 11f, 0xFFA0A0A0.toInt()))
                        col.addView(ImageView(context).apply { setImageResource(hour.icon); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(22), dp(24)))
                        col.addView(text("${hour.temperature}°", 12f, Color.WHITE, true))
                        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                    }
                    body.addView(row)
                }
            }
        }
        load()
        refreshWhileShown(this, 30 * 60_000L) { load() }
    }

    // Battery, storage and memory -----------------------------------------------------------------------

    /** A ring with a value in the middle. */
    private inner class Ring(var fraction: Float, var color: Int, var label: String) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val label2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        fun set(f: Float, c: Int, l: String) { fraction = f; color = c; label = l; invalidate() }
        override fun onDraw(canvas: Canvas) {
            val size = minOf(width, height).toFloat()
            val stroke = size * 0.11f
            val box = RectF((width - size) / 2 + stroke / 2, (height - size) / 2 + stroke / 2, (width + size) / 2 - stroke / 2, (height + size) / 2 - stroke / 2)
            paint.strokeWidth = stroke; paint.color = 0x33FFFFFF
            canvas.drawArc(box, 0f, 360f, false, paint)
            paint.color = color
            canvas.drawArc(box, -90f, 360f * fraction.coerceIn(0f, 1f), false, paint)
            label2.textSize = size * 0.26f
            canvas.drawText(label, width / 2f, height / 2f + label2.textSize * 0.35f, label2)
        }
    }

    private fun battery(): View = column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(title(R.string.widget_battery))
        val ring = Ring(0f, accent, "")
        addView(ring, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6); bottomMargin = dp(4) })
        val status = text("", 12f, 0xFFA0A0A0.toInt()).apply { gravity = Gravity.CENTER }
        addView(status)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                val charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                ring.set(level / 100f, if (charging) 0xFF30D158.toInt() else if (level <= 20) 0xFFFF453A.toInt() else accent, "$level%")
                status.text = context.getString(if (charging) R.string.widget_charging else R.string.widget_on_battery)
            }
        }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { receiver.onReceive(context, it) }
            }
            override fun onViewDetachedFromWindow(v: View) { try { context.unregisterReceiver(receiver) } catch (_: Exception) {} }
        })
    }

    private fun gigabytes(bytes: Long) = String.format("%.1f GB", bytes / 1_073_741_824.0)

    private fun storage(): View = column().apply {
        addView(title(R.string.widget_storage))
        val rings = LinearLayout(context).apply { gravity = Gravity.CENTER }
        val disk = Ring(0f, accent, ""); val mem = Ring(0f, 0xFF30D158.toInt(), "")
        val diskText = text("", 11f, 0xFFA0A0A0.toInt()).apply { gravity = Gravity.CENTER }
        val memText = text("", 11f, 0xFFA0A0A0.toInt()).apply { gravity = Gravity.CENTER }
        fun pair(ring: Ring, name: Int, caption: TextView) = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            addView(ring, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(text(context.getString(name), 12f, Color.WHITE, true).apply { gravity = Gravity.CENTER })
            addView(caption)
        }
        rings.addView(pair(disk, R.string.widget_disk, diskText), LinearLayout.LayoutParams(0, -1, 1f))
        rings.addView(pair(mem, R.string.widget_memory, memText), LinearLayout.LayoutParams(0, -1, 1f))
        addView(rings, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        fun refresh() {
            val fs = StatFs(Environment.getDataDirectory().path)
            val total = fs.totalBytes; val free = fs.availableBytes
            disk.set((total - free) / total.toFloat(), accent, "${((total - free) * 100 / total)}%")
            diskText.text = context.getString(R.string.widget_free, gigabytes(free))
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
            mem.set((info.totalMem - info.availMem) / info.totalMem.toFloat(), 0xFF30D158.toInt(), "${(info.totalMem - info.availMem) * 100 / info.totalMem}%")
            memText.text = context.getString(R.string.widget_free, gigabytes(info.availMem))
        }
        refresh()
        refreshWhileShown(this, 5_000) { refresh() }
    }

    // Notes and reminders -------------------------------------------------------------------------------

    private fun notes(id: Int): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(0xFFF5D547.toInt()); cornerRadius = dp(cornerDp).toFloat() }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(text(context.getString(R.string.widget_notes).uppercase(), 11f, 0xFF7A6200.toInt(), true))
        addView(EditText(context).apply {
            setText(prefs.getString("widget_note_$id", ""))
            hint = context.getString(R.string.widget_note_hint); setHintTextColor(0x99403500.toInt())
            setTextColor(0xFF2B2300.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = null; gravity = Gravity.TOP or Gravity.START; setPadding(0, dp(6), 0, 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { prefs.edit().putString("widget_note_$id", s.toString()).apply() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private class Todo(var text: String, var done: Boolean)

    private fun reminders(id: Int): View = column().apply {
        addView(title(R.string.widget_reminders))
        val key = "widget_todo_$id"
        val items = ArrayList<Todo>()
        try { JSONArray(prefs.getString(key, "[]")).let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { items.add(Todo(it.getString("t"), it.getBoolean("d"))) } } } catch (_: Exception) {}
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun save() = prefs.edit().putString(key, JSONArray().also { a -> items.forEach { a.put(org.json.JSONObject().put("t", it.text).put("d", it.done)) } }.toString()).apply()
        fun fill() {
            list.removeAllViews()
            items.forEach { item ->
                val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
                row.addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        if (item.done) setColor(accent) else { setColor(0); setStroke(dp(2), 0xFF8A8A8A.toInt()) }
                    }
                }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) })
                row.addView(text(item.text, 14f, if (item.done) 0xFF7A7A7A.toInt() else Color.WHITE).apply {
                    if (item.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.setOnClickListener { item.done = !item.done; save(); fill() }
                row.setOnLongClickListener { items.remove(item); save(); fill(); true }
                list.addView(row)
            }
        }
        fill()
        addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        addView(EditText(context).apply {
            hint = context.getString(R.string.widget_new_reminder); setHintTextColor(0xFF7A7A7A.toInt())
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = null; setPadding(0, dp(6), 0, dp(2))
            setOnEditorActionListener { v, _, _ ->
                val t = v.text.toString().trim()
                if (t.isNotEmpty()) { items.add(Todo(t, false)); save(); fill(); v.text = "" }
                true
            }
        })
    }


    // Focus timer, clipboard and calculator ------------------------------------------------------------

    /** A pomodoro timer: 25 minutes of focus, then 5 of break. It keeps counting when the widget is redrawn. */
    private fun focusTimer(id: Int): View = column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        val key = "widget_focus_$id"
        // mode|running(0/1)|endMillis or remaining millis
        fun state(): Triple<Int, Boolean, Long> = prefs.getString(key, null)?.split('|')?.let {
            // A damaged saved value starts the timer afresh; it must not stop the desktop from opening.
            runCatching { Triple(it[0].toInt(), it[1] == "1", it[2].toLong()) }.getOrNull()
        } ?: Triple(0, false, FOCUS_MS)
        fun put(mode: Int, running: Boolean, value: Long) = prefs.edit().putString(key, "$mode|${if (running) 1 else 0}|$value").apply()
        val label = title(R.string.widget_focus)
        val time = text("", 40f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
        addView(label); addView(time, LinearLayout.LayoutParams(-1, 0, 1f))
        val buttons = LinearLayout(context).apply { gravity = Gravity.CENTER }
        var redraw: () -> Unit = {}
        fun pill(textRes: Int, primary: Boolean, action: () -> Unit) = text(context.getString(textRes), 13f, if (primary) Color.BLACK else Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(14), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply { setColor(if (primary) accent else 0x33FFFFFF); cornerRadius = dp(16).toFloat() }
            setOnClickListener { action(); redraw() }
        }
        val start = pill(R.string.widget_start, true) {
            val (mode, running, value) = state()
            if (running) put(mode, false, (value - System.currentTimeMillis()).coerceAtLeast(0))
            else put(mode, true, System.currentTimeMillis() + value)
        }
        val reset = pill(R.string.widget_reset, false) { put(0, false, FOCUS_MS) }
        val skip = pill(R.string.widget_skip, false) { val (m, _, _) = state(); put(1 - m, false, if (m == 0) BREAK_MS else FOCUS_MS) }
        buttons.addView(start); buttons.addView(reset, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) }); buttons.addView(skip, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        addView(buttons)
        fun refresh() {
            var (mode, running, value) = state()
            var left = if (running) value - System.currentTimeMillis() else value
            if (running && left <= 0) { // the period ended: sound once, move to the other one and wait
                try { android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 80).startTone(android.media.ToneGenerator.TONE_PROP_ACK, 600) } catch (_: Exception) {}
                mode = 1 - mode; running = false; left = if (mode == 0) FOCUS_MS else BREAK_MS; put(mode, false, left)
            }
            label.text = context.getString(if (mode == 0) R.string.widget_focus else R.string.widget_break).uppercase()
            label.setTextColor(if (mode == 0) accent else 0xFF30D158.toInt())
            val secs = (left.coerceAtLeast(0) + 999) / 1000
            time.text = String.format("%02d:%02d", secs / 60, secs % 60)
            (start as TextView).text = context.getString(if (running) R.string.widget_pause else R.string.widget_start)
        }
        redraw = { refresh() }
        refresh()
        refreshWhileShown(this, 1000) { refresh() }
    }

    private fun clipboard(): View = column().apply {
        addView(title(R.string.widget_clipboard))
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        fun fill() {
            list.removeAllViews()
            val items = try { JSONArray(prefs.getString("clipboard_history", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } } catch (_: Exception) { emptyList() }
            if (items.isEmpty()) list.addView(text(context.getString(R.string.widget_clipboard_empty), 13f, 0xFFA0A0A0.toInt()))
            items.take(8).forEach { item ->
                list.addView(text(item.trim().replace('\n', ' '), 13f, Color.WHITE).apply {
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = GradientDrawable().apply { setColor(0x22FFFFFF); cornerRadius = dp(8).toFloat() }
                    setOnClickListener {
                        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("MackDex", item))
                        android.widget.Toast.makeText(context, R.string.widget_copied, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
            }
        }
        fill()
        refreshWhileShown(this, 2_000) { fill() }
    }

    /** A four-function calculator for quick sums. */
    private fun calculator(): View = column(10).apply {
        var acc = 0.0; var op = ""; var entry = "0"; var fresh = true
        val display = text("0", 30f, Color.WHITE).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; maxLines = 1; setPadding(dp(6), 0, dp(6), dp(4)) }
        addView(display, LinearLayout.LayoutParams(-1, dp(52)))
        fun show(v: Double) { entry = if (v == Math.floor(v) && Math.abs(v) < 1e12) v.toLong().toString() else v.toString().take(12); display.text = entry }
        fun apply() {
            val v = entry.toDoubleOrNull() ?: 0.0
            acc = when (op) { "+" -> acc + v; "−" -> acc - v; "×" -> acc * v; "÷" -> if (v == 0.0) Double.NaN else acc / v; else -> v }
            if (acc.isNaN()) { entry = "Error"; display.text = entry; acc = 0.0; op = ""; fresh = true } else show(acc)
        }
        fun press(k: String) {
            when (k) {
                "C" -> { acc = 0.0; op = ""; entry = "0"; fresh = true; display.text = "0" }
                "±" -> { entry = if (entry.startsWith("-")) entry.drop(1) else if (entry != "0") "-$entry" else entry; display.text = entry }
                "%" -> show((entry.toDoubleOrNull() ?: 0.0) / 100)
                "+", "−", "×", "÷" -> { if (!fresh) apply(); op = k; fresh = true; acc = entry.toDoubleOrNull() ?: acc }
                "=" -> { if (op.isNotEmpty()) { apply(); op = "" }; fresh = true }
                "." -> { if (fresh) { entry = "0."; fresh = false } else if (!entry.contains('.')) entry += "."; display.text = entry }
                else -> { if (fresh || entry == "0") entry = k else if (entry.length < 12) entry += k; fresh = false; display.text = entry }
            }
        }
        val rows = listOf("C ± % ÷", "7 8 9 ×", "4 5 6 −", "1 2 3 +", "0 . =")
        rows.forEach { row ->
            val line = LinearLayout(context)
            row.split(' ').forEach { k ->
                val isOp = k in listOf("÷", "×", "−", "+", "=")
                line.addView(text(k, 17f, if (isOp) Color.BLACK else Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { setColor(if (isOp) accent else if (k in listOf("C", "±", "%")) 0x44FFFFFF else 0x22FFFFFF); cornerRadius = dp(10).toFloat() }
                    setOnClickListener { press(k) }
                }, LinearLayout.LayoutParams(0, -1, if (k == "0") 2f else 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            addView(line, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    // Now playing ---------------------------------------------------------------------------------------

    private fun activeController(): MediaController? = try {
        context.getSystemService(MediaSessionManager::class.java)
            .getActiveSessions(ComponentName(context, NotificationService::class.java))
            .let { list -> list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull() }
    } catch (_: Exception) { null }

    private fun nowPlaying(): View = LinearLayout(context).apply {
        background = background(); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
        val art = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { setColor(0xFF3A3C41.toInt()); cornerRadius = dp(10).toFloat() }
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dpf(10f)) }
            }
            setImageResource(R.drawable.ic_audio_music)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFF8A8A8A.toInt())
        }
        addView(art, LinearLayout.LayoutParams(dp(84), dp(84)).apply { marginEnd = dp(14) })
        val right = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val song = text(context.getString(R.string.widget_nothing_playing), 15f, Color.WHITE, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val artist = text("", 13f, 0xFFA0A0A0.toInt()).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        right.addView(song); right.addView(artist)
        val buttons = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, 0) }
        var controller: MediaController? = null
        var refreshCard: () -> Unit = {}
        fun button(icon: Int, action: (MediaController) -> Unit) = ImageView(context).apply {
            setImageResource(icon); setColorFilter(Color.WHITE); setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { controller?.let(action); main.postDelayed({ refreshCard() }, 350) }
        }
        val previous = button(android.R.drawable.ic_media_previous) { it.transportControls.skipToPrevious() }
        val play = button(android.R.drawable.ic_media_play) {
            if (it.playbackState?.state == PlaybackState.STATE_PLAYING) it.transportControls.pause() else it.transportControls.play()
        }
        val next = button(android.R.drawable.ic_media_next) { it.transportControls.skipToNext() }
        listOf(previous, play, next).forEach { buttons.addView(it, LinearLayout.LayoutParams(dp(40), dp(40))) }
        right.addView(buttons)
        addView(right, LinearLayout.LayoutParams(0, -2, 1f))
        fun refresh() {
            controller = activeController()
            val c = controller
            val meta = c?.metadata
            song.text = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: context.getString(R.string.widget_nothing_playing)
            artist.text = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
            val bitmap = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            if (bitmap != null) { art.imageTintList = null; art.setImageBitmap(bitmap) }
            else { art.setImageResource(R.drawable.ic_audio_music); art.imageTintList = android.content.res.ColorStateList.valueOf(0xFF8A8A8A.toInt()) }
            play.setImageResource(if (c?.playbackState?.state == PlaybackState.STATE_PLAYING) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
            buttons.alpha = if (c == null) 0.4f else 1f
        }
        refreshCard = { refresh() }
        refresh()
        refreshWhileShown(this, 2_000) { refresh() }
    }

    // Network and SIM -----------------------------------------------------------------------------------

    /** The last minute of speed, as a filled curve for download and a line for upload. */
    private inner class SpeedGraph : View(context) {
        private val down = FloatArray(POINTS); private val up = FloatArray(POINTS)
        private var color = accent
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dpf(1.6f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val area = android.graphics.Path(); private val stroke = android.graphics.Path()

        fun push(downBps: Double, upBps: Double, tint: Int) {
            System.arraycopy(down, 1, down, 0, POINTS - 1); System.arraycopy(up, 1, up, 0, POINTS - 1)
            down[POINTS - 1] = downBps.toFloat(); up[POINTS - 1] = upBps.toFloat(); color = tint
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            // One scale for both, never below 100 KB/s so that a trickle does not fill the graph.
            val peak = maxOf(down.max(), up.max(), 100_000f)
            val w = width.toFloat(); val h = height.toFloat() - dpf(2f)
            fun y(v: Float) = h - (v / peak) * h * 0.92f
            fun x(i: Int) = w * i / (POINTS - 1)
            area.reset(); area.moveTo(0f, h)
            for (i in 0 until POINTS) area.lineTo(x(i), y(down[i]))
            area.lineTo(w, h); area.close()
            fill.color = (color and 0x00FFFFFF) or 0x33000000
            canvas.drawPath(area, fill)
            line.color = color
            stroke.reset(); stroke.moveTo(0f, y(down[0]))
            for (i in 1 until POINTS) stroke.lineTo(x(i), y(down[i]))
            canvas.drawPath(stroke, line)
            line.color = 0xFFFF9F0A.toInt()
            stroke.reset(); stroke.moveTo(0f, y(up[0]))
            for (i in 1 until POINTS) stroke.lineTo(x(i), y(up[i]))
            canvas.drawPath(stroke, line)
        }
    }

    /**
     * Connection and SIM at a glance. It follows the state of the device: speeds while data moves
     * (dimmed while idle), "No connection" with no link, a warning with a link that reaches
     * nothing, the aeroplane in airplane mode, and the SIM's own state (none, not ready, no
     * service, roaming) beside the carrier and signal.
     */
    private fun network(): View = column().apply {
        val good = 0xFF30D158.toInt(); val warn = 0xFFFF9F0A.toInt(); val bad = 0xFFFF453A.toInt()
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(title(R.string.widget_network), LinearLayout.LayoutParams(0, -2, 1f))
        val dot = View(context)
        header.addView(dot, LinearLayout.LayoutParams(dp(9), dp(9)))
        addView(header)

        val speeds = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        fun block(arrow: String, color: Int): Pair<TextView, TextView> {
            val value = text("0", 24f, Color.WHITE, true)
            val unit = text("B/s", 11f, 0xFFA0A0A0.toInt())
            speeds.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(arrow, 12f, color, true)); addView(value); addView(unit)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            return value to unit
        }
        val (downValue, downUnit) = block("↓ DOWNLOAD", accent)
        val (upValue, upUnit) = block("↑ UPLOAD", warn)
        addView(speeds, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        val graph = SpeedGraph()
        addView(graph, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6); bottomMargin = dp(6) })

        val linkText = text("", 12f, Color.WHITE, true).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }
        val simRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val bars = io.github.mackdex.utils.SignalDrawable(0)
        simRow.addView(ImageView(context).apply { setImageDrawable(bars) }, LinearLayout.LayoutParams(dp(16), dp(13)).apply { marginEnd = dp(6) })
        val simText = text("", 12f, 0xFFA0A0A0.toInt()).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }
        simRow.addView(simText, LinearLayout.LayoutParams(0, -2, 1f))
        addView(linkText); addView(simRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })

        val status = io.github.mackdex.utils.NetworkStatus(context) { prefs.getString("sim_lte_label", "4G") ?: "4G" }
        var wifiName: String? = null; var wifiAt = 0L
        val scope = scopeFor(this)

        fun split(bps: Double): Pair<String, String> {
            val text = io.github.mackdex.utils.NetworkStatus.format(bps)
            return text.substringBefore(' ') to text.substringAfter(' ')
        }

        fun refresh() {
            val now = status.sample()
            val offline = now.link == io.github.mackdex.utils.NetworkStatus.Link.OFFLINE
            val tint = when { offline -> bad; now.noInternet -> warn; else -> good }
            dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(tint) }
            if (offline || now.airplane && now.link == io.github.mackdex.utils.NetworkStatus.Link.OFFLINE) {
                downValue.text = "–"; upValue.text = "–"; downUnit.text = ""; upUnit.text = ""
            } else {
                split(now.downBytesPerSecond).let { downValue.text = it.first; downUnit.text = it.second }
                split(now.upBytesPerSecond).let { upValue.text = it.first; upUnit.text = it.second }
            }
            val dim = if (offline || now.idle) 0.55f else 1f
            downValue.alpha = dim; upValue.alpha = dim
            graph.push(if (offline) 0.0 else now.downBytesPerSecond, if (offline) 0.0 else now.upBytesPerSecond, accent)

            // The Wi-Fi name is only known to the shell; ask now and then, and only while on Wi-Fi.
            val onWifi = now.link == io.github.mackdex.utils.NetworkStatus.Link.WIFI
            if (onWifi && System.currentTimeMillis() - wifiAt > 20_000) {
                wifiAt = System.currentTimeMillis()
                scope.launch { wifiName = io.github.mackdex.panel.ConnectionNames.wifi(context) }
            }
            if (!onWifi) wifiName = null
            linkText.text = when {
                now.airplane && offline -> context.getString(R.string.widget_net_airplane)
                offline -> context.getString(R.string.widget_net_offline)
                onWifi -> listOfNotNull(context.getString(R.string.widget_net_wifi), wifiName).joinToString(" · ")
                now.link == io.github.mackdex.utils.NetworkStatus.Link.ETHERNET -> context.getString(R.string.widget_net_ethernet)
                else -> context.getString(R.string.widget_net_mobile) + if (now.type.isNotEmpty()) " · ${now.type}" else ""
            } + (if (now.vpn) " · " + context.getString(R.string.widget_net_vpn) else "")
            linkText.setTextColor(if (now.noInternet && !offline) warn else if (offline) bad else Color.WHITE)
            if (now.noInternet && !offline) linkText.text = context.getString(R.string.widget_net_no_internet)

            bars.crossed = !now.inService; bars.bars = now.bars; bars.invalidateSelf()
            simText.text = when {
                now.airplane -> context.getString(R.string.widget_net_radios_off)
                !now.simReady && now.carrier.isEmpty() -> context.getString(R.string.widget_net_sim_none)
                !now.simReady -> context.getString(R.string.widget_net_sim_locked)
                !now.inService -> context.getString(R.string.widget_net_sim_no_service, now.carrier.ifEmpty { "SIM" })
                now.roaming -> context.getString(R.string.widget_net_roaming, now.carrier)
                else -> listOf(now.carrier, now.type).filter { it.isNotEmpty() }.joinToString(" · ")
            }
        }
        refresh()
        // Samples run only while the card is attached, and a hidden card checks back slowly.
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { status.start() }
            override fun onViewDetachedFromWindow(v: View) { status.stop() }
        })
        if (isAttachedToWindow) status.start()
        refreshWhileShown(this, 1_000) { refresh() }
    }


    // Network gauge -------------------------------------------------------------------------------------

    /**
     * A speedometer for the connection, after the round network gauges of dashboards: a ring that
     * fills with the download speed, the speed in Mbps in the middle over a graph of the last
     * minute, upload and peak underneath, and a bubble on each side for the link (Wi-Fi, mobile,
     * offline, airplane) and the SIM (signal and type). Everything is drawn from the view's own
     * size, so it stays sharp and in proportion at any size.
     */
    private inner class NetworkGauge : View(context) {
        var link = io.github.mackdex.utils.NetworkStatus.Link.OFFLINE
        var airplane = false; var noInternet = false
        var simBars = 0; var simCrossed = true; var simType = ""
        /** Wi-Fi signal 0..4, or -1 when unknown; drawn on the link bubble while on Wi-Fi. */
        var wifiBars = -1
        // All in bytes a second; the unit shown is chosen from the size of the number.
        var downBps = 0f; var upBps = 0f; var peakBps = 0f
        var wifi: String? = null; var carrier = ""
        private var shown = 0f      // what the ring and the number are drawn at, eased towards the real value
        private var animator: android.animation.ValueAnimator? = null
        private val history = FloatArray(POINTS)
        private val upHistory = FloatArray(POINTS)

        private val good = if (layout == ShellLayout.BAR_DOCK) 0xFF0A84FF.toInt() else accent
        private val warn = 0xFFFF9F0A.toInt(); private val bad = 0xFFFF453A.toInt()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = android.graphics.Path()
        private val rect = RectF()
        private val signal = io.github.mackdex.utils.SignalDrawable(0)
        private val wifiOn = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_wifi_on)?.mutate()
        private val wifiOff = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_wifi_off)?.mutate()
        private val plane = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_airplane)?.mutate()
        private val ethernet = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_ethernet)?.mutate()
        private val mobileData = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_mobile_data)?.mutate()

        private val state get() = when {
            airplane -> bad
            link == io.github.mackdex.utils.NetworkStatus.Link.OFFLINE -> bad
            noInternet -> warn
            else -> good
        }
        private val live get() = state == good

        init { background = background() }

        fun push(down: Float, up: Float) {
            System.arraycopy(history, 1, history, 0, POINTS - 1); System.arraycopy(upHistory, 1, upHistory, 0, POINTS - 1)
            history[POINTS - 1] = down; upHistory[POINTS - 1] = up
            downBps = down; upBps = up; peakBps = maxOf(peakBps, down)
            animator?.cancel()
            animator = android.animation.ValueAnimator.ofFloat(shown, down).apply {
                duration = 800; interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        override fun onDetachedFromWindow() { animator?.cancel(); super.onDetachedFromWindow() }

        /** 0 to 1 along a scale that gives a trickle and a gigabit link each their place on the ring. */
        private fun fraction(mbps: Float) = (Math.log10(1.0 + mbps) / Math.log10(1.0 + 1000.0)).toFloat().coerceIn(0f, 1f)

        private fun parts(bps: Float) = io.github.mackdex.utils.NetworkStatus.parts(bps.toDouble())

        private fun label(c: Canvas, text: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) {
            paint.style = Paint.Style.FILL; paint.color = color; paint.textSize = size; paint.textAlign = align
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            c.drawText(text, x, y, paint)
        }

        override fun onDraw(c: Canvas) {
            val side = minOf(width, height).toFloat()
            val cx = width / 2f; val cy = height / 2f
            val tint = state
            val dim = if (live && shown < io.github.mackdex.utils.NetworkStatus.IDLE_BPS) 0.55f else 1f
            val ringR = side * 0.40f; val ring = side * 0.05f

            // The disc inside the ring, lit from the state colour.
            paint.style = Paint.Style.FILL
            paint.shader = android.graphics.RadialGradient(cx, cy, ringR, intArrayOf((tint and 0x00FFFFFF) or 0x30000000, 0x00000000), floatArrayOf(0.2f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, ringR - ring / 2, paint); paint.shader = null

            // The ring: a track, then the part the speed fills, with a soft glow and a head at its end.
            rect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = ring; paint.strokeCap = Paint.Cap.ROUND
            paint.color = 0x22FFFFFF; c.drawArc(rect, 0f, 360f, false, paint)
            val sweep = if (live) 360f * fraction(shown * 8f / 1_000_000f) else if (state == warn) 360f * 0.08f else 0f
            if (sweep > 0.5f) {
                for ((grow, alpha) in listOf(2.2f to 0x18, 1.6f to 0x30, 1.0f to 0xFF)) {
                    paint.strokeWidth = ring * grow
                    paint.color = (tint and 0x00FFFFFF) or (alpha shl 24)
                    if (alpha == 0xFF) paint.alpha = (255 * dim).toInt()
                    c.drawArc(rect, -90f, sweep, false, paint)
                }
                paint.strokeWidth = ring
                val a = Math.toRadians((-90f + sweep).toDouble())
                val hx = cx + ringR * Math.cos(a).toFloat(); val hy = cy + ringR * Math.sin(a).toFloat()
                paint.style = Paint.Style.FILL; paint.color = Color.WHITE
                c.drawCircle(hx, hy, ring * 0.55f, paint)
            }

            // The speed, large, with its unit.
            val showSpeed = live || state == warn
            val (speedText, speedUnit) = parts(shown)
            label(c, if (showSpeed) speedText else "–", cx, cy - side * 0.07f, side * 0.20f, Color.WHITE, true)
            label(c, if (showSpeed) speedUnit else "", cx, cy - side * 0.07f + side * 0.085f, side * 0.07f, 0xB3FFFFFF.toInt())

            // The state in words, between the number and the graph.
            val status = when {
                airplane -> context.getString(R.string.widget_net_airplane)
                link == io.github.mackdex.utils.NetworkStatus.Link.OFFLINE -> context.getString(R.string.widget_net_offline)
                noInternet -> context.getString(R.string.widget_net_no_internet)
                link == io.github.mackdex.utils.NetworkStatus.Link.WIFI -> wifi ?: context.getString(R.string.widget_net_wifi)
                link == io.github.mackdex.utils.NetworkStatus.Link.ETHERNET -> context.getString(R.string.widget_net_ethernet)
                else -> carrier.ifEmpty { context.getString(R.string.widget_net_mobile) }
            }
            paint.textSize = side * 0.055f
            val fitted = android.text.TextUtils.ellipsize(status, android.text.TextPaint(paint), side * 0.42f, android.text.TextUtils.TruncateAt.END).toString()
            label(c, fitted, cx, cy + side * 0.075f, side * 0.055f, tint and 0x00FFFFFF or 0xEE000000.toInt(), true)

            // A graph of the last minute, inside the disc: download filled, upload as a line.
            val gx0 = cx - side * 0.25f; val gx1 = cx + side * 0.25f
            val gy1 = cy + side * 0.19f; val gh = side * 0.075f
            // A trickle must not fill the graph: it never scales below 5 Mbps.
            val top = maxOf(history.max(), upHistory.max(), 625_000f)
            fun gx(i: Int) = gx0 + (gx1 - gx0) * i / (POINTS - 1)
            fun gy(v: Float) = gy1 - (v / top) * gh
            path.reset(); path.moveTo(gx0, gy1)
            for (i in 0 until POINTS) path.lineTo(gx(i), gy(history[i]))
            path.lineTo(gx1, gy1); path.close()
            paint.style = Paint.Style.FILL; paint.color = (tint and 0x00FFFFFF) or 0x44000000; c.drawPath(path, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = side * 0.008f; paint.strokeJoin = Paint.Join.ROUND
            path.reset(); path.moveTo(gx0, gy(upHistory[0]))
            for (i in 1 until POINTS) path.lineTo(gx(i), gy(upHistory[i]))
            paint.color = 0xFFFF9F0A.toInt(); c.drawPath(path, paint)

            // Upload and peak, at the foot of the disc.
            val fy = cy + side * 0.30f
            fun speedLabel(prefix: String, bps: Float, x: Float, color: Int) {
                val (v, u) = parts(bps)
                val text = "$prefix $v $u"
                // Long values ("263 KB/s") get a smaller size rather than running into each other.
                paint.typeface = Typeface.DEFAULT_BOLD
                var size = side * 0.06f
                paint.textSize = size
                val limit = side * 0.29f
                if (paint.measureText(text) > limit) size *= limit / paint.measureText(text)
                label(c, text, x, fy, size, color, true)
            }
            speedLabel("↑", upBps, cx - side * 0.145f, 0xFFFF9F0A.toInt())
            speedLabel("▲", peakBps, cx + side * 0.145f, 0xCCFFFFFF.toInt())

            // Side bubbles on the ring: the link on the left, the SIM on the right.
            fun bubble(x: Float, y: Float, color: Int, draw: (Float) -> Unit) {
                val r = side * 0.085f
                paint.style = Paint.Style.FILL; paint.color = 0xF2141A24.toInt(); c.drawCircle(x, y, r, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = side * 0.008f; paint.color = color; c.drawCircle(x, y, r, paint)
                draw(r)
            }
            bubble(cx - ringR, cy, tint) { r ->
                // The left bubble is the way the device is online: Wi-Fi, mobile data (the SIM), Ethernet,
                // or the state when it is not (offline, airplane).
                val icon = when {
                    airplane -> plane
                    link == io.github.mackdex.utils.NetworkStatus.Link.OFFLINE -> wifiOff
                    link == io.github.mackdex.utils.NetworkStatus.Link.ETHERNET -> ethernet
                    link == io.github.mackdex.utils.NetworkStatus.Link.MOBILE -> mobileData
                    else -> wifiOn
                }
                if (icon === wifiOn && wifiBars >= 0) {
                    // On Wi-Fi the bubble is a Wi-Fi fan whose arcs light up with the signal.
                    val ox = cx - ringR; val oy = cy + r * 0.38f
                    paint.style = Paint.Style.FILL; paint.color = Color.WHITE
                    paint.color = if (wifiBars >= 1) Color.WHITE else 0x44FFFFFF
                    c.drawCircle(ox, oy, r * 0.09f, paint)
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = r * 0.11f; paint.strokeCap = Paint.Cap.ROUND
                    for (arc in 1..3) {
                        val radius = r * 0.27f * arc
                        // Bars 1 lights the dot, 2 the first arc, 3 the second, 4 the third.
                        paint.color = if (wifiBars >= arc + 1) Color.WHITE else 0x44FFFFFF
                        rect.set(ox - radius, oy - radius, ox + radius, oy + radius)
                        c.drawArc(rect, -135f, 90f, false, paint)
                    }
                    label(c, "Wi-Fi", ox, cy + r * 0.8f, r * 0.34f, Color.WHITE, true)
                } else {
                    icon?.setTint(Color.WHITE)
                    icon?.setBounds((cx - ringR - r * 0.55f).toInt(), (cy - r * 0.55f).toInt(), (cx - ringR + r * 0.55f).toInt(), (cy + r * 0.55f).toInt())
                    icon?.draw(c)
                    if (icon === ethernet) label(c, "LAN", cx - ringR, cy + r * 0.8f, r * 0.34f, Color.WHITE, true)
                }
            }
            bubble(cx + ringR, cy, if (simCrossed) 0x66FFFFFF else good) { r ->
                signal.crossed = simCrossed; signal.bars = simBars
                val bw = r * 0.95f; val bh = r * 0.72f
                val bx = cx + ringR - bw / 2; val by = cy - r * 0.62f
                signal.setBounds(bx.toInt(), by.toInt(), (bx + bw).toInt(), (by + bh).toInt()); signal.draw(c)
                label(c, if (simCrossed) "SIM" else simType.ifEmpty { "•" }, cx + ringR, cy + r * 0.72f, r * 0.5f, Color.WHITE, true)
            }
        }
    }

    private fun networkGauge(): View {
        val gauge = NetworkGauge()
        val status = io.github.mackdex.utils.NetworkStatus(context) { prefs.getString("sim_lte_label", "4G") ?: "4G" }
        var wifiAt = 0L
        val scope = scopeFor(gauge)
        fun refresh() {
            val now = status.sample()
            gauge.airplane = now.airplane
            gauge.link = now.link; gauge.noInternet = now.noInternet && now.link != io.github.mackdex.utils.NetworkStatus.Link.OFFLINE
            gauge.wifiBars = now.wifiBars
            gauge.simBars = now.bars; gauge.simCrossed = !now.inService; gauge.simType = now.type; gauge.carrier = now.carrier
            val offline = now.link == io.github.mackdex.utils.NetworkStatus.Link.OFFLINE
            gauge.push(if (offline) 0f else now.downBytesPerSecond.toFloat(), if (offline) 0f else now.upBytesPerSecond.toFloat())
            if (now.link == io.github.mackdex.utils.NetworkStatus.Link.WIFI) {
                if (System.currentTimeMillis() - wifiAt > 20_000) {
                    wifiAt = System.currentTimeMillis()
                    scope.launch { gauge.wifi = io.github.mackdex.panel.ConnectionNames.wifi(context) }
                }
            } else gauge.wifi = null
        }
        gauge.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { status.start() }
            override fun onViewDetachedFromWindow(v: View) { status.stop() }
        })
        status.start()
        refresh()
        refreshWhileShown(gauge, 1_000) { refresh() }
        return gauge
    }

    // Lifecycle -----------------------------------------------------------------------------------------

    /** Runs [action] every [period] ms while [view] is on screen. */
    private fun refreshWhileShown(view: View, period: Long, action: () -> Unit) {
        // "On screen" means seen: with an app in front or the screen off the card is still attached,
        // and refreshing it then is work nobody sees. It looks again at a slow pace until it is shown.
        val tick = object : Runnable {
            override fun run() {
                val seen = view.windowVisibility == View.VISIBLE && view.isShown
                if (seen) action()
                main.postDelayed(this, if (seen) period else maxOf(period, HIDDEN_PERIOD_MS))
            }
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { main.removeCallbacks(tick); main.postDelayed(tick, period) }
            override fun onViewDetachedFromWindow(v: View) { main.removeCallbacks(tick) }
        })
    }

    private fun scopeFor(view: View): CoroutineScope {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { scope.cancel() }
        })
        return scope
    }
}
