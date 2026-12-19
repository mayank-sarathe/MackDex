package io.github.mackdex.spotlight

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.models.App
import io.github.mackdex.utils.Utils
import java.util.Locale

/**
 * Spotlight: one search field for applications, System Settings, quick sums and the web.
 * Return opens the highlighted result, the arrow keys move the highlight, Escape closes.
 */
class Spotlight(
    private val context: Context,
    private val windowManager: WindowManager,
    private val apps: () -> List<App>,
    private val launch: (App) -> Unit,
    private val open: (Intent) -> Unit
) {
    private class Row(
        val title: String,
        val subtitle: String?,
        val kind: String,
        val icon: Drawable?,
        val action: () -> Unit
    )

    private var root: View? = null
    private var field: EditText? = null
    private var list: RecyclerView? = null
    private var divider: View? = null
    private var rows: List<Row> = emptyList()
    private var selected = 0
    private val adapter = ResultAdapter()

    val isShowing get() = root != null

    fun toggle() = if (isShowing) hide() else show()

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    fun show() {
        if (isShowing) return
        val themed = ContextThemeWrapper(context, R.style.AppTheme_Dock)
        val view = LayoutInflater.from(themed).inflate(R.layout.spotlight, null)
        val card = view.findViewById<View>(R.id.spotlight_card)
        val screenWidth = context.resources.displayMetrics.widthPixels
        card.layoutParams = (card.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
            width = minOf(Utils.dpToPx(context, 640), (screenWidth * 0.9f).toInt())
        }
        val edit = view.findViewById<EditText>(R.id.spotlight_et)
        val results = view.findViewById<RecyclerView>(R.id.spotlight_results)
        results.layoutManager = LinearLayoutManager(context)
        results.adapter = adapter
        divider = view.findViewById(R.id.spotlight_divider)
        field = edit
        list = results
        // Tapping the dimmed screen around the card closes it.
        view.setOnClickListener { hide() }
        edit.addTextChangedListener { search(it?.toString().orEmpty()) }
        edit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) { runSelected(); true } else false
        }
        edit.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { move(1); true }
                KeyEvent.KEYCODE_DPAD_UP -> { move(-1); true }
                KeyEvent.KEYCODE_ENTER -> { runSelected(); true }
                KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK -> { hide(); true }
                else -> false
            }
        }

        val params = Utils.makeWindowParams(-1, -1, context)
        params.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        params.gravity = Gravity.TOP or Gravity.START
        windowManager.addView(view, params)
        root = view
        edit.requestFocus()
        edit.post {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun hide() {
        val view = root ?: return
        root = null
        field = null
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun move(by: Int) {
        if (rows.isEmpty()) return
        val old = selected
        selected = (selected + by).coerceIn(0, rows.size - 1)
        adapter.notifyItemChanged(old)
        adapter.notifyItemChanged(selected)
        list?.scrollToPosition(selected)
    }

    private fun runSelected() {
        val row = rows.getOrNull(selected) ?: return
        hide()
        row.action()
    }

    private fun search(query: String) {
        rows = if (query.isBlank()) emptyList() else buildResults(query.trim())
        selected = 0
        adapter.notifyDataSetChanged()
        val any = rows.isNotEmpty()
        list?.isVisible = any
        divider?.isVisible = any
    }

    private fun buildResults(query: String): List<Row> {
        val out = ArrayList<Row>()
        val lower = query.lowercase(Locale.getDefault())

        Calculator.evaluate(query)?.let { value ->
            out += Row(value, query, context.getString(R.string.spotlight_kind_calc), null) {
                val clip = ClipData.newPlainText("result", value)
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
                Toast.makeText(context, context.getString(R.string.spotlight_copied, value), Toast.LENGTH_SHORT).show()
            }
        }

        val matches = apps().filter { it.name.lowercase(Locale.getDefault()).contains(lower) }
            .sortedWith(compareBy({ !it.name.lowercase(Locale.getDefault()).startsWith(lower) }, { it.name.lowercase(Locale.getDefault()) }))
            .take(6)
        for (app in matches)
            out += Row(app.name, null, context.getString(R.string.spotlight_kind_app), app.icon) { launch(app) }

        val settingIcon = ContextCompat.getDrawable(context, R.drawable.ic_settings)
        for ((name, action) in SETTINGS)
            if (name.lowercase(Locale.US).contains(lower))
                out += Row(name, null, context.getString(R.string.spotlight_kind_settings), settingIcon) {
                    open(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }

        out += Row(
            context.getString(R.string.spotlight_web, query), null,
            context.getString(R.string.spotlight_kind_web), ContextCompat.getDrawable(context, R.drawable.ic_search)
        ) {
            open(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return out
    }

    private inner class ResultAdapter : RecyclerView.Adapter<ResultAdapter.Holder>() {
        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.sp_icon)
            val title: TextView = view.findViewById(R.id.sp_title)
            val subtitle: TextView = view.findViewById(R.id.sp_subtitle)
            val kind: TextView = view.findViewById(R.id.sp_kind)
        }

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
            LayoutInflater.from(parent.context).inflate(R.layout.spotlight_row, parent, false)
        )

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = rows[position]
            holder.title.text = row.title
            holder.subtitle.isVisible = row.subtitle != null
            holder.subtitle.text = row.subtitle
            holder.kind.text = row.kind
            holder.icon.setImageDrawable(row.icon)
            holder.icon.isVisible = row.icon != null
            holder.itemView.setBackgroundResource(
                if (position == selected) R.drawable.spotlight_row_selected else 0
            )
            holder.itemView.setOnClickListener {
                selected = holder.adapterPosition
                runSelected()
            }
        }
    }

    private companion object {
        val SETTINGS = listOf(
            "Wi-Fi" to Settings.ACTION_WIFI_SETTINGS,
            "Bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
            "Network" to Settings.ACTION_WIRELESS_SETTINGS,
            "Airplane mode" to Settings.ACTION_AIRPLANE_MODE_SETTINGS,
            "Display" to Settings.ACTION_DISPLAY_SETTINGS,
            "Sound" to Settings.ACTION_SOUND_SETTINGS,
            "Battery" to Intent.ACTION_POWER_USAGE_SUMMARY,
            "Apps" to Settings.ACTION_APPLICATION_SETTINGS,
            "Storage" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
            "Date & Time" to Settings.ACTION_DATE_SETTINGS,
            "Language & Region" to Settings.ACTION_LOCALE_SETTINGS,
            "Keyboard" to Settings.ACTION_INPUT_METHOD_SETTINGS,
            "Accessibility" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
            "Location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            "Privacy" to Settings.ACTION_PRIVACY_SETTINGS,
            "Developer options" to Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
            "System Settings" to Settings.ACTION_SETTINGS
        )
    }
}
