package io.github.mackdex.services

import android.content.SharedPreferences
import android.view.KeyEvent
import androidx.annotation.StringRes
import io.github.mackdex.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * The shortcuts a person can record for themselves. Each job in [Act] has a built-in Ctrl+Alt+letter
 * shortcut (which works where the system keeps the Win/Cmd key for itself); one recorded here replaces it.
 */
object CustomShortcuts {

    const val PREF = "custom_shortcuts"

    /** The jobs that can have a shortcut, with the Ctrl+Alt key each has by default. */
    enum class Act(val id: String, @StringRes val title: Int, val defaultKey: Int?) {
        DESKTOP("desktop", R.string.sc_desktop, KeyEvent.KEYCODE_D),
        FILES("files", R.string.sc_files, KeyEvent.KEYCODE_E),
        LOCK("lock", R.string.sc_lock, KeyEvent.KEYCODE_L),
        MENU("menu", R.string.sc_menu, KeyEvent.KEYCODE_S),
        CONTROL("control", R.string.sc_control, KeyEvent.KEYCODE_A),
        NOTIFICATIONS("notifications", R.string.sc_notifications, KeyEvent.KEYCODE_N),
        CLIPBOARD("clipboard", R.string.sc_clipboard, KeyEvent.KEYCODE_V),
        EMOJI("emoji", R.string.sc_emoji, KeyEvent.KEYCODE_PERIOD),
        ASSISTANT("assistant", R.string.sc_assistant, KeyEvent.KEYCODE_C),
        SETTINGS("settings", R.string.sc_settings, KeyEvent.KEYCODE_I),
        MINIMIZE("minimize", R.string.sc_minimize, KeyEvent.KEYCODE_H),
        CLOSE("close", R.string.sc_close, KeyEvent.KEYCODE_Q),
        TILE_LEFT("tile_left", R.string.sc_tile_left, KeyEvent.KEYCODE_DPAD_LEFT),
        TILE_RIGHT("tile_right", R.string.sc_tile_right, KeyEvent.KEYCODE_DPAD_RIGHT),
        MAXIMIZE("maximize", R.string.sc_maximize, KeyEvent.KEYCODE_DPAD_UP),
        SNIP("snip", R.string.sc_snip, null),
        SCREENSHOT("screenshot", R.string.sc_screenshot, null),
        TERMINAL("terminal", R.string.sc_terminal, null),
        OVERVIEW("overview", R.string.sc_overview, null);

        companion object {
            /** Keys of the built-in Ctrl+Alt shortcuts, and the job each one does. */
            val byAlias: Map<Int, Act> = mapOf(
                KeyEvent.KEYCODE_D to DESKTOP, KeyEvent.KEYCODE_E to FILES, KeyEvent.KEYCODE_L to LOCK,
                KeyEvent.KEYCODE_S to MENU, KeyEvent.KEYCODE_V to CLIPBOARD, KeyEvent.KEYCODE_A to CONTROL,
                KeyEvent.KEYCODE_C to ASSISTANT, KeyEvent.KEYCODE_N to NOTIFICATIONS, KeyEvent.KEYCODE_I to SETTINGS,
                KeyEvent.KEYCODE_COMMA to SETTINGS, KeyEvent.KEYCODE_PERIOD to EMOJI, KeyEvent.KEYCODE_H to MINIMIZE,
                KeyEvent.KEYCODE_M to MINIMIZE, KeyEvent.KEYCODE_DPAD_DOWN to MINIMIZE, KeyEvent.KEYCODE_Q to CLOSE,
                KeyEvent.KEYCODE_W to CLOSE, KeyEvent.KEYCODE_DPAD_LEFT to TILE_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT to TILE_RIGHT, KeyEvent.KEYCODE_DPAD_UP to MAXIMIZE
            )
            fun fromId(id: String) = values().firstOrNull { it.id == id }
        }
    }

