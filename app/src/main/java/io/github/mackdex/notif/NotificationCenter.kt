package io.github.mackdex.notif

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.adapters.NotificationAdapter
import io.github.mackdex.panel.SystemToggle
import io.github.mackdex.panel.SystemToggles
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/**
 * The panel under the top bar's clock: notifications on the left; date, month calendar,
 * today's events, world clocks and weather on the right.
 */
class NotificationCenter(
    private val context: Context,
    private val windowManager: WindowManager,
    private val host: Host
) {
    interface Host : NotificationAdapter.OnNotificationClickListener {
        fun notifications(): Array<StatusBarNotification>
        fun clearAllNotifications()
        fun launch(intent: Intent)
    }

    private var panel: View? = null
    private var scope: CoroutineScope? = null
    private var hiddenAt = 0L
    private var shownMonth: YearMonth = YearMonth.now()

    val isShowing: Boolean get() = panel != null

    /**
     * [edgeOffset] is the height of the bar the panel is attached to. It hangs centred
     * under a top bar, or sits in the corner above a bottom taskbar when [fromBottom].
     */
    fun toggle(edgeOffset: Int, fromBottom: Boolean = false) {
        // Same guard as the control panel: the tap that closes it must not reopen it.
        if (SystemClock.uptimeMillis() - hiddenAt < REOPEN_GUARD_MS) return
        if (isShowing) hide() else show(edgeOffset, fromBottom)
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show(edgeOffset: Int, fromBottom: Boolean = false) {
        if (isShowing) return
        val view = LayoutInflater.from(ContextThemeWrapper(context, R.style.AppTheme_Dock))
            .inflate(R.layout.notification_center, null)
        val shell = io.github.mackdex.desktop.ShellLayout.from(PreferenceManager.getDefaultSharedPreferences(context))
        val winStyle = io.github.mackdex.desktop.WinStyle(shell)
        if (shell.hasPanels) {
            // Windows 11: one dark panel holding the tiles, instead of tiles floating on the desktop.
            view.setBackgroundResource(winStyle.panel)
            val column = (view as android.view.ViewGroup).getChildAt(0) as android.view.ViewGroup
            val pad = Utils.dpToPx(context, 8)
            column.setPadding(pad, pad, pad, pad)
            for (i in 0 until column.childCount) column.getChildAt(i).setBackgroundResource(winStyle.card)
        }
        // A column down the right edge, from the bar it hangs off to near the far edge.
        val gap = Utils.dpToPx(context, 8)
        val screenHeight = context.resources.displayMetrics.heightPixels
        val params = Utils.makeWindowParams(
            Utils.dpToPx(context, WIDTH_DP),
            screenHeight - edgeOffset - gap - Utils.dpToPx(context, FAR_EDGE_ROOM_DP), context
        )
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = (if (fromBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.END
        params.x = gap
        params.y = edgeOffset + gap
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) hide()
            false
        }

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = newScope
        panel = view
        shownMonth = YearMonth.now()

        view.findViewById<RecyclerView>(R.id.nc_list).layoutManager = LinearLayoutManager(context)
        view.findViewById<View>(R.id.nc_clear).setOnClickListener { host.clearAllNotifications() }
        view.findViewById<View>(R.id.nc_prev).setOnClickListener { showMonth(shownMonth.minusMonths(1)) }
        view.findViewById<View>(R.id.nc_next).setOnClickListener { showMonth(shownMonth.plusMonths(1)) }
        bindDoNotDisturb(view.findViewById(R.id.nc_dnd), newScope)

        val today = LocalDate.now()
        fun paintDate() {
            val now = LocalDate.now()
            view.findViewById<TextView>(R.id.nc_weekday).text = now.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            view.findViewById<TextView>(R.id.nc_date).text = now.format(DateTimeFormatter.ofPattern("MMMM d yyyy", Locale.getDefault()))
        }
        paintDate()

        refreshNotifications()
        showMonth(shownMonth)
        showEvents(view.findViewById(R.id.nc_events), today, newScope)
        showWeather(view.findViewById(R.id.nc_weather), newScope)
        windowManager.addView(view, params)

        val clocks = view.findViewById<LinearLayout>(R.id.nc_clocks)
        newScope.launch {
            var shownDay = today
            while (isActive) {
                showClocks(clocks)
                // Past midnight the heading, the month and the day's events move on without reopening the panel.
                val now = LocalDate.now()
                if (now != shownDay) {
                    shownDay = now
                    paintDate()
                    showMonth(YearMonth.from(now).also { shownMonth = it })
                    showEvents(view.findViewById(R.id.nc_events), now, newScope)
                }
                delay(CLOCK_REFRESH_MS)
            }
        }
    }

    fun hide() {
        val view = panel ?: return
        hiddenAt = SystemClock.uptimeMillis()
        scope?.cancel()
        scope = null
        panel = null
        try {
            windowManager.removeView(view)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Notification centre window was already gone", e)
        }
    }

    /** Call when a notification is posted or removed. Does nothing while the panel is closed. */
    fun refreshNotifications() {
        val view = panel ?: return
        val list = view.findViewById<RecyclerView>(R.id.nc_list)
        val notifications = host.notifications()
        val adapter = list.adapter
        if (adapter is NotificationAdapter) adapter.updateNotifications(notifications)
        else list.adapter = NotificationAdapter(list.context, notifications, host, cards = true)
        view.findViewById<View>(R.id.nc_empty).isVisible = notifications.isEmpty()
    }

    private fun bindDoNotDisturb(switch: Switch, scope: CoroutineScope) {
        switch.isChecked = SystemToggles.isOn(context, SystemToggle.DO_NOT_DISTURB)
        switch.setOnClickListener {
            val wanted = switch.isChecked
            switch.isEnabled = false
            scope.launch {
                SystemToggles.set(context, SystemToggle.DO_NOT_DISTURB, wanted)
                switch.isChecked = SystemToggles.isOn(context, SystemToggle.DO_NOT_DISTURB)
                switch.isEnabled = true
            }
        }
    }

    private fun showMonth(month: YearMonth) {
        val view = panel ?: return
        shownMonth = month
        view.findViewById<TextView>(R.id.nc_month).text =
            month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
        val calendar = view.findViewById<MonthView>(R.id.nc_calendar)
        calendar.month = month
        calendar.eventDays = emptySet()
        scope?.launch {
            val days = withContext(Dispatchers.IO) { CalendarEvents.daysWithEvents(context, month) }
            if (shownMonth == month) calendar.eventDays = days
        }
    }

    private fun showEvents(card: LinearLayout, day: LocalDate, scope: CoroutineScope) {
        card.removeAllViews()
        card.addView(heading(R.string.nc_today))
        if (!CalendarEvents.hasPermission(context)) {
            card.addView(line(context.getString(R.string.nc_calendar_permission), bold = false).apply {
                setOnClickListener {
                    hide()
                    host.launch(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(Uri.fromParts("package", context.packageName, null))
                    )
                }
            })
            return
        }
        scope.launch {
            val events = withContext(Dispatchers.IO) { CalendarEvents.on(context, day) }
            if (events.isEmpty()) card.addView(line(context.getString(R.string.nc_no_events), bold = false))
            val time = DateFormat.getTimeFormat(context)
            events.forEach { event ->
                card.addView(line(event.title.ifBlank { context.getString(R.string.nc_untitled) }, bold = true))
                card.addView(
                    caption(
                        if (event.allDay) context.getString(R.string.nc_all_day)
                        else time.format(Date(event.begin)) + " – " + time.format(Date(event.end))
                    )
                )
            }
        }
    }

    private fun showClocks(card: LinearLayout) {
        card.removeAllViews()
        card.addView(heading(R.string.nc_world_clocks))
        val local = ZonedDateTime.now()
        val formatter = DateTimeFormatter.ofPattern(
            if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault()
        )
        clockZones().forEach { zone ->
            val there = local.withZoneSameInstant(zone)
            val hoursAhead = (there.offset.totalSeconds - local.offset.totalSeconds) / 3600.0
            val difference = (if (hoursAhead >= 0) "+" else "") +
                    (if (hoursAhead % 1.0 == 0.0) hoursAhead.toInt().toString() else hoursAhead.toString())
            val row = LinearLayout(card.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(
                line(zone.id.substringAfterLast('/').replace('_', ' '), bold = false),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(line(there.format(formatter), bold = true))
            row.addView(caption(difference).apply { setPadding(Utils.dpToPx(context, 10), 0, 0, 0) })
            card.addView(row)
        }
    }

    /** Zone ids from settings, one per comma; the device's own zone if none are valid. */
    private fun clockZones(): List<ZoneId> {
        val configured = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(KEY_WORLD_CLOCKS, "").orEmpty()
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .mapNotNull { id ->
                try {
                    ZoneId.of(id)
                } catch (e: Exception) {
                    Log.w(TAG, "Ignoring unknown time zone in settings: $id")
                    null
                }
            }
        return configured.ifEmpty { listOf(ZoneId.systemDefault()) }
    }

    private fun showWeather(card: LinearLayout, scope: CoroutineScope) {
        card.removeAllViews()
        card.addView(heading(R.string.nc_weather))
        scope.launch {
            when (val state = Weather.load(context)) {
                Weather.State.Off -> card.addView(line(context.getString(R.string.nc_weather_off), false))
                Weather.State.NoCity -> card.addView(line(context.getString(R.string.nc_weather_no_city), false))
                Weather.State.Unavailable -> card.addView(line(context.getString(R.string.nc_weather_failed), false))
                is Weather.State.Ready -> {
                    (card.getChildAt(0) as TextView).text =
                        context.getString(R.string.nc_weather_in, state.forecast.place)
                    val row = LinearLayout(card.context).apply { orientation = LinearLayout.HORIZONTAL }
                    state.forecast.hours.forEach { hour ->
                        val column = LinearLayout(card.context).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                        }
                        column.addView(caption(hour.label))
                        column.addView(ImageView(card.context).apply {
                            setImageResource(hour.icon)
                            setColorFilter(ICON_TINT)
                        }, LinearLayout.LayoutParams(Utils.dpToPx(context, 28), Utils.dpToPx(context, 36)))
                        column.addView(line("${hour.temperature}°", bold = true))
                        row.addView(column, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    }
                    card.addView(row)
                }
            }
        }
    }

    private fun heading(text: Int) = TextView(context).apply {
        setText(text)
        setTextColor(MUTED)
        textSize = 13f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, 0, 0, Utils.dpToPx(context, 6))
    }

    private fun line(text: String, bold: Boolean) = TextView(context).apply {
        this.text = text
        setTextColor(PRIMARY)
        textSize = 14f
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun caption(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(MUTED)
        textSize = 11f
    }

    companion object {
        const val KEY_WORLD_CLOCKS = "world_clocks"
        private const val TAG = "MackDex/NotifCentre"
        private const val WIDTH_DP = 360
        // Room left at the far end of the column, for the dock or the status bar.
        private const val FAR_EDGE_ROOM_DP = 64
        private const val REOPEN_GUARD_MS = 250L
        private const val CLOCK_REFRESH_MS = 20_000L
        private const val PRIMARY = 0xFFFFFFFF.toInt()
        private const val MUTED = 0xFF8E9AA3.toInt()
        private const val ICON_TINT = 0xFFD6ECFA.toInt()
    }
}
