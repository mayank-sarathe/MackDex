package io.github.mackdex.services

import android.content.Context
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.adapters.AppAdapter
import io.github.mackdex.models.App
import io.github.mackdex.utils.IconPackUtils
import io.github.mackdex.utils.Utils

/**
 * macOS's Launchpad: the apps on pages that swipe sideways with page dots, folders made by dropping
 * one icon on another (opened in a popup, renamed in place), icons reordered by dragging, edge
 * hold to turn the page, and a drop on the dock to pin. It draws into the drawer's grid and page
 * strip, which the shell owns; the drawer's other looks (search results, folders by category,
 * the plain grid) stay in the shell.
 */
class Launchpad(private val context: Context, private val windowManager: WindowManager, private val host: Host) {

    interface Host {
        val appsGv: RecyclerView
        val pageDots: LinearLayout
        val folderHeader: View
        val appClicks: AppAdapter.OnAppClickListener
        val iconPackUtils: IconPackUtils?
        val preferSecondaryDisplay: Boolean
        val screenWidth: Int
        val screenHeight: Int
        val dockHeight: Int
        val menuVisible: Boolean
        val layoutId: String
        fun showDockLabel(text: CharSequence, centreX: Int)
        fun hideDockLabel()
        /** Pins [app] to the dock unless it is there already. */
        fun pinToDock(app: App)
        /** Draws the drawer again (the arrangement changed). */
        fun rerender()
        /** The drawer's own record of what it shows is out of date. */
        fun resetShowing()
    }

    private var pagesKey: Any? = null

    /** Forget what the pages show, so the next [showPages] builds them again. */
    fun invalidate() { pagesKey = null }

    /** Takes down what Launchpad has on screen (the folder popup and a drag in progress). */
    fun release() {
        hideFolderPopup()
        dragGhost?.let { try { windowManager.removeViewImmediate(it) } catch (_: Exception) {} }
        dragGhost = null; dragGhostParams = null
    }

    val dragging get() = dragGhost != null
    /** True for a moment after a drag ended, so the long press that ended it is not read as a new one. */
    val justDragged get() = SystemClock.uptimeMillis() - lastDragEndAt < 600
    val folderOpen get() = folderPopup != null

    private val pageSnap = androidx.recyclerview.widget.PagerSnapHelper()
    var pagedMode = false
        private set

    // Written out below, moved from the shell: kept as they were.
    private val launchpadStore by lazy { io.github.mackdex.launchpad.LaunchpadLayout(context) }
    private var launchpadEntries: List<io.github.mackdex.launchpad.LaunchpadLayout.Entry> = emptyList()
    private var launchpadVersion = 0
    private var folderPopup: View? = null
    private var folderPopupId: String? = null
    private var folderPopupName: EditText? = null

    fun isFolder(app: App) = app.packageName.startsWith(io.github.mackdex.launchpad.LaunchpadLayout.KEY_PREFIX)

    /** A folder is shown as an app whose icon is its contents, so the grid needs no special case. */
    private fun launchpadItem(entry: io.github.mackdex.launchpad.LaunchpadLayout.Entry): App = when (entry) {
        is io.github.mackdex.launchpad.LaunchpadLayout.Entry.Single -> entry.app
        is io.github.mackdex.launchpad.LaunchpadLayout.Entry.Group -> App(
            entry.name, entry.key,
            io.github.mackdex.launchpad.FolderIconDrawable(entry.apps.map { it.icon })
        )
    }

    private fun refreshLaunchpad() {
        launchpadVersion++
        if (host.menuVisible && pagedMode) host.rerender()
    }

    private fun screenRectOf(view: View): android.graphics.Rect {
        val spot = IntArray(2)
        view.getLocationOnScreen(spot)
        return android.graphics.Rect(spot[0], spot[1], spot[0] + view.width, spot[1] + view.height)
    }

    /** The Launchpad icon under a point, with the place it occupies, or null. */
    private fun launchpadHit(x: Float, y: Float): Pair<App, android.graphics.Rect>? {
        for (p in 0 until host.appsGv.childCount) {
            val page = host.appsGv.getChildAt(p) as? RecyclerView ?: continue
            if (!screenRectOf(page).contains(x.toInt(), y.toInt())) continue
            val adapter = page.adapter as? AppAdapter ?: continue
            for (i in 0 until page.childCount) {
                val child = page.getChildAt(i)
                val rect = screenRectOf(child)
                if (rect.contains(x.toInt(), y.toInt()))
                    return adapter.appAt(page.getChildAdapterPosition(child))?.let { it to rect }
            }
        }
        return null
    }

