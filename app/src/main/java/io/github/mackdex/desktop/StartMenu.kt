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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.adapters.AppAdapter
import io.github.mackdex.models.App
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.Utils
import java.util.Locale

/**
 * The Windows 11 Start menu: a search box, the apps pinned to Start, recently used apps,
 * the full list under "All apps", and the user and power buttons along the bottom.
 */
class StartMenu(
    private val context: Context,
    private val windowManager: WindowManager,
    private val listener: AppAdapter.OnAppClickListener,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        /** Closes the menu (the owner also tracks that it is closed). */
        fun dismiss()
        fun power()
        fun files() {}
        fun settings() {}
        /** Opens the account page (picture, name, About, Contact). */
        fun account() {}
    }

    private enum class Page { HOME, ALL }

    private var root: LinearLayout? = null
    private var apps: List<App> = emptyList()
    private var page = Page.HOME
    private lateinit var body: FrameLayout
    private lateinit var search: EditText
    private var navList: List<App> = emptyList()
    private var navColumns = 1
    private var selected = -1
    private val adapters = mutableListOf<RecyclerView.Adapter<*>>()
    private var listView: RecyclerView? = null
    private var userName = ""
    private var userIcon: android.graphics.Bitmap? = null

    val isShowing get() = root != null

    fun setUser(name: String?, icon: android.graphics.Bitmap?) {
        userName = name.orEmpty()
        userIcon = icon
    }

    fun setApps(list: List<App>) {
        apps = list.sortedBy { it.name.lowercase(Locale.getDefault()) }
        if (isShowing) render()
    }

    private fun dp(value: Int) = Utils.dpToPx(context, value)

    @SuppressLint("ClickableViewAccessibility")
    fun show(taskbarHeight: Int, screenWidth: Int, screenHeight: Int) {
        if (isShowing) return
        page = Page.HOME
        val width = dp(640).coerceAtMost(screenWidth - dp(24))
        val height = dp(660).coerceAtMost(screenHeight - taskbarHeight - dp(24))
        val params = Utils.makeWindowParams(width, height, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        params.y = taskbarHeight + dp(12)
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING

        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xF2202020.toInt())
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1).coerceAtLeast(1), 0xFF3A3A3A.toInt())
            }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            elevation = dp(8).toFloat()
        }
        search = EditText(context).apply {
            hint = context.getString(R.string.start_search_hint)
            setHintTextColor(0xFF9A9A9A.toInt())
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 1
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(40), 0, dp(12), 0)
            background = GradientDrawable().apply {
                setColor(0xFF2B2B2B.toInt())
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1).coerceAtLeast(1), 0xFF3A3A3A.toInt())
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = render()
            })
            setOnEditorActionListener { _, _, _ ->
                (navList.getOrNull(selected) ?: visibleResults().firstOrNull())?.let { listener.onAppClicked(it, this) }
                true
            }
            setOnKeyListener { _, code, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener code == KeyEvent.KEYCODE_ESCAPE
                when (code) {
                    KeyEvent.KEYCODE_ESCAPE -> { callbacks.dismiss(); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { moveSelection(navColumns); true }
                    KeyEvent.KEYCODE_DPAD_UP -> { moveSelection(-navColumns); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (navColumns > 1 && selected >= 0) { moveSelection(1); true } else false
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (navColumns > 1 && selected >= 0) { moveSelection(-1); true } else false
                    else -> false
                }
            }
        }
        val searchBox = FrameLayout(context).apply {
            addView(search, FrameLayout.LayoutParams(-1, dp(40)))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_search)
                alpha = 0.7f
                setColorFilter(Color.WHITE)
            }, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER_VERTICAL or Gravity.START).apply {
                marginStart = dp(14)
            })
        }
        menu.addView(searchBox, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(24), dp(24), dp(24), dp(8))
        })

        body = FrameLayout(context)
        menu.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        menu.addView(footer(), LinearLayout.LayoutParams(-1, dp(64)))

        menu.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) callbacks.dismiss()
            false
        }
        menu.alpha = 0f
        menu.translationY = dp(36).toFloat()
        windowManager.addView(menu, params)
        menu.animate().alpha(1f).translationY(0f).setDuration(190)
            .setInterpolator(DecelerateInterpolator()).start()
        root = menu
        render()
        search.requestFocus()
    }

    fun hide() {
        val menu = root ?: return
        root = null
        try {
            windowManager.removeView(menu)
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun visibleResults(): List<App> {
        val query = search.text.toString().trim().lowercase(Locale.getDefault())
        if (query.isEmpty()) return emptyList()
        return apps.filter { it.name.lowercase(Locale.getDefault()).contains(query) }
            .sortedBy { if (it.name.lowercase(Locale.getDefault()).startsWith(query)) 0 else 1 }
    }

    private fun render() {
        if (root == null) return
        body.removeAllViews()
        adapters.clear()
        listView = null
        selected = -1
        val query = search.text.toString().trim()
        when {
            query.isNotEmpty() -> body.addView(allApps(visibleResults(), context.getString(R.string.start_best_match), false))
            page == Page.ALL -> body.addView(allApps(apps, context.getString(R.string.start_all_apps), true))
            else -> body.addView(home())
        }
    }

    private fun moveSelection(delta: Int) {
        if (navList.isEmpty()) return
        selected = if (selected < 0) 0 else (selected + delta).coerceIn(0, navList.size - 1)
        adapters.forEach { it.notifyDataSetChanged() }
        val app = navList[selected]
        (adapters.firstOrNull { it is ListAdapter } as? ListAdapter)?.positionOf(app)?.let { listView?.scrollToPosition(it) }
    }

    private fun isSelected(app: App) = navList.getOrNull(selected) === app

    // ---------------------------------------------------------------- pieces

    private fun sectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null): View {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(32), dp(12), dp(32), dp(6))
        }
        row.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null) row.addView(TextView(context).apply {
            text = action
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                setColor(0xFF2B2B2B.toInt())
                cornerRadius = dp(4).toFloat()
                setStroke(dp(1).coerceAtLeast(1), 0xFF3A3A3A.toInt())
            }
            setOnClickListener { onAction?.invoke() }
        })
        return row
    }

    private fun home(): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(sectionHeader(context.getString(R.string.start_pinned), context.getString(R.string.start_all_apps_button)) {
            page = Page.ALL
            render()
        })
        column.addView(RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 6)
            val tiles = pinned()
            navList = tiles
            navColumns = 6
            adapter = TileAdapter(tiles).also { adapters.add(it) }
            setPadding(dp(24), 0, dp(24), 0)
            clipToPadding = false
            isNestedScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        })
        column.addView(sectionHeader(context.getString(R.string.start_recommended)))
        val recent = recentApps()
        if (recent.isEmpty()) {
            column.addView(TextView(context).apply {
                text = context.getString(R.string.start_no_recent)
                setTextColor(0xFF9A9A9A.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(32), dp(8), dp(32), dp(8))
            })
        } else column.addView(RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 2)
            adapter = RecentAdapter(recent)
            setPadding(dp(24), 0, dp(24), 0)
            clipToPadding = false
            isNestedScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        })
        return ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(column)
        }
    }

    private fun allApps(list: List<App>, title: String, withBack: Boolean): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(sectionHeader(title, if (withBack) context.getString(R.string.start_back) else null) {
            page = Page.HOME
            render()
        })
        column.addView(RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            navList = list
            navColumns = 1
            listView = this
            adapter = ListAdapter(list, withBack).also { adapters.add(it) }
            setPadding(dp(24), 0, dp(24), dp(8))
            clipToPadding = false
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        return column
    }

    private fun footer(): View {
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF1C1C1C.toInt())
            setPadding(dp(44), 0, dp(32), 0)
        }
        val who = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; isClickable = true
            setPadding(dp(8), dp(4), dp(12), dp(4))
            setOnClickListener { callbacks.account() }
        }
        val avatar = ImageView(context).apply {
            val icon = userIcon
            if (icon != null) setImageBitmap(icon) else setImageResource(R.drawable.ic_user)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF3A3A3A.toInt()) }
        }
        who.addView(avatar, LinearLayout.LayoutParams(dp(32), dp(32)))
        who.addView(TextView(context).apply {
            text = userName.ifEmpty { context.getString(R.string.user) }
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(12), 0, 0, 0)
        })
        bar.addView(who)
        bar.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_power)
            setColorFilter(Color.WHITE)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(0x00FFFFFF) }
            setOnClickListener { callbacks.power() }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        return bar
    }

    // ------------------------------------------------------------------ data

    private fun pinned(): List<App> {
        val pinned = AppUtils.getPinnedApps(context, AppUtils.PINNED_LIST)
        return if (pinned.isNotEmpty()) pinned.take(18) else AppUtils.suggestedPinned(context, apps, 18)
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
        last.entries.sortedByDescending { it.value }
            .mapNotNull { installed[it.key] }
            .filter { it.packageName != context.packageName }
            .take(6)
    } catch (_: Exception) {
        emptyList()
    }

    // -------------------------------------------------------------- adapters

    private abstract inner class Holder(view: View) : RecyclerView.ViewHolder(view)

    private fun hoverBackground() = GradientDrawable().apply {
        setColor(0x00FFFFFF)
        cornerRadius = dp(4).toFloat()
    }

    private fun bindClicks(view: View, app: App) {
        view.setOnClickListener { listener.onAppClicked(app, view) }
        view.setOnLongClickListener { listener.onAppLongClicked(app, view); true }
    }

    /** One pinned app: icon over its name. */
    private inner class TileAdapter(private val list: List<App>) : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = list.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(10), dp(4), dp(8))
                isClickable = true
                isFocusable = true
                foreground = rippleDrawable()
                background = selectedBackground()
                layoutParams = ViewGroup.LayoutParams(-1, -2)
                addView(ImageView(context).apply { id = ICON }, LinearLayout.LayoutParams(dp(38), dp(38)))
                addView(TextView(context).apply {
                    id = LABEL
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }
            return object : Holder(tile) {}
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val app = list[position]
            holder.itemView.findViewById<ImageView>(ICON).setImageDrawable(app.icon)
            holder.itemView.findViewById<TextView>(LABEL).text = app.name
            bindClicks(holder.itemView, app)
            holder.itemView.isSelected = isSelected(app)
        }
    }

    /** One recommended app: icon, name and a line of detail beside it. */
    private inner class RecentAdapter(private val list: List<App>) : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = list.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                isClickable = true
                isFocusable = true
                foreground = rippleDrawable()
                background = selectedBackground()
                layoutParams = ViewGroup.LayoutParams(-1, -2)
                addView(ImageView(context).apply { id = ICON }, LinearLayout.LayoutParams(dp(32), dp(32)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, 0, 0)
                    addView(TextView(context).apply {
                        id = LABEL
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    addView(TextView(context).apply {
                        text = context.getString(R.string.start_recently_used)
                        setTextColor(0xFF9A9A9A.toInt())
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            return object : Holder(row) {}
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val app = list[position]
            holder.itemView.findViewById<ImageView>(ICON).setImageDrawable(app.icon)
            holder.itemView.findViewById<TextView>(LABEL).text = app.name
            bindClicks(holder.itemView, app)
        }
    }

    /** The all-apps list: letter headings with the apps under them. */
    private inner class ListAdapter(apps: List<App>, letters: Boolean) : RecyclerView.Adapter<Holder>() {
        private val rows: List<Any> = buildList {
            var letter = ' '
            apps.forEach {
                val first = it.name.firstOrNull()?.uppercaseChar() ?: '#'
                val key = if (first.isLetter()) first else '#'
                if (letters && key != letter) {
                    letter = key
                    add(key.toString())
                }
                add(it)
            }
        }

        fun positionOf(app: App) = rows.indexOf(app).takeIf { it >= 0 }
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val view: View = if (type == 0) TextView(context).apply {
                setTextColor(0xFFB0B0B0.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(10), dp(12), dp(10), dp(4))
                layoutParams = ViewGroup.LayoutParams(-1, -2)
                id = LABEL
            } else LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(7), dp(10), dp(7))
                isClickable = true
                isFocusable = true
                foreground = rippleDrawable()
                background = selectedBackground()
                layoutParams = ViewGroup.LayoutParams(-1, -2)
                addView(ImageView(context).apply { id = ICON }, LinearLayout.LayoutParams(dp(28), dp(28)))
                addView(TextView(context).apply {
                    id = LABEL
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(dp(14), 0, 0, 0)
                })
            }
            return object : Holder(view) {}
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = rows[position]
            val label = holder.itemView.findViewById<TextView>(LABEL) ?: holder.itemView as TextView
            if (row is App) {
                label.text = row.name
                holder.itemView.findViewById<ImageView>(ICON).setImageDrawable(row.icon)
                bindClicks(holder.itemView, row)
                holder.itemView.isSelected = isSelected(row)
            } else label.text = row.toString()
        }
    }

    private fun selectedBackground() = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_selected), GradientDrawable().apply {
            setColor(0x33FFFFFF); cornerRadius = dp(4).toFloat(); setStroke(dp(1).coerceAtLeast(1), 0xFF4CC2FF.toInt())
        })
        addState(intArrayOf(), GradientDrawable().apply { setColor(0x00FFFFFF) })
    }

    private fun rippleDrawable() = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x33FFFFFF), null,
        GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(4).toFloat() }
    )

    private companion object {
        val ICON = View.generateViewId()
        val LABEL = View.generateViewId()
    }
}
