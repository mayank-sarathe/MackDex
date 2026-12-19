package io.github.mackdex.desktop

import android.annotation.SuppressLint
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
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
 * The Windows 10 Start menu: a narrow rail of user, files, settings and power on the left,
 * an alphabetical list of every app in the middle, and a block of square tiles on the right.
 */
class Win10StartMenu(
    private val context: Context,
    private val windowManager: WindowManager,
    private val listener: AppAdapter.OnAppClickListener,
    private val callbacks: StartMenu.Callbacks
) {
    private var root: LinearLayout? = null
    private var apps: List<App> = emptyList()
    private var list: RecyclerView? = null
    private lateinit var search: EditText
    private var userIcon: android.graphics.Bitmap? = null

    val isShowing get() = root != null

    fun setUser(@Suppress("UNUSED_PARAMETER") name: String?, icon: android.graphics.Bitmap?) {
        userIcon = icon
    }

    fun setApps(all: List<App>) {
        apps = all.sortedBy { it.name.lowercase(Locale.getDefault()) }
        if (isShowing) refresh()
    }

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    @SuppressLint("ClickableViewAccessibility")
    fun show(taskbarHeight: Int, screenWidth: Int, screenHeight: Int) {
        if (isShowing) return
        val width = dp(720).coerceAtMost(screenWidth)
        val height = dp(600).coerceAtMost(screenHeight - taskbarHeight)
        val params = Utils.makeWindowParams(width, height, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = Gravity.BOTTOM or Gravity.START
        params.y = taskbarHeight
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING

        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xF2202020.toInt())
            elevation = dp(8).toFloat()
        }
        menu.addView(rail(), LinearLayout.LayoutParams(dp(52), -1))

        val middle = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        search = EditText(context).apply {
            hint = context.getString(R.string.win10_search_hint)
            setHintTextColor(0xFF9A9A9A.toInt())
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            setPadding(dp(12), 0, dp(12), 0)
            setBackgroundColor(0xFF333333.toInt())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = refresh()
            })
            setOnEditorActionListener { _, _, _ ->
                (results().getOrNull(selected) ?: results().firstOrNull())?.let { listener.onAppClicked(it, this) }
                true
            }
            setOnKeyListener { _, code, e ->
                if (code == KeyEvent.KEYCODE_ESCAPE && e.action == KeyEvent.ACTION_UP) { callbacks.dismiss(); true }
                else if (e.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN) { move(1); true }
                else if (e.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_UP) { move(-1); true }
                else false
            }
        }
        middle.addView(search, LinearLayout.LayoutParams(-1, dp(38)).apply { setMargins(dp(10), dp(10), dp(10), dp(6)) })
        list = RecyclerView(context).apply { layoutManager = LinearLayoutManager(context) }
        middle.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        menu.addView(middle, LinearLayout.LayoutParams(dp(270), -1))

        val tiles = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 3)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            clipToPadding = false
            adapter = TileAdapter()
            tag = "tiles"
        }
        val right = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        right.addView(TextView(context).apply {
            text = context.getString(R.string.win10_life)
            setTextColor(0xFFCCCCCC.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(18), dp(14), 0, 0)
        })
        right.addView(tiles, LinearLayout.LayoutParams(-1, 0, 1f))
        menu.addView(right, LinearLayout.LayoutParams(0, -1, 1f))

        menu.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) callbacks.dismiss(); false }
        menu.alpha = 0f
        menu.translationY = dp(40).toFloat()
        windowManager.addView(menu, params)
        menu.animate().alpha(1f).translationY(0f).setDuration(170).setInterpolator(DecelerateInterpolator()).start()
        root = menu
        refresh()
        search.requestFocus()
    }

    fun hide() {
        val menu = root ?: return
        root = null
        try { windowManager.removeView(menu) } catch (_: IllegalArgumentException) {}
    }

    private var selected = -1

    private fun move(delta: Int) {
        val count = results().size
        if (count == 0) return
        selected = if (selected < 0) 0 else (selected + delta).coerceIn(0, count - 1)
        val adapter = list?.adapter as? AppRows ?: return
        adapter.notifyDataSetChanged()
        adapter.positionOf(results()[selected])?.let { list?.scrollToPosition(it) }
    }

    private fun results(): List<App> {
        val q = search.text.toString().trim().lowercase(Locale.getDefault())
        return if (q.isEmpty()) apps else apps.filter { it.name.lowercase(Locale.getDefault()).contains(q) }
    }

    private fun refresh() {
        selected = -1
        list?.adapter = AppRows(results(), search.text.isEmpty())
        ((root?.findViewWithTag<RecyclerView>("tiles"))?.adapter as? TileAdapter)?.notifyDataSetChanged()
    }

    private val railLabels = mutableListOf<TextView>()
    private var railWide = false
    private var railView: LinearLayout? = null

    private fun railRow(icon: Int, label: Int, action: () -> Unit, avatar: android.graphics.Bitmap? = null): View {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            foreground = ripple()
            setOnClickListener { action() }
            contentDescription = context.getString(label)
        }
        row.addView(ImageView(context).apply {
            if (avatar != null) setImageBitmap(avatar) else { setImageResource(icon); setColorFilter(Color.WHITE) }
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }, LinearLayout.LayoutParams(dp(52), dp(48)))
        val text = TextView(context).apply {
            this.text = context.getString(label)
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            visibility = View.GONE
        }
        railLabels.add(text)
        row.addView(text)
        return row
    }

    private fun rail(): View {
        railLabels.clear()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF1A1A1A.toInt())
        }
        railView = column
        // The menu button widens the rail so the labels show, as on Windows 10.
        column.addView(railRow(R.drawable.ic_apps_menu, R.string.start_all_apps, {
            railWide = !railWide
            railLabels.forEach { it.visibility = if (railWide) View.VISIBLE else View.GONE }
            root?.let { r -> (r.getChildAt(0).layoutParams as LinearLayout.LayoutParams).width = if (railWide) dp(200) else dp(52); r.requestLayout() }
        }), LinearLayout.LayoutParams(-1, dp(48)))
        column.addView(View(context), LinearLayout.LayoutParams(-1, 0, 1f))
        column.addView(railRow(R.drawable.ic_user, R.string.win10_user, {}, userIcon), LinearLayout.LayoutParams(-1, dp(48)))
        column.addView(railRow(R.drawable.ic_folder, R.string.win10_files, { callbacks.files() }), LinearLayout.LayoutParams(-1, dp(48)))
        column.addView(railRow(R.drawable.ic_settings, R.string.win10_settings, { callbacks.settings() }), LinearLayout.LayoutParams(-1, dp(48)))
        column.addView(railRow(R.drawable.ic_power, R.string.win10_power, { callbacks.power() }), LinearLayout.LayoutParams(-1, dp(48)))
        return column
    }

    private fun ripple() = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { setColor(Color.WHITE) }
    )

    private inner class Holder(view: View) : RecyclerView.ViewHolder(view)

    /** Alphabetical list with a letter heading before each group (none while searching). */
    private inner class AppRows(apps: List<App>, letters: Boolean) : RecyclerView.Adapter<Holder>() {
        private val rows: List<Any> = buildList {
            var current = ' '
            apps.forEach {
                val first = it.name.firstOrNull()?.uppercaseChar() ?: '#'
                val key = if (first.isLetter()) first else '#'
                if (letters && key != current) { current = key; add(key.toString()) }
                add(it)
            }
        }
        fun positionOf(app: App) = rows.indexOf(app).takeIf { it >= 0 }
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val view: View = if (type == 0) TextView(context).apply {
                setTextColor(0xFF4CA6FF.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(14), dp(10), dp(10), dp(4)); layoutParams = ViewGroup.LayoutParams(-1, -2); tag = "label"
            } else LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(6), dp(10), dp(6))
                isClickable = true; isFocusable = true; foreground = ripple()
                layoutParams = ViewGroup.LayoutParams(-1, -2)
                addView(ImageView(context).apply { tag = "icon" }, LinearLayout.LayoutParams(dp(26), dp(26)))
                addView(TextView(context).apply {
                    tag = "label"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(dp(12), 0, 0, 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }
            return Holder(view)
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = rows[position]
            val label = (holder.itemView.findViewWithTag<TextView>("label")) ?: holder.itemView as TextView
            if (row is App) {
                label.text = row.name
                holder.itemView.findViewWithTag<ImageView>("icon").setImageDrawable(row.icon)
                holder.itemView.setOnClickListener { listener.onAppClicked(row, holder.itemView) }
                holder.itemView.setOnLongClickListener { listener.onAppLongClicked(row, holder.itemView); true }
                holder.itemView.setBackgroundColor(if (results().getOrNull(selected) === row) 0xFF3A3A3A.toInt() else 0x00000000)
            } else label.text = row.toString()
        }
    }

    /** The pinned apps as flat square tiles on the accent colour. */
    private inner class TileAdapter : RecyclerView.Adapter<Holder>() {
        private fun tiles(): List<App> {
            val pinned = AppUtils.getPinnedApps(context, AppUtils.PINNED_LIST)
            return (if (pinned.isNotEmpty()) pinned else apps).take(18)
        }
        override fun getItemCount() = tiles().size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val tile = FrameLayout(context).apply {
                setBackgroundColor(0xFF2D2D30.toInt())
                isClickable = true; isFocusable = true; foreground = ripple()
                layoutParams = ViewGroup.MarginLayoutParams(-1, dp(100)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                addView(ImageView(context).apply { tag = "icon" }, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER).apply { bottomMargin = dp(10) })
                addView(TextView(context).apply {
                    tag = "label"; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(8), 0, dp(8), dp(6))
                }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            }
            return Holder(tile)
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val app = tiles()[position]
            holder.itemView.findViewWithTag<ImageView>("icon").setImageDrawable(app.icon)
            holder.itemView.findViewWithTag<TextView>("label").text = app.name
            holder.itemView.setOnClickListener { listener.onAppClicked(app, holder.itemView) }
            holder.itemView.setOnLongClickListener { listener.onAppLongClicked(app, holder.itemView); true }
        }
    }
}
