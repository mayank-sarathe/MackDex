package io.github.mackdex.adapters

import android.content.Context
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.models.DockApp
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.ColorUtils
import io.github.mackdex.utils.IconPackUtils
import io.github.mackdex.utils.Utils

class DockAppAdapter(
    private val context: Context, private var apps: ArrayList<DockApp>,
    private val listener: OnDockAppClickListener, private val iconPackUtils: IconPackUtils?,
    /** Height in pixels the entries must fit in, or 0 for the normal size. */
    private val maxHeight: Int = 0,
    /** Draw the icons as they are, without the round backing the dock gives them. */
    private val plainIcons: Boolean = false,
    /** How a running app is marked under its icon. */
    private val indicator: Int = INDICATOR_BAR,
    /** Lets a pinned icon be dragged along the dock; null where dragging is not offered. */
    private val dragStarter: DragStarter? = null
) : RecyclerView.Adapter<DockAppAdapter.ViewHolder>() {
    private var iconBackground = 0
    private val win10 = io.github.mackdex.desktop.ShellLayout.from(PreferenceManager.getDefaultSharedPreferences(context)) == io.github.mackdex.desktop.ShellLayout.CLASSIC
    private val lineAccent get() = if (win10) 0xFF0078D7.toInt() else 0xFF4CC2FF.toInt()
    private val iconPadding: Int
    private val iconTheming: Boolean
    private val tintIndicators: Boolean

    companion object {
        const val INDICATOR_BAR = 0
        const val INDICATOR_DOT = 1
        const val INDICATOR_LINE = 2
        private val DOT_IDLE = 0xCCBEBEBE.toInt()
        private const val LINE_IDLE = 0xFF858585.toInt()
    }

    interface DragStarter {
        fun canDrag(position: Int): Boolean
        fun startDrag(holder: RecyclerView.ViewHolder)
    }

    interface OnDockAppClickListener {
        fun onDockAppClicked(app: DockApp, view: View)
        fun onDockAppLongClicked(app: DockApp, view: View)
    }

    init {
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        iconTheming = sharedPreferences.getString("icon_pack", "") != ""
        iconPadding =
            Utils.dpToPx(context, (sharedPreferences.getString("icon_padding", "5")?.toIntOrNull() ?: 5).coerceIn(0, 40))
        tintIndicators = sharedPreferences.getBoolean("tint_indicators", false)
        when (sharedPreferences.getString("icon_shape", "circle")) {
            "circle" -> iconBackground = R.drawable.circle
            "round_rect" -> iconBackground = R.drawable.round_square
            "default" -> iconBackground = -1
        }
        if (plainIcons) iconBackground = -1
    }

    override fun onCreateViewHolder(parent: ViewGroup, arg1: Int): ViewHolder {
        val itemLayoutView =
            LayoutInflater.from(parent.context).inflate(R.layout.app_task_entry, null)
        if (maxHeight > 0) {
            // Shrink the icon so icon, gap and running indicator fit a shorter dock.
            val icon = itemLayoutView.findViewById<View>(R.id.icon_iv)
            val size = maxHeight - Utils.dpToPx(context, 11)
            icon.layoutParams = icon.layoutParams.apply {
                width = size
                height = size
            }
            val holder = icon.parent as View
            holder.layoutParams = (holder.layoutParams as ViewGroup.MarginLayoutParams).apply {
                topMargin = Utils.dpToPx(context, 2)
            }
        }
        if (indicator == INDICATOR_LINE) itemLayoutView.setBackgroundResource(if (win10) R.drawable.win10_hover_bg else R.drawable.win_hover_bg)
        // ChromeOS: the whole tile lights up under the pointer.
        if (indicator == INDICATOR_DOT && !plainIcons) itemLayoutView.setBackgroundResource(R.drawable.win_hover_bg)
        return ViewHolder(itemLayoutView)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, position: Int) {
        val app = apps[position]
        val size = app.tasks.size
        if (size > 0) {
            if (tintIndicators)
                ColorUtils.applyColor(
                    viewHolder.runningIndicator,
                    ColorUtils.manipulateColor(ColorUtils.getDrawableDominantColor(app.icon), 2f)
                )

            viewHolder.runningIndicator.alpha = if (app.tasks[0].id != -1) 1f else 0f
            val isTerminal = app.tasks.firstOrNull()?.isTerminalWindow == true
            val current = if (isTerminal) AppUtils.currentIsTerminal else app.packageName == AppUtils.currentApp && !AppUtils.currentIsTerminal
            val mark = viewHolder.runningIndicator
            when (indicator) {
                // macOS and ChromeOS: a small dot under an app that is open in the background, and a short bar
                // (like Zorin's dock) under the one in front, so the active app can be told from the others.
                INDICATOR_DOT -> {
                    mark.layoutParams.width = Utils.dpToPx(context, if (current) 16 else 5)
                    mark.layoutParams.height = Utils.dpToPx(context, if (current) 3 else 5)
                    if (!tintIndicators) mark.background.mutate().setTint(if (current) android.graphics.Color.WHITE else DOT_IDLE)
                }
                // Windows: a short grey line, longer and in the accent colour for the app in front.
                INDICATOR_LINE -> {
                    mark.layoutParams.width = Utils.dpToPx(context, if (current) 14 else 6)
                    mark.layoutParams.height = Utils.dpToPx(context, 3)
                    mark.background.mutate().setTint(if (current) lineAccent else LINE_IDLE)
                }

                else -> mark.layoutParams.width = Utils.dpToPx(context, if (current) 16 else 8)
            }

            if (size > 1) {
                viewHolder.taskCounter.text = size.toString()
                viewHolder.taskCounter.alpha = 1f
            } else
                viewHolder.taskCounter.alpha = 0f
        } else {
            viewHolder.runningIndicator.alpha = 0f
            viewHolder.taskCounter.alpha = 0f
        }
        if (iconPackUtils != null)
            viewHolder.iconIv.setImageDrawable(iconPackUtils.getAppThemedIcon(app.packageName))
        else
            viewHolder.iconIv.setImageDrawable(app.icon)
        if (iconBackground != -1) {
            viewHolder.iconIv.setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
            viewHolder.iconIv.setBackgroundResource(iconBackground)
            ColorUtils.applyColor(
                viewHolder.iconIv,
                ColorUtils.getDrawableDominantColor(viewHolder.iconIv.drawable)
            )
        }
        viewHolder.bind(app, listener)
        if (dragStarter != null) {
            val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop * 2
            var downX = 0f
            var downY = 0f
            var started = false
            viewHolder.itemView.setOnTouchListener { view, event ->
                // This listener replaces the one set in bind(), so the right mouse button is handled here too.
                if (event.buttonState == android.view.MotionEvent.BUTTON_SECONDARY) {
                    if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) listener.onDockAppLongClicked(app, view)
                    return@setOnTouchListener true
                }
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; started = false
                        // A scrolling taskbar must not take the touch from a pinned icon being dragged.
                        if (dragStarter.canDrag(viewHolder.adapterPosition)) view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    android.view.MotionEvent.ACTION_MOVE ->
                        if (!started && (kotlin.math.abs(event.rawX - downX) > slop || kotlin.math.abs(event.rawY - downY) > slop) &&
                            dragStarter.canDrag(viewHolder.adapterPosition)
                        ) {
                            started = true
                            dragStarter.startDrag(viewHolder)
                        }
                }
                false
            }
        }
    }

    /** Swaps two entries on screen while an icon is dragged. */
    fun move(from: Int, to: Int) {
        if (from !in apps.indices || to !in apps.indices) return
        apps.add(to, apps.removeAt(from))
        notifyItemMoved(from, to)
    }

    fun packageNames(count: Int): List<String> = apps.take(count).map { it.packageName }

    override fun getItemCount(): Int {
        return apps.size
    }

    fun appAt(position: Int): DockApp? = apps.getOrNull(position)

    fun positionOf(key: String): Int = apps.indexOfFirst { it.packageName == key }

    fun updateApps(newApps: ArrayList<DockApp>) {
        apps = newApps
        notifyDataSetChanged()
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        var iconIv: ImageView = itemView.findViewById(R.id.icon_iv)
        var taskCounter: TextView = itemView.findViewById(R.id.task_count_badge)
        var runningIndicator: View = itemView.findViewById(R.id.running_indicator)

        fun bind(app: DockApp, listener: OnDockAppClickListener) {
            itemView.setOnClickListener { view -> listener.onDockAppClicked(app, view) }
            itemView.setOnLongClickListener { view ->
                listener.onDockAppLongClicked(app, view)
                true
            }
            itemView.setOnTouchListener { view, event ->
                if (event.buttonState == MotionEvent.BUTTON_SECONDARY) {
                    listener.onDockAppLongClicked(app, view)
                    return@setOnTouchListener true
                }
                false
            }
        }
    }
}