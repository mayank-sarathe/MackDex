package io.github.mackdex.dialogs

import android.content.Context
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.services.BuiltInShortcuts
import io.github.mackdex.services.CustomShortcuts
import io.github.mackdex.services.CustomShortcuts.Act
import io.github.mackdex.services.CustomShortcuts.Binding
import io.github.mackdex.services.CustomShortcuts.Entry
import io.github.mackdex.utils.AppUtils

/** Keyboard settings: recording keys for the built-in shortcuts, and making shortcuts of your own. */
object ShortcutsDialog {

    // ---- A built-in shortcut: choose other keys for it.

    fun editBuiltIn(context: Context, item: BuiltInShortcuts.Item, changed: () -> Unit) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val title = context.packageManager.let { _ ->
            context.resources.getIdentifier(item.pref + "_title", "string", context.packageName).takeIf { it != 0 }
                ?: context.resources.getIdentifier(item.pref, "string", context.packageName)
        }
        record(
            context, if (title != 0) context.getString(title) else item.pref, item.single,
            context.getString(R.string.shortcut_current, BuiltInShortcuts.describe(prefs, item)),
            onSave = { CustomShortcuts.setOverride(prefs, item.pref, it); changed() },
            onReset = { CustomShortcuts.setOverride(prefs, item.pref, null); changed() },
            onDelete = null, onDone = null
        )
    }

    // ---- Shortcuts made from scratch.

    fun showCustom(context: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val entries = CustomShortcuts.load(prefs)
        val list = ListView(context)
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        list.addHeaderView(TextView(context).apply {
            setText(if (entries.isEmpty()) R.string.shortcut_none_yet else R.string.custom_shortcuts_note)
            setPadding(pad * 3 / 2, pad / 2, pad * 3 / 2, pad)
        }, null, false)
        val rows = entries.map { actionLabel(context, it.action) to it.binding.toString() } +
            listOf(context.getString(R.string.shortcut_add) to "")
        list.adapter = object : ArrayAdapter<Pair<String, String>>(context, android.R.layout.simple_list_item_2, android.R.id.text1, rows) {
            override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View {
                val v = super.getView(position, convertView, parent)
                v.findViewById<TextView>(android.R.id.text1).text = rows[position].first
                v.findViewById<TextView>(android.R.id.text2).text = rows[position].second
                v.findViewById<TextView>(android.R.id.text2).visibility = if (rows[position].second.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                return v
            }
        }
        val dialog = AlertDialog.Builder(context).setTitle(R.string.custom_shortcuts_title).setView(list)
            .setPositiveButton(android.R.string.ok, null).show()
        list.setOnItemClickListener { _, _, position, _ ->
            if (position == 0) return@setOnItemClickListener
            dialog.dismiss()
            val index = position - 1
            if (index == entries.size) chooseJob(context) else editEntry(context, entries, index)
        }
    }

    private fun editEntry(context: Context, entries: List<Entry>, index: Int) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val entry = entries[index]
        record(
            context, actionLabel(context, entry.action), false, context.getString(R.string.shortcut_current, entry.binding.toString()),
            onSave = { b -> CustomShortcuts.saveAll(prefs, entries.toMutableList().also { it[index] = Entry(entry.action, b) }) },
            onReset = null,
            onDelete = { CustomShortcuts.saveAll(prefs, entries.toMutableList().also { it.removeAt(index) }) },
            onDone = { showCustom(context) }
        )
    }

    private fun chooseJob(context: Context) {
        val jobs = ArrayList<Pair<String, String>>()
        jobs += context.getString(R.string.sc_layout_macos) to "layout:${ShellLayout.BAR_DOCK.id}"
        jobs += context.getString(R.string.sc_layout_win11) to "layout:${ShellLayout.CENTERED.id}"
        jobs += context.getString(R.string.sc_layout_win10) to "layout:${ShellLayout.CLASSIC.id}"
        jobs += context.getString(R.string.sc_layout_chromeos) to "layout:${ShellLayout.SHELF.id}"
        jobs += context.getString(R.string.sc_layout_next) to "layout:next"
        jobs += context.getString(R.string.sc_open_app) to "app:"
        Act.values().forEach { jobs += context.getString(it.title) to "act:${it.id}" }
        AlertDialog.Builder(context).setTitle(R.string.shortcut_choose_job)
            .setItems(jobs.map { it.first }.toTypedArray()) { _, which ->
                val action = jobs[which].second
                if (action == "app:") chooseApp(context) else recordNew(context, action)
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> showCustom(context) }
            .setOnCancelListener { showCustom(context) }
            .show()
    }

    private fun chooseApp(context: Context) {
        val apps = AppUtils.getInstalledApps(context).sortedBy { it.name.lowercase() }
        AlertDialog.Builder(context).setTitle(R.string.shortcut_choose_app)
            .setItems(apps.map { it.name }.toTypedArray()) { _, which -> recordNew(context, "app:${apps[which].packageName}") }
            .setNegativeButton(android.R.string.cancel) { _, _ -> showCustom(context) }
            .setOnCancelListener { showCustom(context) }
            .show()
    }

    private fun recordNew(context: Context, action: String) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        record(
            context, actionLabel(context, action), false, null,
            onSave = { b -> CustomShortcuts.saveAll(prefs, CustomShortcuts.load(prefs).filterNot { it.binding == b } + Entry(action, b)) },
            onReset = null, onDelete = null, onDone = { showCustom(context) }
        )
    }

    private fun actionLabel(context: Context, action: String): String = when {
        action == "layout:next" -> context.getString(R.string.sc_layout_next)
        action == "layout:${ShellLayout.BAR_DOCK.id}" -> context.getString(R.string.sc_layout_macos)
        action == "layout:${ShellLayout.CENTERED.id}" -> context.getString(R.string.sc_layout_win11)
        action == "layout:${ShellLayout.CLASSIC.id}" -> context.getString(R.string.sc_layout_win10)
        action == "layout:${ShellLayout.SHELF.id}" -> context.getString(R.string.sc_layout_chromeos)
        action.startsWith("app:") -> {
            val pkg = action.removePrefix("app:")
            val name = try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
            context.getString(R.string.sc_open_app_named, name)
        }
        else -> Act.fromId(action.removePrefix("act:"))?.let { context.getString(it.title) } ?: action
    }

    // ---- The recording window.

    private fun record(
        context: Context, title: String, single: Boolean, current: String?,
        onSave: (Binding) -> Unit, onReset: (() -> Unit)?, onDelete: (() -> Unit)?, onDone: (() -> Unit)?
    ) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        var captured: Binding? = null
        val intro = context.getString(if (single) R.string.shortcut_press_single else R.string.shortcut_press_keys)
        val builder = AlertDialog.Builder(context).setTitle(title)
            .setMessage(if (current != null) "$current\n\n$intro" else intro)
            .setPositiveButton(R.string.shortcut_save, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (onReset != null) builder.setNeutralButton(R.string.shortcut_reset) { _, _ -> onReset() }
        if (onDelete != null) builder.setNeutralButton(R.string.shortcut_delete) { _, _ -> onDelete() }
        val dialog = builder.create()
        dialog.setOnKeyListener { d, _, event ->
            if (event.keyCode == KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener true
            val binding = if (single) singleKey(event) else CustomShortcuts.bindingOf(event)
            if (binding == null) return@setOnKeyListener true
            captured = binding
            var text = "$binding"
            val taken = takenBy(context, prefs, binding)
            if (taken != null) text += "\n" + context.getString(R.string.shortcut_taken, taken)
            (d as AlertDialog).setMessage(text)
            true
        }
        dialog.setOnShowListener {
            CustomShortcuts.recording = true
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                captured?.let(onSave)
                dialog.dismiss()
            }
        }
        dialog.setOnDismissListener { CustomShortcuts.recording = false; onDone?.invoke() }
        dialog.show()
    }

    /** A key to use on its own: not one that types a character. */
    private fun singleKey(event: KeyEvent): Binding? {
        if (KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).isPrintingKey(event.keyCode)) return null
        if (event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_SPACE || event.keyCode == KeyEvent.KEYCODE_DEL) return null
        return Binding(event.keyCode, 0)
    }

    /** What already uses [binding], to warn before it is given to another job. */
    private fun takenBy(context: Context, prefs: android.content.SharedPreferences, binding: Binding): String? {
        CustomShortcuts.load(prefs).firstOrNull { it.binding == binding }?.let { return actionLabel(context, it.action) }
        BuiltInShortcuts.items.firstOrNull { item -> BuiltInShortcuts.keys(prefs, item).any { it == binding } }?.let { item ->
            val id = context.resources.getIdentifier(item.pref + "_title", "string", context.packageName)
            if (id != 0) return context.getString(id)
        }
        return null
    }
}