    /** An icon was dropped on Launchpad: onto another icon makes a folder, beside it reorders. */
    private fun arrangeDrop(dragged: App, x: Float, y: Float) {
        val (target, rect) = launchpadHit(x, y) ?: return
        if (target.packageName == dragged.packageName) return
        val keys = launchpadEntries.map { it.key }
        val onCentre = Math.abs(x - rect.exactCenterX()) < rect.width() * 0.3f &&
                Math.abs(y - rect.exactCenterY()) < rect.height() * 0.3f
        if (onCentre && !isFolder(dragged)) launchpadStore.merge(keys, dragged.packageName, target.packageName)
        else launchpadStore.reorder(keys, dragged.packageName, target.packageName, x > rect.exactCenterX())
        refreshLaunchpad()
    }

    fun showFolderPopup(id: String) {
        hideFolderPopup()
        val group = launchpadEntries.firstOrNull { it.key == io.github.mackdex.launchpad.LaunchpadLayout.KEY_PREFIX + id }
                as? io.github.mackdex.launchpad.LaunchpadLayout.Entry.Group ?: return
        fun dp(v: Int) = Utils.dpToPx(context, v)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.menu_glass)
            setPadding(dp(18), dp(14), dp(18), dp(18))
        }
        val name = EditText(context).apply {
            setText(group.name)
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 20f
            gravity = Gravity.CENTER
            background = null
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        folderPopupName = name
        panel.addView(name, LinearLayout.LayoutParams(-1, -2))
        val grid = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 4)
            adapter = AppAdapter(context, group.apps, host.appClicks, true, host.iconPackUtils, drag)
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        panel.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val params = Utils.makeWindowParams(dp(560), -2, context, host.preferSecondaryDisplay)
        params.flags = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        params.gravity = Gravity.CENTER
        panel.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && dragGhost == null) hideFolderPopup()
            false
        }
        windowManager.addView(panel, params)
        folderPopup = panel
        folderPopupId = id
    }

    fun hideFolderPopup() {
        val panel = folderPopup ?: return
        val id = folderPopupId
        val newName = folderPopupName?.text?.toString()
        folderPopup = null; folderPopupId = null; folderPopupName = null
        try {
            windowManager.removeViewImmediate(panel)
        } catch (_: IllegalArgumentException) {
        }
        if (id != null && newName != null && launchpadStore.folders[id]?.name != newName) {
            launchpadStore.rename(id, newName)
            refreshLaunchpad()
        }
    }

    private var lastDragEndAt = 0L

    /** Brings the page strip to rest exactly on a page, however a drag left it. */
    private fun settlePages() {
        val manager = host.appsGv.layoutManager as? LinearLayoutManager ?: return
        host.appsGv.post {
            val view = pageSnap.findSnapView(manager) ?: return@post
            val distance = pageSnap.calculateDistanceToFinalSnap(manager, view) ?: return@post
            if (distance[0] != 0) host.appsGv.smoothScrollBy(distance[0], 0)
        }
    }

    private var dragGhost: ImageView? = null
    private var dragGhostParams: WindowManager.LayoutParams? = null

    /** Whether a point is over the dock, where a dragged Launchpad icon is dropped to pin it. */
    private fun overDock(rawY: Float) = rawY > host.screenHeight - host.dockHeight - Utils.dpToPx(context, 70)

    /** Dragging an app out of Launchpad: a copy of the icon follows the finger; dropping it on the dock pins it. */
    val drag = object : AppAdapter.AppDragListener {
        private var app: App? = null

        override fun onDragStart(app: App, icon: ImageView, rawX: Float, rawY: Float) {
            this.app = app
            val size = Utils.dpToPx(context, 64)
            val ghost = ImageView(context).apply {
                setImageDrawable(icon.drawable.constantState?.newDrawable()?.mutate() ?: icon.drawable)
                scaleType = icon.scaleType
                setPadding(icon.paddingLeft, icon.paddingTop, icon.paddingRight, icon.paddingBottom)
                alpha = 0.92f
                elevation = Utils.dpToPx(context, 8).toFloat()
            }
            val params = Utils.makeWindowParams(size, size, context, host.preferSecondaryDisplay)
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            params.gravity = Gravity.TOP or Gravity.START
            params.x = rawX.toInt() - size / 2
            params.y = rawY.toInt() - size / 2
            dragGhost = ghost
            dragGhostParams = params
            windowManager.addView(ghost, params)
            ghost.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).start()
        }

        private var edgeSince = 0L
        private var edgeSide = 0

        /** Holding an icon at the left or right edge turns the page, as in Launchpad. */
        private fun flipAtEdge(rawX: Float) {
            if (!pagedMode || folderPopup != null) return
            val width = host.screenWidth
            val margin = Utils.dpToPx(context, 56)
            val side = if (rawX < margin) -1 else if (rawX > width - margin) 1 else 0
            val now = SystemClock.uptimeMillis()
            if (side == 0 || side != edgeSide) {
                edgeSide = side; edgeSince = now
                return
            }
            if (now - edgeSince >= 650) {
                edgeSince = now
                host.appsGv.smoothScrollBy(side * host.appsGv.width, 0)
            }
        }

        override fun onDragMove(rawX: Float, rawY: Float) {
            flipAtEdge(rawX)
            val ghost = dragGhost ?: return
            val params = dragGhostParams ?: return
            params.x = rawX.toInt() - params.width / 2
            params.y = rawY.toInt() - params.height / 2
            windowManager.updateViewLayout(ghost, params)
            if (overDock(rawY)) host.showDockLabel(context.getString(R.string.dock_add), rawX.toInt())
            else host.hideDockLabel()
        }

        override fun onDragEnd(rawX: Float, rawY: Float, cancelled: Boolean) {
            val dropped = app
            app = null
            host.hideDockLabel()
            val ghost = dragGhost
            dragGhost = null
            dragGhostParams = null
            ghost?.animate()?.alpha(0f)?.scaleX(0.6f)?.scaleY(0.6f)?.setDuration(160)?.withEndAction {
                try {
                    windowManager.removeViewImmediate(ghost)
                } catch (_: IllegalArgumentException) {
                }
            }?.start()
            lastDragEndAt = SystemClock.uptimeMillis()
            edgeSide = 0
            settlePages()
            if (cancelled || dropped == null) return
            val folderId = folderPopupId
            if (overDock(rawY)) {
                if (!isFolder(dropped)) host.pinToDock(dropped)
            } else if (folderId != null) {
                // Dragged out of an open folder: it goes back to the grid.
                val panel = folderPopup
                if (panel != null && !screenRectOf(panel).contains(rawX.toInt(), rawY.toInt())) {
                    launchpadStore.removeFromFolder(folderId, dropped.packageName, launchpadEntries.map { it.key })
                    hideFolderPopup()
                    refreshLaunchpad()
                }
            } else arrangeDrop(dropped, rawX, rawY)
        }
    }

    /** The grid of every app, split into pages that fill the space under the search field. */
    fun showPages(apps: List<App>) {
        val pageWidth = host.appsGv.width
        val pageHeight = host.appsGv.height
        val columns = 7
        val rows = (pageHeight / Utils.dpToPx(context, 112)).coerceAtLeast(1)
        val perPage = columns * rows
        val entries = launchpadStore.arrange(apps)
        launchpadEntries = entries
        val chunks = entries.map { launchpadItem(it) }.chunked(perPage)
        val key = "pages:${chunks.size}:$perPage:$launchpadVersion:$pageWidth:$pageHeight:${host.layoutId}"
        if (pagesKey == key && pagedMode) {
            // Opened again: the menu has put its own grid back, so restore the pages, then start on
            // the first one, snapped, however it was left.
            val manager = host.appsGv.layoutManager
            if (manager !is LinearLayoutManager || manager is GridLayoutManager) {
                host.appsGv.setPadding(0, 0, 0, 0)
                host.appsGv.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
                pageSnap.attachToRecyclerView(null)
                pageSnap.attachToRecyclerView(host.appsGv)
            }
            host.appsGv.setOnGenericMotionListener(wheelListener)
            host.appsGv.stopScroll()
            host.appsGv.scrollToPosition(0)
            host.appsGv.post { host.appsGv.requestLayout() }
            return
        }
        host.folderHeader.visibility = View.GONE
        host.appsGv.setOnGenericMotionListener(wheelListener)
        // The menu puts its own grid back every time it opens, so the pages' layout is checked, not just the mode.
        val manager = host.appsGv.layoutManager
        if (!pagedMode || manager !is LinearLayoutManager || manager is GridLayoutManager) {
            pagedMode = true
            host.appsGv.setPadding(0, 0, 0, 0)
            host.appsGv.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            pageSnap.attachToRecyclerView(host.appsGv)
            // Added once per entry into paged mode and removed on leaving it (see leavePages).
            host.appsGv.removeOnScrollListener(pageDotListener)
            host.appsGv.addOnScrollListener(pageDotListener)
        }
        val side = (pageWidth * 0.12f).toInt()
        host.appsGv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = chunks.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val page = RecyclerView(context)
                page.layoutParams = ViewGroup.LayoutParams(pageWidth, pageHeight)
                page.layoutManager = GridLayoutManager(context, columns)
                page.setPadding(side, 0, side, 0)
                page.clipToPadding = false
                page.overScrollMode = View.OVER_SCROLL_NEVER
                return object : RecyclerView.ViewHolder(page) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                (holder.itemView as RecyclerView).adapter =
                    AppAdapter(context, chunks[position], host.appClicks, true, host.iconPackUtils, drag)
            }
        }
        pagesKey = key
        host.pageDots.removeAllViews()
        val dot = Utils.dpToPx(context, 7)
        repeat(chunks.size) {
            host.pageDots.addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dot, dot).apply { setMargins(dot / 2, 0, dot / 2, 0) }
                setBackgroundResource(R.drawable.circle)
            })
        }
        host.pageDots.isVisible = chunks.size > 1
        markPageDot()
    }

    /** Fills the dot of the page in view and dims the others. */
    private fun markPageDot() {
        val snap = pageSnap.findSnapView(host.appsGv.layoutManager) ?: return
        val current = host.appsGv.getChildAdapterPosition(snap)
        for (i in 0 until host.pageDots.childCount) host.pageDots.getChildAt(i).apply {
            alpha = if (i == current) 0.95f else 0.35f
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        }
    }

    /** Back from pages to the plain grid used for search results and folders. */
    private val pageDotListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = markPageDot()
    }

    private var lastWheelAt = 0L
    private var wheelTarget = 0

    /** Mouse wheel and trackpad: one page per notch, clamped at the first and last page. */
    private val wheelListener = View.OnGenericMotionListener { _, e ->
        if (e.actionMasked != MotionEvent.ACTION_SCROLL || !pagedMode || folderPopup != null) return@OnGenericMotionListener false
        val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL)
        val h = e.getAxisValue(MotionEvent.AXIS_HSCROLL)
        // Wheel down (negative) and right (positive) go forward; up and left go back.
        val step = when { v < 0f -> 1; v > 0f -> -1; h > 0f -> 1; h < 0f -> -1; else -> return@OnGenericMotionListener false }
        val now = SystemClock.uptimeMillis()
        if (now - lastWheelAt < 300) return@OnGenericMotionListener true
        lastWheelAt = now
        val rv = host.appsGv
        val count = rv.adapter?.itemCount ?: 0
        if (count == 0) return@OnGenericMotionListener true
        val manager = rv.layoutManager as? LinearLayoutManager ?: return@OnGenericMotionListener false
        val current = if (rv.scrollState == RecyclerView.SCROLL_STATE_IDLE)
            pageSnap.findSnapView(manager)?.let { rv.getChildAdapterPosition(it) } ?: manager.findFirstVisibleItemPosition()
        else wheelTarget
        wheelTarget = (current + step).coerceIn(0, count - 1)
        rv.smoothScrollToPosition(wheelTarget)
        true
    }

    fun leavePages() {
        host.appsGv.setOnGenericMotionListener(null)
        pagedMode = false
        pageSnap.attachToRecyclerView(null)
        host.appsGv.removeOnScrollListener(pageDotListener)
        host.pageDots.isVisible = false
        pagesKey = null
        host.resetShowing()
        val side = (host.appsGv.width * 0.12f).toInt()
        host.appsGv.setPadding(side, 0, side, 0)
        host.appsGv.layoutManager = GridLayoutManager(context, 7)
    }
}
