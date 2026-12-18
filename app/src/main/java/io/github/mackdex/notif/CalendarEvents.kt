package io.github.mackdex.notif

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/** Read-only access to the device calendar for the notification centre. */
object CalendarEvents {
    private const val TAG = "MackDex/Calendar"

    data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean)

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED

    /** Events that overlap [day], all-day ones first, then by start time. */
    fun on(context: Context, day: LocalDate): List<Event> {
        val zone = ZoneId.systemDefault()
        return query(
            context,
            day.atStartOfDay(zone).toInstant().toEpochMilli(),
            day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        ).sortedWith(compareByDescending<Event> { it.allDay }.thenBy { it.begin })
    }

    /** Days of [month] (1-based) on which at least one event starts. */
    fun daysWithEvents(context: Context, month: YearMonth): Set<Int> {
        val zone = ZoneId.systemDefault()
        val start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        return query(context, start, end).mapNotNull { event ->
            // All-day events are stored in UTC; reading them in local time can shift the day.
            val eventZone = if (event.allDay) ZoneOffset.UTC else zone
            Instant.ofEpochMilli(event.begin).atZone(eventZone).toLocalDate()
                .takeIf { YearMonth.from(it) == month }?.dayOfMonth
        }.toSet()
    }

    private fun query(context: Context, start: Long, end: Long): List<Event> {
        if (!hasPermission(context)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .also { ContentUris.appendId(it, start); ContentUris.appendId(it, end) }
            .build()
        val columns = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY
        )
        return try {
            context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(
                        Event(
                            cursor.getString(0).orEmpty(),
                            cursor.getLong(1),
                            cursor.getLong(2),
                            cursor.getInt(3) == 1
                        )
                    )
                }
            }.orEmpty()
        } catch (e: Exception) {
            Log.w(TAG, "Could not read calendar events", e)
            emptyList()
        }
    }
}
