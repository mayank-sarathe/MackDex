package io.github.mackdex.notif

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime

/**
 * Hourly forecast from Open-Meteo (no account or key). Off unless the user turns it on and
 * names a city; the only things sent are that city name, then its coordinates.
 */
object Weather {
    private const val TAG = "MackDex/Weather"
    const val KEY_ENABLED = "weather_enabled"
    const val KEY_CITY = "weather_city"
    private const val KEY_CACHE = "weather_cache"
    private const val KEY_CACHE_TIME = "weather_cache_time"
    private const val KEY_CACHE_CITY = "weather_cache_city"
    private const val CACHE_MS = 30 * 60 * 1000L
    private const val HOURS_SHOWN = 5
    private const val TIMEOUT_MS = 8_000

    data class Hour(val label: String, val temperature: Int, val icon: Int, val condition: String = "")
    data class Forecast(val place: String, val hours: List<Hour>, val current: Hour? = null)

    sealed class State {
        object Off : State()
        object NoCity : State()
        object Unavailable : State()
        data class Ready(val forecast: Forecast) : State()
    }

    suspend fun load(context: Context): State {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (!prefs.getBoolean(KEY_ENABLED, false)) return State.Off
        val city = prefs.getString(KEY_CITY, "").orEmpty().trim()
        if (city.isEmpty()) return State.NoCity

        val fresh = System.currentTimeMillis() - prefs.getLong(KEY_CACHE_TIME, 0) < CACHE_MS &&
                prefs.getString(KEY_CACHE_CITY, null) == city
        val json = if (fresh) prefs.getString(KEY_CACHE, null) else null
        val payload = json ?: fetch(city)?.also {
            prefs.edit {
                putString(KEY_CACHE, it)
                putString(KEY_CACHE_CITY, city)
                putLong(KEY_CACHE_TIME, System.currentTimeMillis())
            }
        } ?: return State.Unavailable
        return parse(payload)?.let { State.Ready(it) } ?: State.Unavailable
    }

    /** Returns one JSON object holding the place name and the forecast, or null on failure. */
    private suspend fun fetch(city: String): String? = withContext(Dispatchers.IO) {
        try {
            val place = JSONObject(
                get(
                    "https://geocoding-api.open-meteo.com/v1/search?count=1&name=" +
                            URLEncoder.encode(city, "UTF-8")
                )
            ).optJSONArray("results")?.optJSONObject(0)
            if (place == null) {
                Log.w(TAG, "No place found for the configured city")
                return@withContext null
            }
            val forecast = JSONObject(
                get(
                    "https://api.open-meteo.com/v1/forecast?timezone=auto&forecast_days=2" +
                            "&hourly=temperature_2m,weather_code,is_day" +
                            "&latitude=${place.getDouble("latitude")}" +
                            "&longitude=${place.getDouble("longitude")}"
                )
            )
            JSONObject().put("place", place.getString("name")).put("forecast", forecast).toString()
        } catch (e: Exception) {
            Log.w(TAG, "Weather request failed", e)
            null
        }
    }

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(payload: String): Forecast? = try {
        val root = JSONObject(payload)
        val hourly = root.getJSONObject("forecast").getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val temperatures = hourly.getJSONArray("temperature_2m")
        val codes = hourly.getJSONArray("weather_code")
        val isDay = hourly.getJSONArray("is_day")
        val now = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
        fun hourAt(index: Int, time: LocalDateTime) = Hour(
            "%d:00".format(time.hour),
            Math.round(temperatures.getDouble(index)).toInt(),
            icon(codes.getInt(index), isDay.getInt(index) == 1),
            condition(codes.getInt(index), isDay.getInt(index) == 1)
        )
        val all = (0 until times.length()).map { it to LocalDateTime.parse(times.getString(it)) }
        val hours = all.filter { (_, time) -> time.isAfter(now) }.take(HOURS_SHOWN).map { (i, t) -> hourAt(i, t) }
        val current = all.firstOrNull { (_, time) -> time == now }?.let { (i, t) -> hourAt(i, t) }
        if (hours.isEmpty()) null else Forecast(root.getString("place"), hours, current)
    } catch (e: Exception) {
        Log.w(TAG, "Unexpected weather response", e)
        null
    }

    /** A few words for a WMO weather code, as the Windows taskbar shows them. */
    private fun condition(code: Int, day: Boolean): String = when (code) {
        0 -> if (day) "Sunny" else "Clear"
        1 -> if (day) "Mostly sunny" else "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67, in 80..82 -> "Rain"
        in 71..77, 85, 86 -> "Snow"
        95, 96, 99 -> "Thunderstorms"
        else -> "Cloudy"
    }

    /** WMO weather codes, grouped into the four pictures MackDex has. */
    private fun icon(code: Int, day: Boolean): Int = when (code) {
        0, 1 -> if (day) R.drawable.ic_weather_clear else R.drawable.ic_night_light
        2, 3, 45, 48 -> R.drawable.ic_weather_cloud
        else -> R.drawable.ic_weather_rain
    }
}
