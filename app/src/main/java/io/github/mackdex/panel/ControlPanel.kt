package io.github.mackdex.panel

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.media.AudioManager
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import io.github.mackdex.R
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The single panel that opens under the top bar's tray: battery, quick actions,
 * volume and brightness sliders, and one card per [SystemToggle].
 */
class ControlPanel(
    private val context: Context,
    private val windowManager: WindowManager,
    private val actions: Actions
) {
    interface Actions {
        fun takeScreenshot()
        fun snip()
        fun clipboard()
        fun emoji()
        fun lockScreen()
        fun showPowerMenu()
        fun openShellSettings()
        fun launch(intent: Intent)
    }

    private class Card(val toggle: SystemToggle, val view: View) {
        val icon: ImageView = view.findViewById(R.id.card_icon)
        val title: TextView = view.findViewById(R.id.card_title)
        val subtitle: TextView = view.findViewById(R.id.card_subtitle)
        val more: ImageView = view.findViewById(R.id.card_more)
        var busy = false
    }

    // Names shown under the Wi-Fi and Bluetooth cards while they are on; null until known.
    private var wifiName: String? = null
    private var bluetoothName: String? = null

    private var panel: View? = null
    private var scope: CoroutineScope? = null
    private var cards: List<Card> = emptyList()
    private var hiddenAt = 0L
    private var win11 = false
    private var style = io.github.mackdex.desktop.WinStyle(io.github.mackdex.desktop.ShellLayout.CENTERED)

    val isShowing: Boolean get() = panel != null

    /**
     * [edgeOffset] is the height in pixels of the bar the panel is attached to: it hangs
     * under a top bar, or sits above a bottom taskbar when [fromBottom].
     */
    fun toggle(edgeOffset: Int, fromBottom: Boolean = false) {
        // A tap on the tray while the panel is open first closes it as an outside touch;
        // without this guard the same tap would then reopen it.
        if (SystemClock.uptimeMillis() - hiddenAt < REOPEN_GUARD_MS) return
        if (isShowing) hide() else show(edgeOffset, fromBottom)
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show(edgeOffset: Int, fromBottom: Boolean = false) {
        if (isShowing) return
        val layout = io.github.mackdex.desktop.ShellLayout.from(
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        win11 = layout.isWindows
        style = io.github.mackdex.desktop.WinStyle(layout)
        val view = LayoutInflater.from(ContextThemeWrapper(context, R.style.AppTheme_Dock))
            .inflate(R.layout.control_panel, null)
        if (win11) styleWindows(view)
        val params = Utils.makeWindowParams(Utils.dpToPx(context, if (win11) 380 else PANEL_WIDTH_DP), -2, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = (if (fromBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.END
        params.x = Utils.dpToPx(context, 8)
        params.y = edgeOffset + Utils.dpToPx(context, 6)
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) hide()
            false
        }

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = newScope
        bindActions(view)
        bindSliders(view)
        bindSoundAndBrightness(view, newScope)
        cards = buildCards(view.findViewById(R.id.panel_cards), newScope)

        windowManager.addView(view, params)
        panel = view
        // Other things change these switches too (system settings, the shade), so keep
        // the cards in step for as long as the panel is open.
        newScope.launch {
            while (isActive) {
                refresh(view)
                delay(REFRESH_MS)
            }
        }
        newScope.launch {
            while (isActive) {
                wifiName = ConnectionNames.wifi(context)
                bluetoothName = ConnectionNames.bluetooth(context)
                delay(NAMES_REFRESH_MS)
            }
        }
    }

    fun hide() {
        val view = panel ?: return
        hiddenAt = SystemClock.uptimeMillis()
        scope?.cancel()
        scope = null
        panel = null
        cards = emptyList()
        try {
            windowManager.removeView(view)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Control panel window was already gone", e)
        }
    }

    private fun bindActions(view: View) {
        view.findViewById<View>(R.id.panel_screenshot).setOnClickListener {
            // Close first so the panel is not in the picture.
            hide()
            view.postDelayed({ actions.takeScreenshot() }, SCREENSHOT_DELAY_MS)
        }
        view.findViewById<View>(R.id.panel_snip).setOnClickListener {
            hide()
            view.postDelayed({ actions.snip() }, SCREENSHOT_DELAY_MS)
        }
        view.findViewById<View>(R.id.panel_clipboard).setOnClickListener { hide(); actions.clipboard() }
        view.findViewById<View>(R.id.panel_emoji).setOnClickListener { hide(); actions.emoji() }
        view.findViewById<View>(R.id.panel_settings).setOnClickListener {
            hide()
            actions.openShellSettings()
        }
        view.findViewById<View>(R.id.panel_lock).setOnClickListener {
            hide()
            actions.lockScreen()
        }
        view.findViewById<View>(R.id.panel_power).setOnClickListener {
            hide()
            actions.showPowerMenu()
        }
        view.findViewById<View>(R.id.panel_volume_more).setOnClickListener {
            hide()
            actions.launch(Intent(Settings.ACTION_SOUND_SETTINGS))
        }
    }

    private fun bindSoundAndBrightness(view: View, scope: CoroutineScope) {
        val auto = view.findViewById<ImageView>(R.id.panel_auto_brightness)
        auto.setOnClickListener {
            val wanted = !autoBrightness()
            try {
                Settings.System.putInt(
                    context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    if (wanted) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                    else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
            } catch (e: SecurityException) {
                scope.launch {
                    io.github.mackdex.privileged.ShizukuManager.exec(
                        "settings put system screen_brightness_mode " + if (wanted) 1 else 0
                    )
                }
            }
            paintSoundAndBrightness(view)
        }
        val modes = mapOf(
            R.id.panel_ring_normal to AudioManager.RINGER_MODE_NORMAL,
            R.id.panel_ring_vibrate to AudioManager.RINGER_MODE_VIBRATE,
            R.id.panel_ring_silent to AudioManager.RINGER_MODE_SILENT
        )
        val audio = context.getSystemService(AudioManager::class.java)
        modes.forEach { (id, mode) ->
            view.findViewById<View>(id).setOnClickListener {
                try {
                    audio.ringerMode = mode
                } catch (e: SecurityException) {
                    // Silent flips Do Not Disturb on some builds, which needs policy access.
                    scope.launch {
                        io.github.mackdex.privileged.ShizukuManager.exec(
                            "cmd audio set-ringer-mode " + when (mode) {
                                AudioManager.RINGER_MODE_SILENT -> "SILENT"
                                AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE"
                                else -> "NORMAL"
                            }
                        )
                        paintSoundAndBrightness(view)
                    }
                }
                paintSoundAndBrightness(view)
            }
        }
    }

    private fun autoBrightness() = Settings.System.getInt(
        context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
    ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    private fun paintSoundAndBrightness(view: View) {
        view.findViewById<View>(R.id.panel_auto_brightness).setBackgroundResource(
            if (win11) (if (autoBrightness()) style.tileOn else style.tileOff)
            else if (autoBrightness()) R.drawable.cc_icon_on else R.drawable.cc_icon_off
        )
        val ringer = context.getSystemService(AudioManager::class.java).ringerMode
        mapOf(
            R.id.panel_ring_normal to AudioManager.RINGER_MODE_NORMAL,
            R.id.panel_ring_vibrate to AudioManager.RINGER_MODE_VIBRATE,
            R.id.panel_ring_silent to AudioManager.RINGER_MODE_SILENT
        ).forEach { (id, mode) ->
            view.findViewById<View>(id).setBackgroundResource(
                if (ringer == mode) (if (win11) style.tileOn else R.drawable.cc_seg_on) else (if (win11) style.tileOff else R.drawable.cc_seg_off)
            )
        }
    }

    private fun bindSliders(view: View) {
        val audio = context.getSystemService(AudioManager::class.java)
        view.findViewById<SeekBar>(R.id.panel_volume).apply {
            max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            progress = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            onUserChange { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        }
        view.findViewById<SeekBar>(R.id.panel_brightness).apply {
            max = systemInt("config_screenBrightnessSettingMaximum", 255)
            min = systemInt("config_screenBrightnessSettingMinimum", 1)
            progress = Settings.System.getInt(
                context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, max / 2
            )
            onUserChange { value ->
                try {
                    Settings.System.putInt(
                        context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value
                    )
                } catch (e: SecurityException) {
                    Log.w(TAG, "Brightness needs the Modify system settings permission", e)
                }
            }
        }
    }

    private fun buildCards(container: LinearLayout, scope: CoroutineScope): List<Card> {
        val inflater = LayoutInflater.from(container.context)
        return SystemToggle.values().toList().chunked(if (win11) 3 else CARDS_PER_ROW).flatMap { rowToggles ->
            val row = LinearLayout(container.context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            container.addView(row)
            rowToggles.map { toggle ->
                val card = Card(toggle, inflater.inflate(if (win11) R.layout.control_card_win11 else R.layout.control_card, row, false))
                row.addView(card.view)
                card.icon.setImageResource(toggle.icon)
                card.title.setText(toggle.title)
                card.more.isVisible = toggle.hasDetails
                card.more.setOnClickListener { openSettings(toggle) }
                card.view.setOnClickListener { flip(card, scope) }
                card.view.setOnLongClickListener {
                    openSettings(toggle)
                    true
                }
                card
            }
        }
    }

    private fun flip(card: Card, scope: CoroutineScope) {
        if (card.busy) return
        card.busy = true
        val wanted = !SystemToggles.isOn(context, card.toggle)
        paint(card, wanted)
        scope.launch {
            val changed = SystemToggles.set(context, card.toggle, wanted)
            card.busy = false
            paint(card, SystemToggles.isOn(context, card.toggle))
            if (!changed) {
                Toast.makeText(
                    context,
                    context.getString(R.string.toggle_failed, context.getString(card.toggle.title)),
                    Toast.LENGTH_LONG
                ).show()
                openSettings(card.toggle)
            }
        }
    }

    private fun openSettings(toggle: SystemToggle) {
        hide()
        actions.launch(toggle.settingsIntent())
    }

    private fun refresh(view: View) {
        paintSoundAndBrightness(view)
        cards.filterNot { it.busy }.forEach { paint(it, SystemToggles.isOn(context, it.toggle)) }
        val batteryManager = context.getSystemService(BatteryManager::class.java)
        val battery = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        view.findViewById<TextView>(R.id.panel_battery).apply {
            text = context.getString(R.string.battery_percent, battery)
            // Set here because the panel is not inflated by AppCompat, which is what
            // reads the compat drawable attribute in the layout.
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                Utils.getBatteryDrawable(battery, batteryManager.isCharging), 0, 0, 0
            )
        }
    }

    private fun paint(card: Card, on: Boolean) {
        if (win11) {
            // Windows 11: the whole tile lights up in the accent colour, with dark text on it.
            val text = if (on) style.onTile else 0xFFFFFFFF.toInt()
            card.view.setBackgroundResource(if (on) style.tileOn else style.tileOff)
            card.title.setTextColor(text)
            card.subtitle.setTextColor(if (on) style.onTileSub else 0xB3FFFFFF.toInt())
            card.icon.setColorFilter(text)
            card.icon.background = null
            card.subtitle.text = context.getString(if (on) R.string.toggle_on else R.string.toggle_off)
            return
        }
        // The tile stays the same; the round icon lights up blue when the switch is on.
        val foreground = CARD_TEXT
        card.icon.setBackgroundResource(if (on) R.drawable.cc_icon_on else R.drawable.cc_icon_off)
        card.title.setTextColor(foreground)
        card.subtitle.setTextColor(CARD_SUBTEXT)
        val name = when (card.toggle) {
            SystemToggle.WIFI -> wifiName
            SystemToggle.BLUETOOTH -> bluetoothName
            else -> null
        }
        card.subtitle.text =
            if (on && name != null) name
            else context.getString(if (on) R.string.toggle_on else R.string.toggle_off)
        card.icon.setColorFilter(foreground)
        card.more.setColorFilter(foreground)
    }

    /** Windows 11 look for the panel's frame, slider cards and buttons. */
    private fun styleWindows(view: View) {
        view.setBackgroundResource(style.panel)
        val accent = style.accent
        for (id in listOf(R.id.panel_brightness, R.id.panel_volume)) {
            view.findViewById<SeekBar>(id).apply {
                progressTintList = android.content.res.ColorStateList.valueOf(accent)
                thumbTintList = android.content.res.ColorStateList.valueOf(accent)
            }
        }
        fun restyle(group: ViewGroup) {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is ViewGroup) restyle(child)
            }
        }
        val frame = view as ViewGroup
        for (i in 0 until frame.childCount) {
            val child = frame.getChildAt(i)
            if (child is LinearLayout && child.id != R.id.panel_cards) child.setBackgroundResource(style.card)
        }
        view.findViewById<View>(R.id.panel_battery).setBackgroundResource(style.card)
        listOf(R.id.panel_clipboard, R.id.panel_emoji, R.id.panel_snip, R.id.panel_screenshot, R.id.panel_settings, R.id.panel_lock, R.id.panel_power).forEach {
            view.findViewById<View>(it).setBackgroundResource(style.card)
        }
    }

    private fun systemInt(name: String, fallback: Int): Int {
        val id = Resources.getSystem().getIdentifier(name, "integer", "android")
        return if (id != 0) Resources.getSystem().getInteger(id) else fallback
    }

    private fun SeekBar.onUserChange(change: (Int) -> Unit) {
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) change(value)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    private companion object {
        const val TAG = "MackDex/ControlPanel"
        const val PANEL_WIDTH_DP = 350
        const val CARDS_PER_ROW = 2
        const val REFRESH_MS = 1_500L
        const val NAMES_REFRESH_MS = 4_000L
        const val REOPEN_GUARD_MS = 250L
        const val SCREENSHOT_DELAY_MS = 350L
        const val CARD_TEXT = 0xFFFFFFFF.toInt()
        const val CARD_SUBTEXT = 0xB3FFFFFF.toInt()
    }
}
