package io.github.mackdex.dialogs

import android.content.Context
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.services.CustomShortcuts
import io.github.mackdex.services.CustomShortcuts.Act
import io.github.mackdex.services.CustomShortcuts.Binding

/** Lists the jobs that can have a shortcut and lets each be recorded again or put back to its built-in key. */
object ShortcutsDialog {

    fun show(context: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val custom = CustomShortcuts.load(prefs)
        val acts = Act.values().toList()
        fun current(act: Act): String =
            custom[act]?.toString()
                ?: CustomShortcuts.defaultText(act).let { if (it.isEmpty()) context.getString(R.string.shortcut_not_set) else "$it (${context.getString(R.string.shortcut_default_suffix)})" }
        val adapter = object : ArrayAdapter<Act>(context, android.R.layout.simple_list_item_2, android.R.id.text1, acts) {
            override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View {
                val v = super.getView(position, convertView, parent)
                val act = acts[position]
                v.findViewById<TextView>(android.R.id.text1).setText(act.title)
                v.findViewById<TextView>(android.R.id.text2).text = current(act)
                return v
            }
        }
        val list = android.widget.ListView(context)
        list.addHeaderView(TextView(context).apply {
            setText(R.string.custom_shortcuts_note)
            val pad = (16 * context.resources.displayMetrics.density).toInt()
            setPadding(pad * 3 / 2, pad / 2, pad * 3 / 2, pad)
        }, null, false)
        list.adapter = adapter
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.custom_shortcuts_title)
            .setView(list)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        list.setOnItemClickListener { _, _, position, _ ->
            if (position == 0) return@setOnItemClickListener
            dialog.setOnDismissListener(null)
            dialog.dismiss()
            record(context, acts[position - 1])
        }
    }

    private fun record(context: Context, act: Act) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        var captured: Binding? = null
        val dialog = AlertDialog.Builder(context)
            .setTitle(act.title)
            .setMessage(R.string.shortcut_press_keys)
            .setPositiveButton(R.string.shortcut_save, null)
            .setNeutralButton(R.string.shortcut_reset) { _, _ -> CustomShortcuts.save(prefs, act, null) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnKeyListener { d, _, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener event.keyCode != KeyEvent.KEYCODE_BACK
            if (event.keyCode == KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            val binding = CustomShortcuts.bindingOf(event) ?: return@setOnKeyListener true
            captured = binding
            val clash = CustomShortcuts.load(prefs).entries.firstOrNull { it.value == binding && it.key != act }?.key
            var text = "$binding"
            if (clash != null) text += "\n" + context.getString(R.string.shortcut_taken, context.getString(clash.title))
            (d as AlertDialog).setMessage(text)
            true
        }
        dialog.setOnShowListener {
            CustomShortcuts.recording = true
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                captured?.let { b -> CustomShortcuts.save(prefs, act, b) }
                dialog.dismiss()
            }
        }
        dialog.setOnDismissListener { CustomShortcuts.recording = false; show(context) }
        dialog.show()
    }
}
