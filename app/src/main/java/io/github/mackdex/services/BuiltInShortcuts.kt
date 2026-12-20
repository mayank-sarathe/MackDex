package io.github.mackdex.services

import android.content.SharedPreferences
import android.view.KeyEvent
import io.github.mackdex.services.CustomShortcuts.Binding
import io.github.mackdex.services.CustomShortcuts.ALT
import io.github.mackdex.services.CustomShortcuts.SHIFT

/**
 * The shortcuts listed in Keyboard settings. Each has its own keys and an on/off switch, and the keys can be
 * changed there. [single] ones are one key on its own (F10, Menu, Right Ctrl); the others are a key with modifiers.
 */
object BuiltInShortcuts {

    class Item(val pref: String, val single: Boolean, val defaults: List<Binding>, val defaultOn: Boolean = true)

    private fun alt(key: Int, extra: Int = 0) = Binding(key, ALT or extra)

    val items = listOf(
        Item("enable_open_menu", true, listOf(Binding(KeyEvent.KEYCODE_META_LEFT, 0), Binding(KeyEvent.KEYCODE_HOME, 0))),
        Item("enable_lock_desktop", false, listOf(alt(KeyEvent.KEYCODE_L))),
        Item("enable_open_settings", false, listOf(alt(KeyEvent.KEYCODE_P))),
        Item("enable_toggle_pin", false, listOf(alt(KeyEvent.KEYCODE_W))),
        Item("enable_expand_notifications", false, listOf(alt(KeyEvent.KEYCODE_Q))),
        Item("enable_f10", true, listOf(Binding(KeyEvent.KEYCODE_F10, 0))),
        Item("enable_open_music", false, listOf(alt(KeyEvent.KEYCODE_M))),
        Item("enable_open_browser", false, listOf(alt(KeyEvent.KEYCODE_B))),
        Item("enable_open_assist", false, listOf(alt(KeyEvent.KEYCODE_A))),
        Item("enable_open_terminal", false, listOf(alt(KeyEvent.KEYCODE_T)), defaultOn = false),
        Item("enable_open_rec", false, listOf(alt(KeyEvent.KEYCODE_R))),
        Item("enable_new_instance", false, listOf(alt(KeyEvent.KEYCODE_N, SHIFT))),
        Item("enable_menu_recents", true, listOf(Binding(KeyEvent.KEYCODE_MENU, 0)), defaultOn = false),
        Item("enable_ctrl_back", true, listOf(Binding(KeyEvent.KEYCODE_CTRL_RIGHT, 0)))
    )

    fun find(pref: String) = items.firstOrNull { it.pref == pref }

    /** The keys in use for [item]: the ones the person chose, or its own. */
    fun keys(prefs: SharedPreferences, item: Item): List<Binding> =
        CustomShortcuts.override(prefs, item.pref)?.let { listOf(it) } ?: item.defaults

    fun describe(prefs: SharedPreferences, item: Item) = keys(prefs, item).joinToString(" or ")
}
