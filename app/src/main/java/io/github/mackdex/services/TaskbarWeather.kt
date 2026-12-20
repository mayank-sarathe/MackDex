package io.github.mackdex.services

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import io.github.mackdex.R
import io.github.mackdex.notif.Weather
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How often the taskbar weather button looks for a fresher forecast (the forecast itself is kept for 30 minutes). */
private const val REFRESH_MS = 15 * 60_000L

/**
 * The weather button at the left end of the Windows 11 taskbar: an icon, the temperature and the
 * condition. It reads the forecast when the bar is built and again every quarter of an hour, for
 * as long as it is attached to a bar; [release] stops it.
 */
class TaskbarWeather(private val context: Context, private val scope: CoroutineScope) {
    private val handler = Handler(Looper.getMainLooper())
    private var bar: View? = null
    private val tick = Runnable {
        Log.d("MackDex/Weather", "Taskbar weather refresh")
        update()
    }

    /** Starts keeping the button of [bar] up to date. */
    fun attach(bar: View) { this.bar = bar; update() }

    fun release() { handler.removeCallbacks(tick); bar = null }

    private fun update() {
        val bar = bar ?: return
        val icon = bar.findViewById<ImageView>(R.id.dock_weather_icon)
        val temp = bar.findViewById<TextView>(R.id.dock_weather_temp)
        val text = bar.findViewById<TextView>(R.id.dock_weather_text)
        scope.launch {
            val state = Weather.load(context)
            val now = (state as? Weather.State.Ready)?.forecast?.let { it.current ?: it.hours.firstOrNull() }
            if (now == null) {
                icon.setImageResource(R.drawable.ic_widgets); icon.setColorFilter(0xFFFFFFFF.toInt())
                temp.text = context.getString(R.string.widgets_title); text.isVisible = false
            } else {
                icon.setImageResource(now.icon)
                icon.setColorFilter(when (now.icon) {
                    R.drawable.ic_weather_clear -> 0xFFFFC83D.toInt()
                    R.drawable.ic_weather_rain -> 0xFF6CB6FF.toInt()
                    R.drawable.ic_night_light -> 0xFFB8B5FF.toInt()
                    else -> 0xFFD0D8E8.toInt()
                })
                temp.text = "${now.temperature}°C"; text.text = now.condition; text.isVisible = true
            }
        }
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, REFRESH_MS)
    }
}