    /** A recorded shortcut: a key and the modifiers held with it. */
    data class Binding(val key: Int, val mask: Int) {
        override fun toString(): String {
            val parts = ArrayList<String>()
            if (mask and CTRL != 0) parts += "Ctrl"
            if (mask and ALT != 0) parts += "Alt"
            if (mask and SHIFT != 0) parts += "Shift"
            if (mask and META != 0) parts += "Win"
            parts += when (key) {
                KeyEvent.KEYCODE_CTRL_LEFT -> "Left Ctrl"
                KeyEvent.KEYCODE_CTRL_RIGHT -> "Right Ctrl"
                KeyEvent.KEYCODE_ALT_LEFT -> "Left Alt"
                KeyEvent.KEYCODE_ALT_RIGHT -> "Right Alt"
                KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> "Win"
                KeyEvent.KEYCODE_SHIFT_LEFT -> "Left Shift"
                KeyEvent.KEYCODE_SHIFT_RIGHT -> "Right Shift"
                KeyEvent.KEYCODE_PERIOD -> "."
                KeyEvent.KEYCODE_COMMA -> ","
                KeyEvent.KEYCODE_DPAD_LEFT -> "Left"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "Right"
                KeyEvent.KEYCODE_DPAD_UP -> "Up"
                KeyEvent.KEYCODE_DPAD_DOWN -> "Down"
                KeyEvent.KEYCODE_SLASH -> "/"
                KeyEvent.KEYCODE_LEFT_BRACKET -> "["
                KeyEvent.KEYCODE_RIGHT_BRACKET -> "]"
                else -> KeyEvent.keyCodeToString(key).removePrefix("KEYCODE_").replace('_', ' ').lowercase()
                    .replaceFirstChar { it.uppercase() }
            }
            return parts.joinToString("+")
        }
    }

    const val CTRL = 1
    const val ALT = 2
    const val SHIFT = 4
    const val META = 8

    /** True while the recording window is open, so a shortcut being recorded is not also carried out. */
    @Volatile var recording = false

    fun isModifier(key: Int) = key == KeyEvent.KEYCODE_CTRL_LEFT || key == KeyEvent.KEYCODE_CTRL_RIGHT ||
        key == KeyEvent.KEYCODE_ALT_LEFT || key == KeyEvent.KEYCODE_ALT_RIGHT ||
        key == KeyEvent.KEYCODE_META_LEFT || key == KeyEvent.KEYCODE_META_RIGHT ||
        key == KeyEvent.KEYCODE_SHIFT_LEFT || key == KeyEvent.KEYCODE_SHIFT_RIGHT

    /** The shortcut [event] is, or null for a bare modifier or a plain letter (typing must not be taken over). */
    fun bindingOf(event: KeyEvent): Binding? {
        if (isModifier(event.keyCode)) return null
        val mask = (if (event.isCtrlPressed) CTRL else 0) or (if (event.isAltPressed) ALT else 0) or
            (if (event.isShiftPressed) SHIFT else 0) or (if (event.isMetaPressed) META else 0)
        val functionKey = event.keyCode in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12
        if (mask == 0 && !functionKey) return null
        if (mask == SHIFT) return null
        return Binding(event.keyCode, mask)
    }

    /** A shortcut the person made: what it does ("act:lock", "layout:shelf", "layout:next", "app:com.pkg") and its keys. */
    data class Entry(val action: String, val binding: Binding)

    private var cachedRaw: String? = null
    private var cached: List<Entry> = emptyList()

    fun load(prefs: SharedPreferences): List<Entry> {
        val raw = prefs.getString(PREF, "").orEmpty()
        if (raw == cachedRaw) return cached
        val list = ArrayList<Entry>()
        try {
            val arr = JSONArray(raw.ifEmpty { "[]" })
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += Entry(o.getString("a"), Binding(o.getInt("k"), o.getInt("m")))
            }
        } catch (_: Exception) { list.clear() }
        cachedRaw = raw; cached = list
        return list
    }

    fun saveAll(prefs: SharedPreferences, list: List<Entry>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("a", it.action).put("k", it.binding.key).put("m", it.binding.mask)) }
        prefs.edit().putString(PREF, arr.toString()).apply()
    }

    // ---- The built-in shortcuts listed in Keyboard settings: each can be given other keys.

    private fun overrideKey(pref: String) = "shortcut_keys_$pref"

    /** The keys chosen for the built-in shortcut [pref], or null for its own keys. */
    fun override(prefs: SharedPreferences, pref: String): Binding? =
        prefs.getString(overrideKey(pref), null)?.split(":")?.let { runCatching { Binding(it[0].toInt(), it[1].toInt()) }.getOrNull() }

    fun setOverride(prefs: SharedPreferences, pref: String, binding: Binding?) {
        prefs.edit().apply { if (binding == null) remove(overrideKey(pref)) else putString(overrideKey(pref), "${binding.key}:${binding.mask}") }.apply()
    }

    /** What a key press is for matching: modifiers keep mask 0, other keys carry the modifiers held. */
    fun pressOf(event: KeyEvent): Binding {
        if (isModifier(event.keyCode)) return Binding(event.keyCode, 0)
        val mask = (if (event.isCtrlPressed) CTRL else 0) or (if (event.isAltPressed) ALT else 0) or
            (if (event.isShiftPressed) SHIFT else 0) or (if (event.isMetaPressed) META else 0)
        return Binding(event.keyCode, mask)
    }

    fun defaultText(act: Act): String =
        act.defaultKey?.let { Binding(it, CTRL or ALT).toString() } ?: ""
}
