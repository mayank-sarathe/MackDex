package io.github.mackdex.desktop

import android.annotation.SuppressLint
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.adapters.AppAdapter
import io.github.mackdex.models.App
import io.github.mackdex.utils.Utils
import java.util.Locale

/**
 * The ChromeOS launcher: a rounded bubble rising from the shelf's corner, a search pill on top,
 * "Continue where you left off" with the recently used apps, and the grid of every app below.
 * Typing filters the grid; Enter opens the first match; the arrows move through it; Esc closes.
 */
class ChromeLauncher(
    private val context: Context,
    private val windowManager: WindowManager,
    private val listener: AppAdapter.OnAppClickListener,
    private val callbacks: StartMenu.Callbacks
) {
    private var root: LinearLayout? = null
    private var apps: List<App> = emptyList()
    private lateinit var search: EditText
    private lateinit var body: FrameLayout
    private var shown: List<App> = emptyList()
    private var selected = -1
    private var gridAdapter: GridAdapter? = null
    private val columns = 5

    val isShowing get() = root != null

    fun setApps(list: List<App>) {
        apps = list.sortedBy { it.name.lowercase(Locale.getDefault()) }
        if (isShowing) render()
    }

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    @SuppressLint("ClickableViewAccessibility")
    fun show(shelfHeight: Int, screenWidth: Int, screenHeight: Int) {
        if (isShowing) return
        val width = dp(560).coerceAtMost(screenWidth - dp(24))
        val height = dp(640).coerceAtMost(screenHeight - shelfHeight - dp(24))
        val params = Utils.makeWindowParams(width, height, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = Gravity.BOTTOM or Gravity.START
        params.x = dp(8)
        params.y = shelfHeight + dp(8)
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING

        val bubble = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xF2303134.toInt()); cornerRadius = dp(28).toFloat() }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            elevation = dp(10).toFloat()
        }
        search = EditText(context).apply {
            hint = context.getString(R.string.chrome_search_hint)
            setHintTextColor(0xFFBDC1C6.toInt()); setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(48), 0, dp(16), 0)
            background = GradientDrawable().apply { setColor(0xFF45474B.toInt()); cornerRadius = dp(24).toFloat() }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = render()
            })
            setOnEditorActionListener { _, _, _ ->
                (shown.getOrNull(selected) ?: shown.firstOrNull())?.let { listener.onAppClicked(it, this) }
                true
            }
            setOnKeyListener { _, code, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener code == KeyEvent.KEYCODE_ESCAPE
                when (code) {
                    KeyEvent.KEYCODE_ESCAPE -> { callbacks.dismiss(); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { move(columns); true }
                    KeyEvent.KEYCODE_DPAD_UP -> { move(-columns); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (selected >= 0) { move(1); true } else false
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (selected >= 0) { move(-1); true } else false
                    else -> false
                }
            }
        }
        val pill = FrameLayout(context).apply {
            addView(search, FrameLayout.LayoutParams(-1, dp(48)))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_search); setColorFilter(0xFFBDC1C6.toInt())
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(16) })
        }
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(pill, LinearLayout.LayoutParams(0, -2, 1f))
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val photo = prefs.getString("user_icon_uri", "default")?.takeIf { it != "default" }
            ?.let { Utils.getCircularBitmap(Utils.getBitmapFromUri(context, android.net.Uri.parse(it))) }
        top.addView(ImageView(context).apply {
            if (photo != null) setImageBitmap(photo) else { setImageResource(R.drawable.ic_user); setColorFilter(Color.WHITE); setPadding(dp(8), dp(8), dp(8), dp(8)) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0xFF4A4C50.toInt()) }
            contentDescription = prefs.getString("user_name", "").orEmpty().ifEmpty { context.getString(R.string.user) }
            setOnClickListener { callbacks.account() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(12) })
        bubble.addView(top, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(20), dp(20), dp(20), dp(8)) })
        body = FrameLayout(context)
        bubble.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        bubble.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) callbacks.dismiss(); false }
        bubble.alpha = 0f
        bubble.translationY = dp(40).toFloat()
        bubble.pivotX = 0f
        windowManager.addView(bubble, params)
        bubble.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        root = bubble
        render()
        search.requestFocus()
    }

    fun hide() {
        val bubble = root ?: return
        root = null
        try { windowManager.removeView(bubble) } catch (_: IllegalArgumentException) {}
    }

    private fun move(delta: Int) {
        if (shown.isEmpty()) return
        selected = if (selected < 0) 0 else (selected + delta).coerceIn(0, shown.size - 1)
        gridAdapter?.notifyDataSetChanged()
    }

    private fun render() {
        if (root == null) return
        body.removeAllViews()
        selected = -1
        val query = search.text.toString().trim().lowercase(Locale.getDefault())
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (query.isEmpty()) {
            val recent = recentApps()
            if (recent.isNotEmpty()) {
                column.addView(heading(context.getString(R.string.chrome_continue)))
                val row = LinearLayout(context).apply { setPadding(dp(20), 0, dp(20), dp(4)) }
                recent.forEach { app ->
                    row.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                        isClickable = true
                        background = GradientDrawable().apply { setColor(0xFF3C3E42.toInt()); cornerRadius = dp(18).toFloat() }
                        setPadding(dp(6), dp(12), dp(6), dp(10))
                        addView(ImageView(context).apply { setImageDrawable(app.icon) }, LinearLayout.LayoutParams(dp(40), dp(40)))
                        addView(TextView(context).apply {
                            text = app.name; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
                        })
                        setOnClickListener { listener.onAppClicked(app, it) }
                        setOnLongClickListener { listener.onAppLongClicked(app, it); true }
                    }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
                }
                repeat(4 - recent.size.coerceAtMost(4)) { row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
                column.addView(row)
            }
            column.addView(heading(context.getString(R.string.chrome_all_apps)))
            shown = apps
        } else {
            shown = apps.filter { it.name.lowercase(Locale.getDefault()).contains(query) }
                .sortedBy { if (it.name.lowercase(Locale.getDefault()).startsWith(query)) 0 else 1 }
            column.addView(heading(context.getString(R.string.chrome_apps_found)))
        }
        gridAdapter = GridAdapter(shown)
        column.addView(RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, columns)
            adapter = gridAdapter
            setPadding(dp(14), 0, dp(14), dp(14))
            clipToPadding = false
            isNestedScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        })
        body.addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(column) })
    }

    private fun heading(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(0xFFE8EAED.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(26), dp(12), dp(26), dp(8))
    }

    private fun recentApps(): List<App> = try {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(now - 7L * 24 * 3600 * 1000, now)
        val last = LinkedHashMap<String, Long>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last[event.packageName] = event.timeStamp
        }
        val installed = apps.associateBy { it.packageName }
        last.entries.sortedByDescending { it.value }.mapNotNull { installed[it.key] }
            .filter { it.packageName != context.packageName }.take(4)
    } catch (_: Exception) { emptyList() }

    private inner class GridAdapter(private val list: List<App>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = list.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(2), dp(10), dp(2), dp(8))
                isClickable = true
                layoutParams = ViewGroup.LayoutParams(-1, -2)
                addView(ImageView(context).apply { id = ICON }, LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(TextView(context).apply {
                    id = LABEL; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }
            return object : RecyclerView.ViewHolder(tile) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val app = list[position]
            val v = holder.itemView
            v.findViewById<ImageView>(ICON).setImageDrawable(app.icon)
            v.findViewById<TextView>(LABEL).text = app.name
            v.background = if (position == selected)
                GradientDrawable().apply { setColor(0x40FFFFFF); cornerRadius = dp(16).toFloat() } else null
            v.setOnClickListener { listener.onAppClicked(app, v) }
            v.setOnLongClickListener { listener.onAppLongClicked(app, v); true }
        }
    }

    private companion object {
        val ICON = View.generateViewId()
        val LABEL = View.generateViewId()
    }
}
