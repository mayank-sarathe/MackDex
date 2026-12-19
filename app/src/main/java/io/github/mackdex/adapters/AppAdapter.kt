package io.github.mackdex.adapters

import android.content.Context
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.models.App
import io.github.mackdex.utils.ColorUtils
import io.github.mackdex.utils.IconPackUtils
import io.github.mackdex.utils.Utils
import java.util.Locale

class AppAdapter(
    private val context: Context,
    private var apps: List<App>,
    private val listener: OnAppClickListener,
    private val large: Boolean,
    private val iconPackUtils: IconPackUtils?,
    /** Lets an icon be held and dragged out of the list, as Launchpad does; null for plain lists. */
    private val dragListener: AppDragListener? = null
) : RecyclerView.Adapter<AppAdapter.ViewHolder>() {
    private val allApps: ArrayList<App> = ArrayList(apps)
    private var iconBackground = 0
    private val iconPadding: Int
    private val singleLine: Boolean
    private lateinit var query: String

    interface AppDragListener {
        fun onDragStart(app: App, icon: ImageView, rawX: Float, rawY: Float)
        fun onDragMove(rawX: Float, rawY: Float)
        fun onDragEnd(rawX: Float, rawY: Float, cancelled: Boolean)
    }

    interface OnAppClickListener {
        fun onAppClicked(app: App, item: View)
        fun onAppLongClicked(app: App, item: View)
    }

    init {
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        iconPadding =
            Utils.dpToPx(context, sharedPreferences.getString("icon_padding", "5")!!.toInt())
        singleLine = sharedPreferences.getBoolean("single_line_labels", true)
        when (sharedPreferences.getString("icon_shape", "circle")) {
            "circle" -> iconBackground = R.drawable.circle
            "round_rect" -> iconBackground = R.drawable.round_square
            "default" -> iconBackground = -1
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, arg1: Int): ViewHolder {
        val itemLayoutView = LayoutInflater.from(context)
            .inflate(if (large) R.layout.app_entry_large else R.layout.app_entry, null)
        return ViewHolder(itemLayoutView)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, position: Int) {
        val app = apps[position]
        val name = app.name
        if (::query.isInitialized) {
            val spanStart =
                name.lowercase(Locale.getDefault()).indexOf(query.lowercase(Locale.getDefault()))
            val spanEnd = spanStart + query.length
            if (spanStart != -1) {
                val spannable = SpannableString(name)
                spannable.setSpan(
                    StyleSpan(Typeface.BOLD),
                    spanStart,
                    spanEnd,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                viewHolder.nameTv.text = spannable
            } else {
                viewHolder.nameTv.text = name
            }
        } else {
            viewHolder.nameTv.text = name
        }

        if (iconPackUtils != null)
            viewHolder.iconIv.setImageDrawable(iconPackUtils.getAppThemedIcon(app.packageName))
        else
            viewHolder.iconIv.setImageDrawable(app.icon)
        val isFolder = app.packageName.startsWith(io.github.mackdex.launchpad.LaunchpadLayout.KEY_PREFIX)
        if (isFolder) {
            viewHolder.iconIv.setPadding(0, 0, 0, 0)
            viewHolder.iconIv.background = null
        } else if (iconBackground != -1) {
            viewHolder.iconIv.setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
            viewHolder.iconIv.setBackgroundResource(iconBackground)
            ColorUtils.applyColor(
                viewHolder.iconIv,
                ColorUtils.getDrawableDominantColor(viewHolder.iconIv.drawable)
            )
        }
        viewHolder.bind(app, listener)
    }

    override fun getItemCount(): Int {
        return apps.size
    }

    fun appAt(position: Int): App? = apps.getOrNull(position)

    /** The first app currently shown, which Enter launches from the search box. */
    fun firstApp(): App? = apps.firstOrNull()

    fun updateApps(newApps: List<App>) {
        this.apps = newApps
        this.allApps.clear()
        this.allApps.addAll(newApps)
        // If a query is active, re-apply it
        if (::query.isInitialized && query.isNotEmpty()) {
            filter(query)
        } else {
            this.apps = newApps
            notifyDataSetChanged()
        }
    }

    fun filter(query: String) {
        val results = ArrayList<App>()
        if (query.isEmpty()) {
            this.query = ""
        }
        if (query.length > 1) {
            if (query.matches("^[0-9]+(\\.[0-9]+)?[-+/*][0-9]+(\\.[0-9]+)?".toRegex())) {
                results.add(
                    App(
                        Utils.solve(query).toString() + "", context.packageName + ".calc",
                        ResourcesCompat.getDrawable(
                            context.resources,
                            R.drawable.ic_calculator,
                            context.theme
                        )!!
                    )
                )
            } else {
                for (app in allApps) {
                    if (app.name.lowercase(Locale.getDefault())
                            .contains(query.lowercase(Locale.getDefault()))
                    ) results.add(app)
                }
            }
            apps = results
            this.query = query
        } else {
            apps = allApps
        }
        notifyDataSetChanged()
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        var iconIv: ImageView = itemView.findViewById(R.id.app_icon_iv)
        var nameTv: TextView = itemView.findViewById(R.id.app_name_tv)

        init {
            nameTv.maxLines = if (singleLine) 1 else 2
        }

        fun bind(app: App, listener: OnAppClickListener) {
            itemView.setOnClickListener { view -> listener.onAppClicked(app, view) }
            itemView.setOnLongClickListener { view ->
                listener.onAppLongClicked(app, view)
                true
            }
            val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
            var downX = 0f
            var downY = 0f
            var downAt = 0L
            var dragging = false
            var armed = false
            itemView.setOnTouchListener { view, event ->
                if (event.buttonState == MotionEvent.BUTTON_SECONDARY) {
                    listener.onAppLongClicked(app, view)
                    return@setOnTouchListener true
                }
                val drag = dragListener ?: return@setOnTouchListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY
                        downAt = event.eventTime; dragging = false
                        // Held for a moment: this is a drag, not a swipe of the pages. The
                        // system's own long press would open the menu too early, so it is
                        // replaced: a longer hold without moving opens the menu.
                        armed = false
                        view.postDelayed({
                            if (view.isPressed && !dragging) {
                                armed = true
                                view.cancelLongPress()
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            }
                        }, 300)
                        view.postDelayed({
                            if (view.isPressed && armed && !dragging) {
                                armed = false
                                listener.onAppLongClicked(app, view)
                            }
                        }, 900)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!dragging && armed &&
                            Math.hypot((event.rawX - downX).toDouble(), (event.rawY - downY).toDouble()) > slop
                        ) {
                            dragging = true
                            view.cancelLongPress()
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                            drag.onDragStart(app, iconIv, event.rawX, event.rawY)
                        }
                        if (dragging) {
                            drag.onDragMove(event.rawX, event.rawY)
                            return@setOnTouchListener true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (dragging) {
                            dragging = false
                            armed = false
                            drag.onDragEnd(event.rawX, event.rawY, event.actionMasked == MotionEvent.ACTION_CANCEL)
                            return@setOnTouchListener true
                        }
                        // Held but not dragged: that is not a tap, so do not launch the app.
                        if (armed) {
                            armed = false
                            return@setOnTouchListener true
                        }
                    }
                }
                false
            }
        }
    }
}