package io.github.mackdex.desktop

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.utils.Utils
import org.json.JSONArray
import org.json.JSONObject

/**
 * Widgets on the desktop, for every layout. Shows any Android widget the user has installed plus two
 * built-in ones (a clock and a calendar card). Long-press a widget to move, resize or remove it.
 */
class DesktopWidgets(private val activity: Activity, private val layer: FrameLayout) {
    private class Entry(var id: Int, var kind: String, var x: Int, var y: Int, var w: Int, var h: Int)

    private val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
    private val manager = AppWidgetManager.getInstance(activity)
    private val host = AppWidgetHost(activity, HOST_ID)
    private val entries = ArrayList<Entry>()
    private var pendingProvider: ComponentName? = null
    private var pendingEntry: Entry? = null

    private fun dp(v: Int) = Utils.dpToPx(activity, v)

    fun onStart() { try { host.startListening() } catch (_: Exception) {} }
    fun onStop() { try { host.stopListening() } catch (_: Exception) {} }

    fun load() {
        entries.clear()
        try {
            val a = JSONArray(prefs.getString(KEY, "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                // The older rectangular Network and SIM card is retired; the round network gauge replaces it.
                if (it.getString("kind") == WidgetCards.Kind.NETWORK.key) return@let
                entries.add(Entry(it.getInt("id"), it.getString("kind"), it.getInt("x"), it.getInt("y"), it.getInt("w"), it.getInt("h")))
            }
        } catch (_: Exception) {}
        render()
    }

    private fun save() {
        val a = JSONArray()
        entries.forEach { a.put(JSONObject().put("id", it.id).put("kind", it.kind).put("x", it.x).put("y", it.y).put("w", it.w).put("h", it.h)) }
        prefs.edit().putString(KEY, a.toString()).apply()
    }

    // Built on use so the accent follows the layout chosen now.
    private val cards: WidgetCards get() =
        WidgetCards(activity, ShellLayout.from(prefs).let { if (it == ShellLayout.BAR_DOCK) 0xFFFF453A.toInt() else WinStyle(it).accent })

    private fun render() {
        layer.removeAllViews()
        entries.toList().forEach { e ->
            val kind = WidgetCards.Kind.of(e.kind)
            // MackDex's own cards scale to whatever size the widget is given; other apps' widgets are told the size.
            val content: View? = if (kind != null) FitBox(activity, cards.create(kind, e.id), dp(kind.width), dp(kind.height)) else hostView(e)
            if (content == null) { entries.remove(e); return@forEach }
            layer.addView(Movable(activity, e, content), FrameLayout.LayoutParams(e.w, e.h).apply { leftMargin = e.x; topMargin = e.y })
        }
        save()
    }

    private fun hostView(e: Entry): View? {
        val info = manager.getAppWidgetInfo(e.id) ?: return null
        return host.createView(activity, e.id, info).apply {
            setAppWidget(e.id, info)
            updateAppWidgetSize(Bundle(), e.w, e.h, e.w, e.h)
        }
    }

    /** The widget gallery: a preview of every MackDex widget first, then the widgets other apps offer. */
    fun showPicker() {
        val dialogWidth = (activity.resources.displayMetrics.widthPixels * 0.62f).toInt().coerceAtMost(dp(760))
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        var dialog: AlertDialog? = null
        fun heading(text: String) = root.addView(TextView(activity).apply {
            this.text = text.uppercase(); setTextColor(0xFF9AA0A6.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(dp(4), dp(14), 0, dp(8))
        })
        heading("MackDex")
        val columns = 3
        val tile = (dialogWidth - dp(60) - dp(12) * (columns - 1)) / columns
        val grid = android.widget.GridLayout(activity).apply { columnCount = columns }
        WidgetCards.Kind.entries.filter { it != WidgetCards.Kind.NETWORK }.forEach { kind ->
            val natW = dp(kind.width); val natH = dp(kind.height)
            val scale = (tile.toFloat() / natW).coerceAtMost(1f)
            val shown = (natH * scale).toInt() + dp(12)
            val preview = FrameLayout(activity).apply {
                clipChildren = true; clipToPadding = false
                background = GradientDrawable().apply { setColor(0xFF3B3D42.toInt()); cornerRadius = dp(18).toFloat() }
            }
            // The card is drawn at its real size and shrunk to fit the tile.
            val live = FitBox(activity, cards.create(kind, 0), natW, natH)
            preview.addView(live, FrameLayout.LayoutParams((natW * scale).toInt(), (natH * scale).toInt()).apply { gravity = Gravity.CENTER })
            val choose = { dialog?.dismiss(); addBuiltIn(kind.key, natW, natH) }
            // A cover on top keeps the live preview from taking the tap itself.
            preview.addView(View(activity).apply { setOnClickListener { choose() } }, FrameLayout.LayoutParams(-1, -1))
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(12))
                addView(preview, LinearLayout.LayoutParams(tile, shown))
                addView(TextView(activity).apply {
                    text = activity.getString(kind.title); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(dp(2), dp(6), 0, 0)
                })
                setOnClickListener { choose() }
            }
            grid.addView(column, android.widget.GridLayout.LayoutParams().apply { width = tile; setMargins(0, 0, dp(12), 0) })
        }
        root.addView(grid)
        val providers = manager.installedProviders.sortedBy { it.loadLabel(activity.packageManager).toString().lowercase() }
        if (providers.isNotEmpty()) heading(activity.getString(R.string.widget_from_apps))
        providers.forEach { p ->
            val app = try { activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(p.provider.packageName, 0)).toString() } catch (_: Exception) { p.provider.packageName }
            root.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10))
                addView(TextView(activity).apply { text = p.loadLabel(activity.packageManager).toString(); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f) })
                addView(TextView(activity).apply { text = app; setTextColor(0xFF9AA0A6.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f) })
                setOnClickListener { dialog?.dismiss(); bind(p) }
            })
        }
        dialog = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.widget_add)
            .setView(ScrollView(activity).apply { addView(root) })
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.window?.setLayout(dialogWidth, (activity.resources.displayMetrics.heightPixels * 0.86f).toInt())
    }

    private fun nextBuiltInId() = (entries.minOfOrNull { it.id } ?: 0).coerceAtMost(0) - 1

    /** The first spot along the right edge, top to bottom then right to left, that nothing sits on. */
    private fun freeSpot(w: Int, h: Int): Pair<Int, Int> {
        val gap = dp(16)
        val width = layer.width.takeIf { it > 0 } ?: dp(1200)
        val height = layer.height.takeIf { it > 0 } ?: dp(700)
        var x = width - w - dp(24)
        while (x > 0) {
            var y = dp(56)
            while (y + h < height - dp(90)) {
                val clash = entries.any { it.x < x + w + gap && x < it.x + it.w + gap && it.y < y + h + gap && y < it.y + it.h + gap }
                if (!clash) return x to y
                y += dp(20)
            }
            x -= w + gap
        }
        return dp(24) to dp(60)
    }

    private fun addBuiltIn(kind: String, w: Int, h: Int) {
        val (px, py) = freeSpot(w, h)
        entries.add(Entry(nextBuiltInId(), kind, px, py, w, h))
        render()
    }

    private fun bind(p: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        val w = (p.minWidth.coerceAtLeast(dp(120))).coerceAtMost(dp(420))
        val h = (p.minHeight.coerceAtLeast(dp(100))).coerceAtMost(dp(420))
        val (px, py) = freeSpot(w, h)
        val e = Entry(id, "host", px, py, w, h)
        val allowed = manager.bindAppWidgetIdIfAllowed(id, p.provider)
        if (allowed) {
            afterBind(e, p)
        } else {
            pendingEntry = e; pendingProvider = p.provider
            activity.startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider), REQ_BIND)
        }
    }

    private fun afterBind(e: Entry, p: AppWidgetProviderInfo) {
        if (p.configure != null) {
            pendingEntry = e
            host.startAppWidgetConfigureActivityForResult(activity, e.id, 0, REQ_CONFIGURE, null)
        } else { entries.add(e); render() }
    }

    fun onActivityResult(request: Int, result: Int): Boolean {
        val e = pendingEntry
        when (request) {
            REQ_BIND -> {
                if (e == null) return true
                pendingEntry = null
                if (result == Activity.RESULT_OK) manager.getAppWidgetInfo(e.id)?.let { afterBind(e, it) }
                else host.deleteAppWidgetId(e.id)
                return true
            }
            REQ_CONFIGURE -> {
                pendingEntry = null
                if (e != null) {
                    if (result == Activity.RESULT_OK) { entries.add(e); render() } else host.deleteAppWidgetId(e.id)
                }
                return true
            }
        }
        return false
    }

    fun hasWidgets() = entries.isNotEmpty()

    fun removeAll() {
        entries.toList().forEach { if (it.kind == "host") host.deleteAppWidgetId(it.id) else cards.forget(it.id) }
        entries.clear(); render()
    }

    private fun remove(e: Entry) {
        if (e.kind == "host") host.deleteAppWidgetId(e.id) else cards.forget(e.id)
        entries.remove(e); render()
    }

    /** Wraps a widget: long-press opens a menu, and dragging after the long-press moves it. */
    private inner class Movable(context: Context, val entry: Entry, content: View) : FrameLayout(context) {
        private var downX = 0f; private var downY = 0f
        private var startLeft = 0; private var startTop = 0
        private var moving = false
        private var longPressed = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val longPress = Runnable {
            longPressed = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            animate().scaleX(1.03f).scaleY(1.03f).setDuration(120).start()
        }

        init {
            addView(content, LayoutParams(-1, -1))
            elevation = dp(6).toFloat()
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // A right-click with the mouse opens the menu at once.
                    if (e.buttonState and MotionEvent.BUTTON_SECONDARY != 0) { showMenu(this); return true }
                    downX = e.rawX; downY = e.rawY
                    val lp = layoutParams as LayoutParams
                    startLeft = lp.leftMargin; startTop = lp.topMargin
                    moving = false; longPressed = false
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!longPressed && (Math.abs(e.rawX - downX) > slop || Math.abs(e.rawY - downY) > slop)) removeCallbacks(longPress)
                    if (longPressed) return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPress)
                    // A long-press on a button or a list row must open the widget menu, not click it.
                    if (longPressed) return true
                }
            }
            return false
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (longPressed) {
                    val dx = (e.rawX - downX).toInt(); val dy = (e.rawY - downY).toInt()
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) moving = true
                    if (moving) {
                        val lp = layoutParams as LayoutParams
                        lp.leftMargin = (startLeft + dx).coerceIn(0, (layer.width - width).coerceAtLeast(0))
                        lp.topMargin = (startTop + dy).coerceIn(0, (layer.height - height).coerceAtLeast(0))
                        layoutParams = lp
                    }
                }
                MotionEvent.ACTION_UP -> if (longPressed) {
                    animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    if (moving) {
                        val lp = layoutParams as LayoutParams
                        entry.x = lp.leftMargin; entry.y = lp.topMargin; save()
                    } else showMenu(this)
                    longPressed = false
                }
                MotionEvent.ACTION_CANCEL -> { animate().scaleX(1f).scaleY(1f).start(); longPressed = false }
            }
            return true
        }
    }

    private fun showMenu(anchor: View) {
        val entry = entries.firstOrNull { layer.indexOfChild(anchor) == entries.indexOf(it) } ?: return
        PopupMenu(activity, anchor).apply {
            menu.add(0, 1, 0, R.string.widget_bigger)
            menu.add(0, 2, 1, R.string.widget_smaller)
            menu.add(0, 3, 2, R.string.widget_remove)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> { entry.w = (entry.w * 1.2f).toInt(); entry.h = (entry.h * 1.2f).toInt(); render() }
                    2 -> { entry.w = (entry.w / 1.2f).toInt().coerceAtLeast(dp(90)); entry.h = (entry.h / 1.2f).toInt().coerceAtLeast(dp(70)); render() }
                    3 -> remove(entry)
                }
                true
            }
            show()
        }
    }

    companion object {
        const val REQ_BIND = 4101
        const val REQ_CONFIGURE = 4102
        private const val HOST_ID = 1024
        private const val KEY = "desktop_widgets"
    }
}
