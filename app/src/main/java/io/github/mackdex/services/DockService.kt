package io.github.mackdex.services

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent.CanceledException
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import android.content.pm.ActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.graphics.PorterDuff
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.database.ContentObserver
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityWindowInfo
import android.view.ViewGroup
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.GestureDetector
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.SeekBar.OnSeekBarChangeListener
import android.widget.TextClock
import android.widget.TextView
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.core.widget.addTextChangedListener
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import io.github.mackdex.INotificationCallback
import io.github.mackdex.INotificationServiceBridge
import io.github.mackdex.R
import io.github.mackdex.notif.NotificationCenter
import io.github.mackdex.panel.ControlPanel
import io.github.mackdex.activities.LauncherActivity
import io.github.mackdex.activities.LAUNCHER_ACTION
import io.github.mackdex.activities.LAUNCHER_RESUMED
import io.github.mackdex.activities.MainActivity
import io.github.mackdex.adapters.AppActionsAdapter
import io.github.mackdex.adapters.AppAdapter
import io.github.mackdex.desktop.DesktopMode
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.drawer.AppFolder
import io.github.mackdex.drawer.AppFolders
import io.github.mackdex.drawer.FolderAdapter
import io.github.mackdex.drawer.FolderGroup
import io.github.mackdex.adapters.AppAdapter.OnAppClickListener
import io.github.mackdex.adapters.AppShortcutAdapter
import io.github.mackdex.adapters.AppTaskAdapter
import io.github.mackdex.adapters.DisplaysAdapter
import io.github.mackdex.adapters.DockAppAdapter
import io.github.mackdex.adapters.DockAppAdapter.OnDockAppClickListener
import io.github.mackdex.adapters.NotificationAdapter
import io.github.mackdex.adapters.NotificationAdapter.OnNotificationClickListener
import io.github.mackdex.components.NotificationLayout
import io.github.mackdex.db.DBHelper
import io.github.mackdex.dialogs.DockDialog
import io.github.mackdex.dialogs.DockLayoutDialog
import io.github.mackdex.dialogs.NotificationPermissionDialog
import io.github.mackdex.models.Action
import io.github.mackdex.models.App
import io.github.mackdex.models.AppTask
import io.github.mackdex.models.DockApp
import io.github.mackdex.models.WINDOWING_MODE_FREEFORM
import kotlinx.coroutines.delay
import io.github.mackdex.privileged.ShizukuManager
import io.github.mackdex.models.WINDOWING_MODE_FULLSCREEN
import io.github.mackdex.preferences.NAV_LONG_ACTIONS
import io.github.mackdex.receivers.BatteryStatsReceiver
import io.github.mackdex.receivers.SoundEventsReceiver
import io.github.mackdex.utils.NetworkStatus
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.ColorUtils
import io.github.mackdex.utils.ColorUtils.getMainColors
import io.github.mackdex.utils.DeepShortcutManager
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.IconPackUtils
import io.github.mackdex.utils.OnSwipeListener
import io.github.mackdex.utils.Utils
import io.github.mackdex.widgets.HoverInterceptorLayout
import io.github.mackdex.wrappers.ActivityManagerWrapper
import io.github.mackdex.wrappers.BluetoothManagerWrapper
import io.github.mackdex.wrappers.WifiManagerWrapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.UnsupportedEncodingException
import java.net.URLEncoder

const val DOCK_SERVICE_CONNECTED = "service_connected"
const val DOCK_SERVICE_WINDOW_ADDED = "window_added"
const val ACTION_BIND_NOTIFICATION_SERVICE = "bind_notification_service"
const val ACTION_LAUNCH_APP = "launch_app"
const val DRAG_OFF_DP = 70
const val DESKTOP_APP_PINNED = "desktop_app_pinned"
const val DOCK_SERVICE_ACTION = "dock_service_action"

private const val WINDOW_CHANGE_SETTLE_MS = 150L
private const val TOP_BAR_MIN_HEIGHT_DP = 30
private const val FLOATING_DOCK_MARGIN_DP = 8
private const val QS_REOPEN_GUARD_MS = 250L
private const val WINDOW_ANIMATION_MS = 900L
private const val FRONT_TICK_MS = 33L
private const val FLOAT_STABLE_TICKS = 1
private const val FLOAT_FADE_MS = 120L
/** Permission prompts and the like float over an app; the app is the one in front. */
private val SYSTEM_DIALOG_PACKAGES = setOf(
    "com.google.android.permissioncontroller", "com.android.permissioncontroller"
)
private const val FLOATING_MIN_TOP_DP = 40
private const val FRONT_TRACK_MS = 1_400L
/** Ticks with no change after which a tracking burst ends early (about 0.4 s; an open or close animation is shorter). */
private const val FRONT_QUIET_TICKS = 12
private const val FLOATING_TITLE_HEIGHT_DP = 30
private const val BAR_MENU_WIDTH_DP = 250
private const val FLOATING_TITLE_OVERLAP_DP = 20
private const val FLOATING_FRAME_EDGE_DP = 3
private const val WINDOWS_11_ACCENT = 0xFF4CC2FF.toInt()

class DockService : AccessibilityService(), OnSharedPreferenceChangeListener, OnTouchListener,
    OnAppClickListener, OnDockAppClickListener, OnNotificationClickListener {

    private var bluetoothButton: ImageView? = null
    private var wifiButton: ImageView? = null
    private var notificationsLv: RecyclerView? = null
    private var wifiManagerWrapper: WifiManagerWrapper? = null
    private var bluetoothManagerWrapper: BluetoothManagerWrapper? = null
    private var activityManagerWrapper: ActivityManagerWrapper? = null
    private var orientationValue: String = ""
    private var orientation = -1
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var activityManager: ActivityManager
    private lateinit var appsBtn: ImageView
    private lateinit var backBtn: ImageView
    private lateinit var homeBtn: ImageView
    private lateinit var recentBtn: ImageView
    private lateinit var assistBtn: ImageView
    private lateinit var powerBtn: ImageView
    private lateinit var bluetoothBtn: ImageView
    private lateinit var wifiBtn: ImageView
    private lateinit var batteryBtn: TextView
    private lateinit var volumeBtn: ImageView
    private lateinit var pinBtn: ImageView
    private lateinit var notificationBtn: TextView
    private lateinit var searchTv: TextView
    private var topRightCorner: Button? = null
    private var bottomRightCorner: Button? = null
    private var dockHandle: Button? = null
    private var appMenu: LinearLayout? = null
    private lateinit var searchLayout: LinearLayout
    private var powerMenu: LinearLayout? = null
    private var quickSettingsPanel: LinearLayout? = null
    private lateinit var searchEntry: LinearLayout
    private lateinit var dockLayout: RelativeLayout
    private lateinit var windowManager: WindowManager
    private lateinit var appsSeparator: View
    private var appMenuVisible = false
    private val frontAppHandler = Handler(Looper.getMainLooper())

    /** Floating windows parked off screen by minimise, with the place they go back to. */
    private val minimizedWindows = HashMap<Int, Rect>()
    private var windowControls: List<View> = emptyList()

    private var menuAnchor: View? = null
    private var dockLabel: TextView? = null
    private var draggingDockIcon = false

    private val launchpadStore by lazy { io.github.mackdex.launchpad.LaunchpadLayout(context) }
    private var launchpadEntries: List<io.github.mackdex.launchpad.LaunchpadLayout.Entry> = emptyList()
    private var launchpadVersion = 0
    private var folderPopup: View? = null
    private var folderPopupId: String? = null
    private var folderPopupName: EditText? = null

    private fun isFolder(app: App) = app.packageName.startsWith(io.github.mackdex.launchpad.LaunchpadLayout.KEY_PREFIX)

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
        if (appMenuVisible && pagedMode) showLaunchpadPages()
    }

    private fun screenRectOf(view: View): android.graphics.Rect {
        val spot = IntArray(2)
        view.getLocationOnScreen(spot)
        return android.graphics.Rect(spot[0], spot[1], spot[0] + view.width, spot[1] + view.height)
    }

    /** The Launchpad icon under a point, with the place it occupies, or null. */
    private fun launchpadHit(x: Float, y: Float): Pair<App, android.graphics.Rect>? {
        for (p in 0 until appsGv.childCount) {
            val page = appsGv.getChildAt(p) as? RecyclerView ?: continue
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

    private fun showFolderPopup(id: String) {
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
            adapter = AppAdapter(context, group.apps, this@DockService, true, iconPackUtils, launchpadDrag)
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        panel.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val params = Utils.makeWindowParams(dp(560), -2, context, preferSecondaryDisplay)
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

    private fun hideFolderPopup() {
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
        val manager = appsGv.layoutManager as? LinearLayoutManager ?: return
        appsGv.post {
            val view = pageSnap.findSnapView(manager) ?: return@post
            val distance = pageSnap.calculateDistanceToFinalSnap(manager, view) ?: return@post
            if (distance[0] != 0) appsGv.smoothScrollBy(distance[0], 0)
        }
    }

    private var dragGhost: ImageView? = null
    private var dragGhostParams: WindowManager.LayoutParams? = null

    /** Whether a point is over the dock, where a dragged Launchpad icon is dropped to pin it. */
    private fun overDock(rawY: Float) = rawY > screenBounds().height() - dockHeight - Utils.dpToPx(context, 70)

    /** Dragging an app out of Launchpad: a copy of the icon follows the finger; dropping it on the dock pins it. */
    private val launchpadDrag = object : AppAdapter.AppDragListener {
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
            val params = Utils.makeWindowParams(size, size, context, preferSecondaryDisplay)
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
            val width = screenBounds().width()
            val margin = Utils.dpToPx(context, 56)
            val side = if (rawX < margin) -1 else if (rawX > width - margin) 1 else 0
            val now = SystemClock.uptimeMillis()
            if (side == 0 || side != edgeSide) {
                edgeSide = side; edgeSince = now
                return
            }
            if (now - edgeSince >= 650) {
                edgeSince = now
                appsGv.smoothScrollBy(side * appsGv.width, 0)
            }
        }

        override fun onDragMove(rawX: Float, rawY: Float) {
            flipAtEdge(rawX)
            val ghost = dragGhost ?: return
            val params = dragGhostParams ?: return
            params.x = rawX.toInt() - params.width / 2
            params.y = rawY.toInt() - params.height / 2
            windowManager.updateViewLayout(ghost, params)
            if (overDock(rawY)) showDockLabel(getString(R.string.dock_add), rawX.toInt())
            else hideDockLabel()
        }

        override fun onDragEnd(rawX: Float, rawY: Float, cancelled: Boolean) {
            val dropped = app
            app = null
            hideDockLabel()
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
                if (!isFolder(dropped) && pinnedApps.none { it.packageName == dropped.packageName }) {
                    AppUtils.pinApp(context, dropped, AppUtils.DOCK_PINNED_LIST)
                    loadPinnedApps()
                    updateRunningTasks(true)
                }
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
    private var dockDragDy = 0f

    private val dockDragHelper by lazy {
        ItemTouchHelper(object : ItemTouchHelper.Callback() {
            override fun isLongPressDragEnabled() = false
            override fun isItemViewSwipeEnabled() = false
            override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder) =
                makeMovementFlags(
                    if (vh.adapterPosition in 1..pinnedApps.size)
                        ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT or ItemTouchHelper.UP else 0, 0
                )

            override fun onMove(
                rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder
            ): Boolean {
                if (target.adapterPosition !in 1..pinnedApps.size) return false
                (rv.adapter as? DockAppAdapter)?.move(vh.adapterPosition, target.adapterPosition)
                return true
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}

            override fun onChildDraw(
                c: android.graphics.Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
                dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
            ) {
                super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
                if (!isCurrentlyActive) return
                dockDragDy = dY
                if (dY < -Utils.dpToPx(context, DRAG_OFF_DP)) {
                    val spot = IntArray(2)
                    vh.itemView.getLocationOnScreen(spot)
                    showDockLabel(getString(R.string.dock_remove), spot[0] + vh.itemView.width / 2)
                } else hideDockLabel()
            }

            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(vh, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    draggingDockIcon = true
                    dockDragDy = 0f
                    hideDockLabel()
                    magnifier.clear(immediate = true)
                }
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                // Read the icon while it is still where it was dropped.
                val droppedOff = draggingDockIcon && dockDragDy < -Utils.dpToPx(context, DRAG_OFF_DP)
                val dropped = vh.itemView.findViewById<ImageView>(R.id.icon_iv)
                val leaving = if (droppedOff) (rv.adapter as? DockAppAdapter)?.appAt(vh.adapterPosition) else null
                if (leaving != null && dropped != null) magnifier.poof(dropped)
                super.clearView(rv, vh)
                if (!draggingDockIcon) return
                draggingDockIcon = false
                hideDockLabel()
                if (leaving != null) {
                    AppUtils.unpinApp(context, leaving.packageName, AppUtils.DOCK_PINNED_LIST)
                    (rv.adapter as? DockAppAdapter)?.let { ad ->
                        AppUtils.reorderPinned(context, AppUtils.DOCK_PINNED_LIST,
                            ad.packageNames(pinnedApps.size + 1).filter { it != leaving.packageName && it != TERMINAL_KEY })
                    }
                    loadPinnedApps()
                    updateRunningTasks(true)
                    return
                }
                val order = (rv.adapter as? DockAppAdapter)?.packageNames(pinnedApps.size + 1)?.filter { it != TERMINAL_KEY } ?: return
                AppUtils.reorderPinned(context, AppUtils.DOCK_PINNED_LIST, order)
                loadPinnedApps()
                updateRunningTasks(true)
            }
        })
    }

    private val magnifier by lazy {
        DockMagnifier(context, { dockWindowManager() }, { dockInReservedStrip }, { preferSecondaryDisplay })
    }

    /** Every icon of the macOS dock: Finder, Launchpad and the apps. */
    private fun dockIcons(): List<ImageView> {
        val bar = dock ?: return emptyList()
        val icons = ArrayList<ImageView>()
        icons += bar.findViewById<ImageView>(R.id.dock_heart_btn)
        icons += bar.findViewById<ImageView>(R.id.dock_finder_btn)
        icons += appsBtn
        for (index in 0 until tasksGv.childCount)
            tasksGv.getChildAt(index).findViewById<ImageView>(R.id.icon_iv)?.let { icons += it }
        return icons
    }
    private var dockLabelParams: WindowManager.LayoutParams? = null
    private var floatingFrame: View? = null
    private var floatingFrameBottom = 0
    private var lastFloatBounds: Rect? = null
    private var floatStableTicks = 0
    private var floatingFrameParams: WindowManager.LayoutParams? = null

    /** The top title bar of a maximised app in the taskbar layouts. */
    private var titleBar: View? = null

    /** The title bar that rides on a floating window, and whether it is being dragged. */
    private var floatingBar: View? = null
    private var floatingBarParams: WindowManager.LayoutParams? = null
    private var draggingFloatingBar = false
    private var systemMenu: View? = null
    private var systemMenuHiddenAt = 0L
    private var drawerApps: List<App> = emptyList()
    private var drawerGroups: List<FolderGroup> = emptyList()
    private var openFolder: AppFolder? = null
    private var drawerShowing: Any? = null
    private lateinit var folderHeader: View
    private lateinit var folderTitleTv: TextView
    private var powerMenuVisible = false
    private var isPinned = false
    private var quickSettingsPanelVisible = false
    private var systemApp = false
    private var preferSecondaryDisplay = false
    private lateinit var dockLayoutParams: WindowManager.LayoutParams
    private lateinit var searchEt: EditText
    private lateinit var tasksGv: RecyclerView
    private lateinit var favoritesGv: RecyclerView
    private lateinit var appsGv: RecyclerView
    private lateinit var pageDots: LinearLayout
    private var pagedMode = false
    private val pageSnap = androidx.recyclerview.widget.PagerSnapHelper()
    private lateinit var wifiManager: WifiManager
    private lateinit var batteryReceiver: BatteryStatsReceiver
    private lateinit var soundEventsReceiver: SoundEventsReceiver
    private lateinit var gestureDetector: GestureDetector
    private lateinit var db: DBHelper
    private lateinit var dockHandler: Handler
    private var dock: HoverInterceptorLayout? = null
    private var topBar: View? = null
    private var topBarTitle: TextView? = null
    private var controlPanel: ControlPanel? = null
    private var notificationCenter: NotificationCenter? = null
    private var topBarHeight = 0
    private var quickSettingsHiddenAt = 0L
    private var lockStateReceiver: BroadcastReceiver? = null
    private var navModeObserver: ContentObserver? = null
    @Volatile private var serviceStopped = false
    /**
     * Number settings are stored as text the user typed. A value that is empty or not a number
     * must never stop the shell from starting, so it falls back to the default instead.
     */
    private fun prefInt(key: String, default: Int): Int =
        sharedPreferences.getString(key, null)?.trim()?.toIntOrNull() ?: default

    private fun prefFloat(key: String, default: Float): Float =
        sharedPreferences.getString(key, null)?.trim()?.toFloatOrNull() ?: default

    /**
     * The panels that are only built when first used (Task View, Spotlight, the clipboard and so
     * on) each leave a way to close them here, so a rebuild or the end of the service takes down
     * the ones that exist without building the others just to close them.
     */
    private val panelClosers = ArrayList<() -> Unit>()
    private fun <T> T.closedWith(close: (T) -> Unit): T = also { panel -> panelClosers += { close(panel) } }

    /** Every coroutine the service starts; cancelled in onDestroy so none acts on a stopped service. */
    private val serviceScope = kotlinx.coroutines.MainScope()
    /** Runs when the helper process comes up; removed again in onDestroy so the service is not kept alive by it. */
    private val engineReadyListener: () -> Unit = { dockHandler.post { if (!serviceStopped) initWrappers() } }

    /** Bar + Dock: system items live in a top bar and the bottom dock holds apps only. */
    private val barDockLayout: Boolean
        get() = shellLayout == ShellLayout.BAR_DOCK
    private val shellLayout: ShellLayout
        get() = ShellLayout.from(sharedPreferences)

    /** With gesture navigation the Back, Home and Recents buttons only take up room. */
    private val gestureNavigation: Boolean
        get() = Settings.Secure.getInt(contentResolver, "navigation_mode", 0) == 2

    /**
     * With button navigation Android keeps a strip at the bottom of the screen free of
     * app content. In Bar + Dock the dock moves into that strip, covering the buttons, so
     * apps end above the dock instead of running underneath it. Zero when there is no strip.
     */
    private val reservedDockHeight: Int
        get() = if (!gestureNavigation) DeviceUtils.getNavBarHeight(context) else 0
    private var dockInReservedStrip = false

    /** The dock is an accessibility overlay while it sits in the reserved strip. */
    private fun dockWindowManager() =
        if (dockInReservedStrip) topBarWindowManager() else windowManager

    /** Shows the name of the dock item at screen position [pointerX], or hides the label. */
    private fun updateDockLabel(pointerX: Int) {
        val bar = dock ?: return
        val spot = IntArray(2)
        fun covers(view: View): Boolean {
            if (!view.isShown) return false
            view.getLocationOnScreen(spot)
            return pointerX >= spot[0] && pointerX < spot[0] + view.width
        }
        val finder = bar.findViewById<View>(R.id.dock_finder_btn)
        val heart = bar.findViewById<View>(R.id.dock_heart_btn)
        var name: CharSequence? = null
        var target: View? = null
        if (covers(heart)) {
            name = getString(R.string.support_mackdex); target = heart
        } else if (covers(finder)) {
            name = getString(R.string.desktop_title); target = finder
        } else if (covers(appsBtn)) {
            name = getString(R.string.dock_launchpad); target = appsBtn
        } else for (index in 0 until tasksGv.childCount) {
            val child = tasksGv.getChildAt(index)
            if (!covers(child)) continue
            val app = (tasksGv.adapter as? DockAppAdapter)
                ?.appAt(tasksGv.getChildAdapterPosition(child)) ?: break
            name = appLabel(app.packageName).ifEmpty { app.name }
            target = child
            break
        }
        if (name == null || target == null) return hideDockLabel()
        target.getLocationOnScreen(spot)
        showDockLabel(name, spot[0] + target.width / 2)
    }

    @SuppressLint("InflateParams")
    private fun showDockLabel(name: CharSequence, centreX: Int) {
        val label = dockLabel ?: TextView(context).also { created ->
            created.setBackgroundResource(R.drawable.menu_glass)
            created.setTextColor(0xF2FFFFFF.toInt())
            created.textSize = 12.5f
            val side = Utils.dpToPx(context, 10)
            val edge = Utils.dpToPx(context, 5)
            created.setPadding(side, edge, side, edge)
            val params = Utils.makeWindowParams(-2, -2, context, preferSecondaryDisplay)
            params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            dockLabelParams = params
            windowManager.addView(created, params)
            dockLabel = created
        }
        val params = dockLabelParams ?: return
        if (label.text == name && params.x == centreX - screenBounds().width() / 2) return
        label.text = name
        params.x = centreX - screenBounds().width() / 2
        // Clear of the swollen icons when magnification is on.
        val lift = if (barDockLayout && sharedPreferences.getBoolean("dock_magnification", true)) 36 else 0
        params.y = dockHeight + Utils.dpToPx(context, 8 + lift)
        windowManager.updateViewLayout(label, params)
    }

    private fun hideDockLabel() {
        val label = dockLabel ?: return
        dockLabel = null
        dockLabelParams = null
        try {
            windowManager.removeViewImmediate(label)
        } catch (e: IllegalArgumentException) {
            Log.w("MackDex/Dock", "Dock label was already gone", e)
        }
    }

    /** Bar + Dock: Finder first, then Launchpad, a divider, and the apps. */
    private fun applyMacDockStyle() {
        if (!barDockLayout) return
        val bar = dock ?: return
        val finder = bar.findViewById<ImageView>(R.id.dock_finder_btn)
        // The heart comes first, before Finder, as a white app tile with a red heart.
        bar.findViewById<ImageView>(R.id.dock_heart_btn).apply {
            (parent as? LinearLayout)?.let { it.removeView(this); it.addView(this, 0) }
            isVisible = true
            setBackgroundResource(R.drawable.support_tile_bg)
            val pad = Utils.dpToPx(context, 6); setPadding(pad, pad, pad, pad)
            contentDescription = getString(R.string.support_mackdex)
            setOnClickListener { openAccount(4) }
        }
        val target = finderPackage
        finder.isVisible = target != null
        if (target != null) {
            finder.setImageDrawable(
                try {
                    packageManager.getApplicationIcon(target)
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            )
            finder.contentDescription = getString(R.string.desktop_title)
            finder.setOnClickListener {
                if (finderPackage?.let { minimizeIfInFront(it) } != true) openFiles()
            }
        }
        bar.findViewById<View>(R.id.dock_separator).isVisible = true
        if (sharedPreferences.getString("menu_icon_uri", "default") == "default")
            appsBtn.setImageResource(R.drawable.ic_launchpad)
    }

    /**
     * Dresses the bottom bar for the layout it stands in for. The parts are the same in
     * every layout; what changes is which of them show and how they are drawn.
     */
    private fun applyTaskbarStyle() {
        val layout = shellLayout
        if (layout == ShellLayout.BAR_DOCK) return
        val bar = dock ?: return
        val windows = layout == ShellLayout.CENTERED || layout == ShellLayout.CLASSIC
        val searchBtn = bar.findViewById<View>(R.id.dock_search_btn)
        val searchBox = bar.findViewById<View>(R.id.dock_search_box)
        val showDesktop = bar.findViewById<View>(R.id.dock_show_desktop)

        // None of these desktops has Back and Home buttons in its bar; the title bar and
        // the launcher button cover them. The pin button has no job in a reserved strip.
        listOf(backBtn, homeBtn, pinBtn).forEach { it.isVisible = false }
        // The support heart: before the start button on Windows 11, after it on Windows 10, and in
        // ChromeOS it takes the place of the assistant button.
        val navPanel = bar.findViewById<LinearLayout>(R.id.nav_panel)
        val heart = bar.findViewById<ImageView>(R.id.dock_heart_btn)
        navPanel.removeView(heart)
        navPanel.addView(heart, if (layout == ShellLayout.CLASSIC) navPanel.indexOfChild(appsBtn) + 1 else 0)
        heart.isVisible = layout != ShellLayout.SHELF
        // A white app tile with a red heart, like the icons next to it, so it stands out in every layout.
        heart.setBackgroundResource(R.drawable.support_tile_bg)
        Utils.dpToPx(context, 6).let { heart.setPadding(it, it, it, it) }
        heart.contentDescription = getString(R.string.support_mackdex)
        heart.setOnClickListener { openAccount(4) }
        // The slot that held the assistant button: the support heart on ChromeOS, empty elsewhere.
        // (The assistant itself is still on Ctrl+Alt+G and Win+C.)
        assistBtn.isVisible = layout == ShellLayout.SHELF
        if (layout == ShellLayout.SHELF) {
            assistBtn.setImageResource(R.drawable.ic_support_heart)
            assistBtn.contentDescription = getString(R.string.support_mackdex)
            assistBtn.clearColorFilter()
            assistBtn.setBackgroundResource(R.drawable.support_circle_bg)
            Utils.dpToPx(context, 8).let { assistBtn.setPadding(it, it, it, it) }
        }
        recentBtn.isVisible = windows
        if (sharedPreferences.getString("menu_icon_uri", "default") == "default") {
            appsBtn.setImageResource(
                if (windows) R.drawable.ic_start_tiles else R.drawable.ic_launcher_circle
            )
            if (layout.isWindows || layout == ShellLayout.SHELF) {
                // Windows and ChromeOS: the MackDex M in place of the four-pane logo.
                appsBtn.setImageResource(R.drawable.ic_mackdex_logo)
                appsBtn.clearColorFilter()
                appsBtn.setPadding(0, 0, 0, 0)
                appsBtn.scaleType = ImageView.ScaleType.FIT_CENTER
            } else appsBtn.clearColorFilter()
        }
        // Windows 11 shows a rounded search pill, Windows 10 a wide box; the shelf and macOS have neither.
        searchBtn.isVisible = false
        searchBox.isVisible = windows
        (searchBox as TextView).apply {
            val pill = layout == ShellLayout.CENTERED
            setBackgroundResource(if (pill) R.drawable.search_pill_win11 else R.drawable.search_box_bg)
            text = getString(if (pill) R.string.search else R.string.taskbar_search_hint)
            layoutParams = layoutParams.apply { width = Utils.dpToPx(context, if (pill) 176 else 230); height = Utils.dpToPx(context, if (pill) 36 else 32) }
            val icon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_search)?.mutate()
            icon?.setTint(0xFFFFFFFF.toInt())
            val size = Utils.dpToPx(context, 16)
            icon?.setBounds(0, 0, size, size)
            setCompoundDrawablesRelative(if (pill) icon else null, null, null, null)
            compoundDrawablePadding = Utils.dpToPx(context, 10)
        }
        searchBtn.setOnClickListener { toggleAppMenu() }
        searchBox.setOnClickListener { toggleAppMenu() }
        val weatherBtn = bar.findViewById<View>(R.id.dock_weather)
        weatherBtn.isVisible = layout == ShellLayout.CENTERED
        weatherBtn.setOnClickListener { toggleWidgetBoard() }
        if (layout == ShellLayout.CENTERED) updateWeatherButton()
        showDesktop.isVisible = windows
        showDesktop.setOnClickListener { performGlobalAction(GLOBAL_ACTION_HOME) }

        if (windows) {
            // Task View in place of Recents, a flat tray, and a two-line clock.
            recentBtn.setImageResource(R.drawable.ic_task_view)
            recentBtn.setBackgroundResource(R.drawable.win_btn_bg)
            val inset = Utils.dpToPx(context, 4)
            recentBtn.setPadding(inset, inset, inset, inset)
            statusArea.background = null
            dateTv.format12Hour = "h:mm a\nd/M/yyyy"
            dateTv.format24Hour = "HH:mm\nd/M/yyyy"
            dateTv.isSingleLine = false
            dateTv.setLines(2)
            dateTv.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            dateTv.textSize = 11f
        } else {
            // The shelf keeps its status in pills at the right.
            dateTv.format12Hour = "h:mm"
            dateTv.format24Hour = "HH:mm"
            dateTv.setBackgroundResource(R.drawable.search_background)
            val side = Utils.dpToPx(context, 12)
            val edge = Utils.dpToPx(context, 6)
            dateTv.setPadding(side, edge, side, edge)
        }
    }

    /** How far the panels sit from the edge they hang off: the top bar, or the taskbar. */
    private fun panelOffset() = if (barDockLayout) topBarHeight else dockHeight
    private lateinit var bluetoothManager: BluetoothManager
    private lateinit var pinnedApps: ArrayList<App>
    private lateinit var dateTv: TextClock
    private var maxApps = 0
    private var maxAppsLandscape = 0
    private lateinit var context: Context
    private var tasks: ArrayList<AppTask> = ArrayList()
    private var lastUpdate: Long = 0
    private var dockHeight: Int = 0
    private lateinit var handleLayoutParams: WindowManager.LayoutParams
    private lateinit var launcherApps: LauncherApps
    private lateinit var displayManager: DisplayManager
    private lateinit var displayListener: DisplayManager.DisplayListener
    private lateinit var keyguardManager: KeyguardManager
    private var iconPackUtils: IconPackUtils? = null
    private var notificationBridge: INotificationServiceBridge? = null
    private lateinit var connectivityManager: ConnectivityManager
    private var notificationLayout: NotificationLayout? = null
    private lateinit var statusArea: LinearLayout
    override fun onCreate() {
        super.onCreate()
        db = DBHelper(this)
        activityManager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this)
        sharedPreferences.registerOnSharedPreferenceChangeListener(this)
        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        connectivityManager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        keyguardManager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        launcherApps = getSystemService(LAUNCHER_APPS_SERVICE) as LauncherApps
        dockHandler = Handler(Looper.getMainLooper())
        if (sharedPreferences.getString("icon_pack", "")!!.isNotEmpty()) {
            iconPackUtils = IconPackUtils(this)
        }
        // Window, Wi-Fi and Bluetooth control go through MackDex's own helper
        initWrappers()
        // MackDex's own helper: start it in the background when the built-in adb connection is available.
        io.github.mackdex.engine.Engine.addReadyListener(engineReadyListener)
        io.github.mackdex.engine.Engine.startWithRetry(applicationContext)
    }

    private fun destroyWrappers() {
        activityManagerWrapper = null
        wifiManagerWrapper = null
        bluetoothManagerWrapper = null
    }

    private fun initWrappers() {
        if (DeviceUtils.hasShizukuPermission()) {
            try {
                activityManagerWrapper = ActivityManagerWrapper()
                wifiManagerWrapper = WifiManagerWrapper()
                bluetoothManagerWrapper = BluetoothManagerWrapper()
            } catch (e: Exception) {
                Log.e(packageName, e.toString())
            }
        }
    }

    override fun onServiceConnected() {
        serviceStopped = false
        super.onServiceConnected()
        for (delay in longArrayOf(800, 3_000, 8_000)) frontAppHandler.postDelayed({ checkDesktopNow() }, delay)
        Utils.startupTime = System.currentTimeMillis()
        Handler(Looper.getMainLooper()).post { if (!serviceStopped) { clipboardStarted = true; clipboardHistory.start() } }
        systemApp = AppUtils.isSystemApp(this, packageName)
        maxApps = prefInt("max_running_apps", 10)
        maxAppsLandscape = prefInt("max_running_apps_landscape", 10)
        preferSecondaryDisplay = sharedPreferences.getBoolean("prefer_last_display", false)
        createViews()

        //Listen for launcher messages
        ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            init { ownReceivers += this }
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getStringExtra("action")) {
                    LAUNCHER_RESUMED -> { pinDock(); screenSnip.hide() }
                    io.github.mackdex.activities.LAUNCHER_HOME -> screenSnip.hide()
                    ACTION_LAUNCH_APP -> launchApp(
                        intent.getStringExtra("mode"),
                        intent.getStringExtra("app")!!
                    )
                }
            }
        }, IntentFilter(LAUNCHER_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)

        //Tell the launcher the service has connected
        sendBroadcast(
            Intent(DOCK_SERVICE_ACTION)
                .setPackage(packageName)
                .putExtra("action", DOCK_SERVICE_CONNECTED)
        )

        //Register receivers
        ContextCompat.registerReceiver(
            this, object : BroadcastReceiver() {
                override fun onReceive(p1: Context, intent: Intent) {
                    when (intent.getStringExtra("action")) {
                        NOTIFICATION_SERVICE_CONNECTED -> {
                            bindNotificationService()
                        }
                    }
                }
            }, IntentFilter(NOTIFICATION_SERVICE_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        soundEventsReceiver = SoundEventsReceiver()
        val soundEventsFilter = IntentFilter()
        soundEventsFilter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        soundEventsFilter.addAction(Intent.ACTION_POWER_CONNECTED)
        ContextCompat.registerReceiver(
            this,
            soundEventsReceiver,
            soundEventsFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        val wallpaperReceiver = object : BroadcastReceiver() {
            override fun onReceive(p1: Context, intent: Intent) {
                applyTheme()
            }
        }
        ownReceivers += wallpaperReceiver
        ContextCompat.registerReceiver(
            this, wallpaperReceiver, IntentFilter(Intent.ACTION_WALLPAPER_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val filter = IntentFilter(Intent.ACTION_PACKAGE_FULLY_REMOVED)
        filter.addDataScheme("package")
        val removedReceiver = object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?
            ) {
                loadPinnedApps()
                updateRunningTasks()
            }
        }
        ownReceivers += removedReceiver
        ContextCompat.registerReceiver(this, removedReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                Log.e(packageName, "Display added $displayId")
                if (preferSecondaryDisplay)
                    restartUI()
            }

            override fun onDisplayRemoved(displayId: Int) {
                Log.e(packageName, "Display removed $displayId")
                if (preferSecondaryDisplay) {
                    restartUI()
                }
            }

            override fun onDisplayChanged(displayId: Int) {
            }
        }

        displayManager.registerDisplayListener(displayListener, null)

        batteryReceiver = BatteryStatsReceiver(
            context,
            batteryBtn,
            sharedPreferences.getBoolean("show_battery_level$orientationValue", false)
        )
        updateBatteryBtn()
        ContextCompat.registerReceiver(
            this, batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            init { ownReceivers += this }
            override fun onReceive(p0: Context?, p1: Intent?) {
                updateWiFiStatus()
            }

        }, IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)

        ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            init { ownReceivers += this }
            override fun onReceive(p0: Context?, p1: Intent?) {
                updateBluetoothStatus()
            }

        }, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)

        connectivityManager.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(
                NetworkCapabilities.TRANSPORT_WIFI
            ).build(), wifiNetworkCallback
        )


        bindNotificationService()

        //Play startup sound
        DeviceUtils.playEventSound(this, "startup_sound")

        //Show the dock
        if (sharedPreferences.getBoolean("pin_dock", true))
            pinDock()
        else
            Toast.makeText(context, R.string.start_message, Toast.LENGTH_LONG).show()

    }

    private fun getAppActions(app: App): ArrayList<Action> {
        val actions = ArrayList<Action>()
        if (DeepShortcutManager.hasHostPermission(context)) {
            if (!DeepShortcutManager.getShortcuts(app.packageName, context).isNullOrEmpty())
                actions.add(Action(R.drawable.ic_shortcuts, getString(R.string.shortcuts)))
        }
        actions.add(Action(R.drawable.ic_manage, getString(R.string.manage)))
        actions.add(Action(R.drawable.ic_launch_mode, getString(R.string.open_as)))
        if (DeviceUtils.getDisplays(this).size > 1)
            actions.add(Action(R.drawable.ic_add_to_desktop, getString(R.string.launch_in)))
        if (AppUtils.isPinned(context, app, AppUtils.PINNED_LIST))
            actions.add(Action(R.drawable.ic_remove_favorite, getString(R.string.remove)))
        if (getPinActions(app).isNotEmpty())
            actions.add(Action(R.drawable.ic_pin, getString(R.string.add_to)))
        if (AppFolders.isEnabled(sharedPreferences))
            actions.add(Action(R.drawable.ic_folder, getString(R.string.move_to_folder)))

        return actions
    }

    private fun getDockAppActions(app: DockApp): ArrayList<Action> {
        val actions = ArrayList<Action>()
        if (AppUtils.isPinned(this, app, AppUtils.DOCK_PINNED_LIST)) {
            actions.add(Action(R.drawable.ic_unpin, getString(R.string.unpin)))
            actions.add(Action(R.drawable.ic_arrow_right, getString(R.string.move)))
        } else
            actions.add(Action(R.drawable.ic_pin, getString(R.string.pin)))

        if (app.tasks.isNotEmpty() && app.tasks[0].id != -1 && DeviceUtils.hasShizukuPermission()) {
            if (app.tasks[0].windowingMode == WINDOWING_MODE_FREEFORM) {
                actions.add(Action(R.drawable.ic_launch_mode, getString(R.string.resize)))
                actions.add(Action(R.drawable.ic_snap_top, getString(R.string.snap)))
            }
            actions.add(Action(R.drawable.ic_close, getString(R.string.close)))
        }
        return actions
    }

    private fun getPinActions(app: App): ArrayList<Action> {
        val actions = ArrayList<Action>()
        if (!AppUtils.isPinned(context, app, AppUtils.PINNED_LIST))
            actions.add(Action(R.drawable.ic_add_favorite, getString(R.string.favorites)))
        if (!AppUtils.isPinned(context, app, AppUtils.DESKTOP_LIST))
            actions.add(Action(R.drawable.ic_add_to_desktop, getString(R.string.desktop)))
        if (!AppUtils.isPinned(context, app, AppUtils.DOCK_PINNED_LIST))
            actions.add(Action(R.drawable.ic_pin, getString(R.string.dock)))

        return actions
    }

    /**
     * Clicking the dock icon of the app in front minimises it, like the minus button; the
     * next click brings it back. True when the click was used up that way.
     */
    private fun minimizeIfInFront(target: String): Boolean {
        if (frontAppPackage() != target) return false
        minimizeFrontApp()
        return true
    }

    override fun onDockAppClicked(app: DockApp, anchor: View) {
        if (app.packageName == TERMINAL_KEY) { onTerminalClicked(); return }
        if (minimizeIfInFront(app.packageName)) return
        if (app.tasks.isEmpty()) {
            magnifier.clear(immediate = true)
            anchor.findViewById<ImageView>(R.id.icon_iv)?.let { magnifier.bounce(it) }
        }
        restoreMinimized(app.packageName)
        val tasks = app.tasks
        if (tasks.size == 1) {
            val taskId = tasks[0].id
            if (taskId == -1)
                launchApp(null, app.packageName)
            else
                activityManager.moveTaskToFront(taskId, 0)
        } else if (tasks.size > 1) {
            val view = LayoutInflater.from(context).inflate(R.layout.task_list, null)
            val layoutParams = Utils.makeWindowParams(-2, -2, context, preferSecondaryDisplay)
            ColorUtils.applyMainColor(context, sharedPreferences, view)
            layoutParams.gravity = Gravity.BOTTOM or Gravity.START
            layoutParams.flags = (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
            layoutParams.y = Utils.dpToPx(context, 2) + dockHeight
            val location = IntArray(2)
            anchor.getLocationOnScreen(location)
            layoutParams.x = location[0]
            view.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE) {
                    windowManager.removeView(view)
                }
                false
            }
            val tasksLv = view.findViewById<ListView>(R.id.tasks_lv)
            tasksLv.adapter = AppTaskAdapter(context, tasks)
            tasksLv.setOnItemClickListener { adapterView, _, position, _ ->
                activityManager.moveTaskToFront(
                    (adapterView.getItemAtPosition(position) as AppTask).id, 0
                )
                windowManager.removeView(view)
            }
            windowManager.addView(view, layoutParams)
        } else launchApp(getDefaultLaunchMode(app.packageName), app.packageName)
        if (getDefaultLaunchMode(app.packageName) == "fullscreen") {
            if (isPinned && sharedPreferences.getBoolean("auto_unpin", true)) {
                unpinDock()
            }
        } else {
            if (!isPinned && sharedPreferences.getBoolean("auto_pin", true)) {
                pinDock()
            }
        }
    }

    override fun onDockAppLongClicked(app: DockApp, view: View) {
        if (app.packageName == TERMINAL_KEY) return
        showDockAppContextMenu(app, view)
    }

    override fun onAppClicked(app: App, item: View) {
        if (isFolder(app)) {
            showFolderPopup(app.packageName.removePrefix(io.github.mackdex.launchpad.LaunchpadLayout.KEY_PREFIX))
            return
        }
        hideFolderPopup()
        if (app.packageName == "$packageName.calc") {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("results", app.name))
            Toast.makeText(context, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
        } else launchApp(null, app.packageName, null, app)
    }

    override fun onAppLongClicked(app: App, view: View) {
        if (dragGhost != null || isFolder(app) || SystemClock.uptimeMillis() - lastDragEndAt < 600) return
        if (app.packageName != "$packageName.calc") {
            showAppContextMenu(app, view)
        }
    }

    /**
     * HyperOS (and some other launchers) keep their own home screen at the bottom of the home
     * task, with MackDex's desktop on top. When the desktop is closed or dies, or the system
     * resets the home task, the device's own launcher shows through while the taskbar is still
     * up. Desktop mode means MackDex is the home screen, so when another launcher stays in front
     * for a moment the desktop is brought back. Recents is not affected: it is shown by the
     * launcher's own overlay, not as a new window of the home activity staying in front.
     */
    private var frontWindowPackage = ""
    private var frontWindowClass = ""
    private var lastDesktopRestoreAt = 0L
    private val desktopWatchdog = Runnable {
        val stockHome = launcherPackages.contains(frontWindowPackage) && frontWindowPackage != packageName
        if (!stockHome || serviceStopped || !DesktopMode.isOn(this)) return@Runnable
        val now = SystemClock.uptimeMillis()
        // Do not fight the system: at most a few restores in quick succession.
        if (now - lastDesktopRestoreAt < 1500) return@Runnable
        lastDesktopRestoreAt = now
        Log.w("MackDex/Desktop", "Stock launcher $frontWindowClass in front during desktop mode; restoring the desktop")
        try {
            startActivity(
                Intent(this, LauncherActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        } catch (e: Exception) {
            Log.w("MackDex/Desktop", "Could not restore the desktop", e)
        }
    }

    /**
     * The service can start while the device's own launcher is already in front (after the app
     * was killed and restarted), and then no window event will ever announce it. So look once
     * when the service connects, and again a little later.
     */
    private fun checkDesktopNow() {
        if (serviceStopped || !DesktopMode.isOn(this)) return
        val top = try {
            windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .mapNotNull { it.root?.packageName?.toString() }
                .firstOrNull { !it.contains("systemui") && !it.contains("inputmethod") }
        } catch (e: Exception) { null } ?: return
        if (launcherPackages.contains(top) && top != packageName) {
            frontWindowPackage = top
            frontWindowClass = "(found at start)"
            frontAppHandler.removeCallbacks(desktopWatchdog)
            frontAppHandler.post(desktopWatchdog)
        }
    }

    private fun watchDesktop(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // Only real activity windows change the answer; the status bar and keyboards do not.
        if (pkg.contains("systemui") || pkg.contains("inputmethod")) return
        frontWindowPackage = pkg
        frontWindowClass = event.className?.toString().orEmpty()
        frontAppHandler.removeCallbacks(desktopWatchdog)
        if (launcherPackages.contains(pkg) && pkg != packageName) frontAppHandler.postDelayed(desktopWatchdog, 900)
    }

    /** True for the task that holds the desktop: closing it would only expose the stock launcher. */
    private fun isDesktopTask(task: ActivityManager.RunningTaskInfo) =
        task.topActivity?.className.orEmpty().endsWith("LauncherActivity") && task.topActivity?.packageName == packageName ||
            task.baseActivity?.packageName?.let { it in launcherPackages && it != packageName } == true

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        io.github.mackdex.utils.ServiceHealth.lastEventAt = SystemClock.uptimeMillis()
        watchDesktop(event)
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            || event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) scheduleFrontAppRefresh()
        // A panel or menu opening closes the desktop's right-click menu.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
            event.windowChanges and AccessibilityEvent.WINDOWS_CHANGE_ADDED != 0
        ) sendBroadcast(Intent(DOCK_SERVICE_ACTION).setPackage(packageName).putExtra("action", DOCK_SERVICE_WINDOW_ADDED))
        if (!isPinned)
            return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            if (event.windowChanges.and(AccessibilityEvent.WINDOWS_CHANGE_REMOVED) == AccessibilityEvent.WINDOWS_CHANGE_REMOVED ||
                event.windowChanges.and(
                    AccessibilityEvent.WINDOWS_CHANGE_ADDED
                ) == AccessibilityEvent.WINDOWS_CHANGE_ADDED
            )
                scheduleRunningTasksUpdate()
        } else if (sharedPreferences.getBoolean(
                "custom_toasts",
                false
            ) && event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED && event.parcelableData !is Notification && event.text.isNotEmpty()
        ) {
            val text = event.text[0].toString()
            val app = event.packageName.toString()
            showToast(app, text)
        }
    }

    private fun showToast(app: String, text: String) {
        val layoutParams = Utils.makeWindowParams(-2, -2, context, preferSecondaryDisplay)
        layoutParams.gravity = Gravity.BOTTOM or Gravity.CENTER
        layoutParams.y = dock!!.measuredHeight + Utils.dpToPx(context, 4)
        val toast = LayoutInflater.from(context).inflate(R.layout.toast, null)
        ColorUtils.applyMainColor(context, sharedPreferences, toast)
        val textTv = toast.findViewById<TextView>(R.id.toast_tv)
        val iconIv = toast.findViewById<ImageView>(R.id.toast_iv)
        textTv.text = text
        val notificationIcon = AppUtils.getAppIcon(context, app)
        iconIv.setImageDrawable(notificationIcon)
        ColorUtils.applyColor(iconIv, ColorUtils.getDrawableDominantColor(notificationIcon))
        toast.alpha = 0f
        toast.animate().alpha(1f).setDuration(250).interpolator = AccelerateDecelerateInterpolator()
        Handler(Looper.getMainLooper()).postDelayed({
            toast.animate().alpha(0f).setDuration(400)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        windowManager.removeView(toast)
                    }
                })
        }, 5000)
        windowManager.addView(toast, layoutParams)
    }

    private var banner: View? = null
    private val bannerHandler = Handler(Looper.getMainLooper())
    private val bannerHide = Runnable { hideNotificationBanner(true) }

    /** The banner a Mac slides in at the top right when a notification arrives. */
    private fun showNotificationBanner(sbn: StatusBarNotification) {
        if (serviceStopped) return
        if (!sharedPreferences.getBoolean("notification_banners", true)) return
        val n = sbn.notification
        if (sbn.packageName == packageName || keyguardManager.isKeyguardLocked) return
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY) != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        hideNotificationBanner(false)
        val card = LayoutInflater.from(context).inflate(R.layout.notification_card, null)
        card.findViewById<TextView>(R.id.notification_app_tv).text = appLabel(sbn.packageName)
        card.findViewById<TextView>(R.id.notification_title_tv).text = title
        card.findViewById<TextView>(R.id.notification_text_tv).text = text
        card.findViewById<ImageView>(R.id.notification_icon_iv).setImageDrawable(AppUtils.getAppIcon(context, sbn.packageName))
        card.findViewById<View>(R.id.notification_actions_layout).visibility = View.GONE
        card.setOnClickListener {
            hideNotificationBanner(false)
            try {
                n.contentIntent?.send()
            } catch (_: Exception) {
            }
        }
        val params = Utils.makeWindowParams(Utils.dpToPx(context, 360), -2, context, preferSecondaryDisplay)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        // A Mac slides it in under the top bar; Windows and ChromeOS toast it above the taskbar.
        params.gravity = (if (barDockLayout) Gravity.TOP else Gravity.BOTTOM) or Gravity.END
        params.x = Utils.dpToPx(context, 12)
        params.y = (if (barDockLayout) topBarHeight else dockHeight) + Utils.dpToPx(context, 8)
        card.translationX = Utils.dpToPx(context, 380).toFloat()
        card.elevation = Utils.dpToPx(context, 6).toFloat()
        if (shellLayout.hasPanels) card.setBackgroundResource(io.github.mackdex.desktop.WinStyle(shellLayout).panel)
        windowManager.addView(card, params)
        card.animate().translationX(0f).setDuration(280).setInterpolator(AccelerateDecelerateInterpolator()).start()
        banner = card
        bannerHandler.postDelayed(bannerHide, 5000)
    }

    private fun hideNotificationBanner(animate: Boolean) {
        bannerHandler.removeCallbacks(bannerHide)
        val card = banner ?: return
        banner = null
        fun remove() {
            try {
                windowManager.removeViewImmediate(card)
            } catch (_: IllegalArgumentException) {
            }
        }
        if (animate) card.animate().translationX(Utils.dpToPx(context, 380).toFloat()).setDuration(260)
            .withEndAction { remove() }.start()
        else remove()
    }

    override fun onInterrupt() {}

    private val taskHost = object : io.github.mackdex.desktop.TaskView.Host {
            override fun windows(): List<io.github.mackdex.desktop.TaskView.Window> {
                if (activityManagerWrapper == null) initWrappers()
                val tasks = try { activityManagerWrapper?.getRunningTasks(30).orEmpty() } catch (_: Exception) { emptyList() }
                val seen = HashSet<String>()
                return tasks.mapNotNull { task ->
                    val pkg = task.baseActivity?.packageName ?: task.topActivity?.packageName ?: return@mapNotNull null
                    if (pkg == packageName && task.topActivity?.className?.contains("Launcher") == true) return@mapNotNull null
                    if (isLauncher(pkg) || !seen.add(pkg)) return@mapNotNull null
                    io.github.mackdex.desktop.TaskView.Window(task.taskId, pkg, realAppLabel(pkg).toString(), AppUtils.getAppIcon(context, pkg))
                }
            }

            override fun snapshot(taskId: Int) = (try { activityManagerWrapper?.getTaskSnapshot(taskId) } catch (_: Throwable) { null }) ?: windowPicture(taskId)

            override fun switchTo(window: io.github.mackdex.desktop.TaskView.Window) {
                restoreMinimized(window.packageName)
                launchApp(null, window.packageName)
            }

            override fun close(window: io.github.mackdex.desktop.TaskView.Window) {
                try { activityManagerWrapper?.removeTask(window.taskId) } catch (_: Exception) { needsShizukuToast() }
            }
    }

    private val taskView by lazy { io.github.mackdex.desktop.TaskView(context, windowManager, taskHost).closedWith { it.hide() } }
    private var clipboardStarted = false
    private val clipboardHistory by lazy {
        io.github.mackdex.desktop.ClipboardHistory(context, windowManager, { shellLayout }) { pasteIntoFocus(it) }.closedWith { it.hide() }
    }
    private val emojiPicker by lazy {
        io.github.mackdex.desktop.EmojiPicker(context, windowManager, { shellLayout }) { insertIntoFocus(it) }.closedWith { it.hide() }
    }
    private val screenSnip by lazy {
        io.github.mackdex.desktop.ScreenSnip(this, windowManager) { io.github.mackdex.desktop.WinStyle(shellLayout).accent }.closedWith { it.hide() }
    }

    private fun hideFlyouts() {
        if (widgetBoard.isShowing) widgetBoard.hide()
        if (clipboardHistory.isShowing) clipboardHistory.hide()
        if (emojiPicker.isShowing) emojiPicker.hide()
    }

    private fun flyoutBottom() = if (shellLayout.hasTopBar) 0 else dockHeight
    private fun flyoutTop() = if (shellLayout.hasTopBar) topBarHeight else 0

    /** A picture of a window that is on screen, for tasks the system holds no saved picture of (freeform windows). */
    private fun windowPicture(taskId: Int): android.graphics.Bitmap? {
        if (Build.VERSION.SDK_INT < 34) return null
        val pkg = try { activityManagerWrapper?.getRunningTasks(30)?.firstOrNull { it.taskId == taskId }?.let { it.baseActivity?.packageName ?: it.topActivity?.packageName } } catch (_: Throwable) { null } ?: return null
        val window = windows.firstOrNull {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION && it.root?.packageName == pkg
        } ?: return null
        val latch = java.util.concurrent.CountDownLatch(1)
        var result: android.graphics.Bitmap? = null
        takeScreenshotOfWindow(window.id, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(shot: ScreenshotResult) {
                try {
                    result = android.graphics.Bitmap.wrapHardwareBuffer(shot.hardwareBuffer, shot.colorSpace)?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                    shot.hardwareBuffer.close()
                } finally { latch.countDown() }
            }
            override fun onFailure(errorCode: Int) { latch.countDown() }
        })
        latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
        return result
    }

    private val widgetBoard by lazy { io.github.mackdex.desktop.WidgetBoard(context, windowManager) { shellLayout }.closedWith { it.hide() } }

    private fun toggleWidgetBoard() {
        val wasShowing = widgetBoard.isShowing
        hideFlyouts(); controlPanel?.hide(); notificationCenter?.hide(); if (spotlight.isShowing) spotlight.hide()
        if (appMenuVisible) hideAppMenu()
        if (!wasShowing) widgetBoard.show(dockHeight, screenBounds().height())
    }

    /** The weather at the left end of the Windows 11 taskbar; it falls back to a plain Widgets button. */
    private fun updateWeatherButton() {
        val bar = dock ?: return
        if (shellLayout != ShellLayout.CENTERED) return
        val icon = bar.findViewById<ImageView>(R.id.dock_weather_icon)
        val temp = bar.findViewById<TextView>(R.id.dock_weather_temp)
        val text = bar.findViewById<TextView>(R.id.dock_weather_text)
        serviceScope.launch {
            val state = io.github.mackdex.notif.Weather.load(context)
            val now = (state as? io.github.mackdex.notif.Weather.State.Ready)?.forecast?.let { it.current ?: it.hours.firstOrNull() }
            if (now == null) {
                icon.setImageResource(R.drawable.ic_widgets); icon.setColorFilter(0xFFFFFFFF.toInt())
                temp.text = getString(R.string.widgets_title); text.isVisible = false
            } else {
                icon.setImageResource(now.icon)
                icon.setColorFilter(when (now.icon) {
                    R.drawable.ic_weather_clear -> 0xFFFFC83D.toInt()
                    R.drawable.ic_weather_rain -> 0xFF6CB6FF.toInt()
                    R.drawable.ic_night_light -> 0xFFB8B5FF.toInt()
                    else -> 0xFFD0D8E8.toInt()
                })
                temp.text = "${now.temperature}°C"; text.text = now.condition; text.isVisible = true
            }
        }
        dockHandler.removeCallbacks(weatherTick)
        dockHandler.postDelayed(weatherTick, 15 * 60_000L)
    }

    private val weatherTick = Runnable {
        Log.d("MackDex/Weather", "Taskbar weather refresh")
        updateWeatherButton()
    }

    private val TERMINAL_KEY get() = "$packageName.terminal"

    private fun terminalTask(): ActivityManager.RunningTaskInfo? = try {
        if (activityManagerWrapper == null) initWrappers()
        activityManagerWrapper?.getRunningTasks(20).orEmpty().firstOrNull {
            it.topActivity?.className == io.github.mackdex.activities.TerminalActivity::class.java.name
        }
    } catch (e: Exception) { null }

    /** Like any app icon: opens the terminal, minimises it when it is in front, brings it back when it is not. */
    private fun onTerminalClicked() {
        val task = terminalTask()
        if (task == null) { openTerminal(); return }
        // The topmost visible app task is the terminal itself (the keyboard or a toast in front must not hide that).
        val topApp = try {
            activityManagerWrapper?.getRunningTasks(12).orEmpty().firstOrNull { !isDesktopTask(it) && it.baseActivity?.packageName?.contains("systemui") != true }
        } catch (e: Exception) { null }
        val inFront = frontAppPackage() == packageName && topApp?.taskId == task.taskId &&
            !minimizedWindows.containsKey(task.taskId)
        if (inFront) { minimizeTask(task); return }
        restoreMinimized(packageName)
        try { activityManager.moveTaskToFront(task.taskId, 0) } catch (e: Exception) { openTerminal() }
        scheduleFrontAppRefresh()
    }

    private fun openTerminal() = launchApp(null, null, Intent(context, io.github.mackdex.activities.TerminalActivity::class.java))

    /** Opens the account page: 0 Account, 1 About, 2 Contact, 3 Guide, 4 Support. */
    private fun openAccount(tab: Int) {
        launchApp(null, null, io.github.mackdex.activities.AccountActivity.intent(context, tab))
    }

    private fun toggleClipboard() {
        val wasShowing = clipboardHistory.isShowing
        hideFlyouts(); controlPanel?.hide(); notificationCenter?.hide(); if (spotlight.isShowing) spotlight.hide()
        if (appMenuVisible) hideAppMenu()
        val b = screenBounds()
        if (!wasShowing) clipboardHistory.show(flyoutBottom(), flyoutTop(), b.width(), b.height())
    }

    private fun toggleEmoji() {
        val wasShowing = emojiPicker.isShowing
        hideFlyouts(); controlPanel?.hide(); notificationCenter?.hide(); if (spotlight.isShowing) spotlight.hide()
        if (appMenuVisible) hideAppMenu()
        val b = screenBounds()
        if (!wasShowing) emojiPicker.show(flyoutBottom(), flyoutTop(), b.width(), b.height())
    }

    private fun startSnip() {
        hideFlyouts(); controlPanel?.hide(); notificationCenter?.hide()
        if (appMenuVisible) hideAppMenu()
        dockHandler.postDelayed({ screenSnip.start() }, 250)
    }

    private fun focusedField() = rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)

    private fun pasteIntoFocus(text: String) {
        clipboardHistory.setClip(text)
        val node = focusedField()
        if (node?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_PASTE) != true)
            Toast.makeText(context, R.string.clipboard_copied, Toast.LENGTH_SHORT).show()
    }

    private fun insertIntoFocus(text: String) {
        val node = focusedField()
        if (node == null) {
            clipboardHistory.setClip(text)
            Toast.makeText(context, R.string.clipboard_copied, Toast.LENGTH_SHORT).show()
            return
        }
        val current = node.text?.toString().orEmpty()
        val shown = if (node.isShowingHintText) "" else current
        val start = node.textSelectionStart.coerceIn(0, shown.length)
        val end = node.textSelectionEnd.coerceIn(start, shown.length)
        val args = Bundle().apply {
            putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                shown.substring(0, start) + text + shown.substring(end))
        }
        node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        val caret = Bundle().apply {
            putInt(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start + text.length)
            putInt(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, start + text.length)
        }
        node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_SELECTION, caret)
    }

    private val appSwitcher by lazy { io.github.mackdex.desktop.AppSwitcher(context, windowManager, taskHost).closedWith { it.hide() } }

    private fun showAppSwitcher(backwards: Boolean = false) {
        if (appMenuVisible) hideAppMenu()
        if (taskView.isShowing) taskView.hide()
        val bounds = screenBounds()
        val look = when (shellLayout) {
            ShellLayout.CENTERED -> io.github.mackdex.desktop.AppSwitcher.Style.WIN11
            ShellLayout.CLASSIC -> io.github.mackdex.desktop.AppSwitcher.Style.WIN10
            ShellLayout.SHELF -> io.github.mackdex.desktop.AppSwitcher.Style.WIN11
            else -> io.github.mackdex.desktop.AppSwitcher.Style.MAC
        }
        appSwitcher.show(bounds.width(), bounds.height(), backwards, look)
    }

    /** Task View of the layout: Windows cards, Mac Mission Control, or the system's recents on the Shelf. */
    private fun toggleMissionControl() {
        if (appMenuVisible) hideAppMenu()
        val bounds = screenBounds()
        when {
            shellLayout.isWindows -> {
                controlPanel?.hide()
                notificationCenter?.hide()
                taskView.toggle(0, dockHeight, bounds.width(), bounds.height(),
                    io.github.mackdex.desktop.TaskView.Style.WINDOWS, shellLayout == ShellLayout.CENTERED,
                    io.github.mackdex.desktop.WinStyle(shellLayout).accent)
            }
            barDockLayout -> {
                controlPanel?.hide()
                notificationCenter?.hide()
                taskView.toggle(topBarHeight, Utils.dpToPx(context, 84), bounds.width(), bounds.height(),
                    io.github.mackdex.desktop.TaskView.Style.MAC, true, 0xFFFFFFFF.toInt())
            }
            else -> {
                controlPanel?.hide()
                notificationCenter?.hide()
                taskView.toggle(0, dockHeight, bounds.width(), bounds.height(),
                    io.github.mackdex.desktop.TaskView.Style.CHROME, true, 0xFF8AB4F8.toInt())
            }
        }
    }

    /** Tiles the front window to a side of the screen, first making it a floating window if it is full screen. */
    private fun tileFrontApp(mode: String) {
        val task = frontTask() ?: return needsShizukuToast()
        val bounds = AppUtils.makeLaunchBounds(context, mode, dockHeight)
        serviceScope.launch {
            if (!isFloating(task)) {
                if (mode == "maximized") return@launch
                val target = task.baseActivity?.packageName ?: return@launch
                val launcher = packageManager.getLaunchIntentForPackage(target)?.component ?: return@launch
                ShizukuManager.exec(
                    "am start --windowingMode $WINDOWING_MODE_FREEFORM -a android.intent.action.MAIN " +
                            "-c android.intent.category.LAUNCHER -n ${launcher.flattenToShortString()}"
                )
                delay(450)
            }
            try {
                activityManagerWrapper?.resizeTask(task.taskId, bounds)
            } catch (e: Exception) {
                Log.w("MackDex/Window", "Could not tile task ${task.taskId}", e)
                needsShizukuToast()
            }
            scheduleFrontAppRefresh()
        }
    }

    /** The shortcuts of a Mac keyboard, with Meta (the Windows key) as Command. True when used. */
    /** Windows keys: Win+D/E/L/A/N/S/I/Tab, Win+arrows to snap, Alt+F4 to close. */
    private var searchKeyAlone = false

    /** ChromeOS shortcuts: Search key opens the launcher; Alt+[ / ] snap; Shift+Esc and F5 show overview; Ctrl+Shift+L locks. */
    private fun handleChromeKeys(event: KeyEvent, down: Boolean): Boolean {
        val key = event.keyCode
        val isMeta = key == KeyEvent.KEYCODE_META_LEFT || key == KeyEvent.KEYCODE_META_RIGHT
        if (isMeta) {
            if (down && event.repeatCount == 0) searchKeyAlone = true
            if (!down && searchKeyAlone) { searchKeyAlone = false; toggleAppMenu() }
            return false
        }
        if (down) searchKeyAlone = false
        if (!down || event.repeatCount != 0) return false
        when {
            event.isAltPressed && key == KeyEvent.KEYCODE_LEFT_BRACKET -> tileFrontApp("tiled-left")
            event.isAltPressed && key == KeyEvent.KEYCODE_RIGHT_BRACKET -> tileFrontApp("tiled-right")
            event.isAltPressed && key == KeyEvent.KEYCODE_EQUALS -> tileFrontApp("maximized")
            event.isShiftPressed && key == KeyEvent.KEYCODE_ESCAPE -> toggleMissionControl()
            key == KeyEvent.KEYCODE_F5 && !event.isCtrlPressed -> toggleMissionControl()
            event.isCtrlPressed && event.isShiftPressed && key == KeyEvent.KEYCODE_L -> lockScreen()
            event.isCtrlPressed && event.isShiftPressed && key == KeyEvent.KEYCODE_F5 -> startSnip()
            event.isMetaPressed && key == KeyEvent.KEYCODE_V -> toggleClipboard()
            event.isMetaPressed && key == KeyEvent.KEYCODE_PERIOD -> toggleEmoji()
            else -> return false
        }
        return true
    }

    private fun handleWindowsKeys(event: KeyEvent): Boolean {
        val key = event.keyCode
        // Alt+Tab switcher: Tab cycles while Alt is held, letting go of Alt switches.
        val down = event.action == KeyEvent.ACTION_DOWN
        if (!down && (key == KeyEvent.KEYCODE_ALT_LEFT || key == KeyEvent.KEYCODE_ALT_RIGHT) && appSwitcher.isShowing) {
            appSwitcher.commit(); return false
        }
        if (down && appSwitcher.isShowing) when (key) {
            KeyEvent.KEYCODE_TAB -> { if (event.isShiftPressed) appSwitcher.previous() else appSwitcher.next(); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { appSwitcher.next(); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { appSwitcher.previous(); return true }
            KeyEvent.KEYCODE_ESCAPE -> { appSwitcher.hide(); return true }
        }
        if (down && key == KeyEvent.KEYCODE_TAB && event.isAltPressed && !event.isMetaPressed) {
            showAppSwitcher(event.isShiftPressed); return true
        }
        if (shellLayout == ShellLayout.SHELF && handleChromeKeys(event, down)) return true
        if (event.repeatCount != 0) return false
        if (event.isAltPressed && key == KeyEvent.KEYCODE_F4) { closeFrontApp(); return true }
        if (!event.isMetaPressed || event.isCtrlPressed) return false
        if (event.isShiftPressed && key != KeyEvent.KEYCODE_S) return false
        when (key) {
            KeyEvent.KEYCODE_D -> performGlobalAction(GLOBAL_ACTION_HOME)
            KeyEvent.KEYCODE_E -> openFiles()
            KeyEvent.KEYCODE_L -> lockScreen()
            KeyEvent.KEYCODE_TAB -> toggleMissionControl()
            KeyEvent.KEYCODE_S -> if (event.isShiftPressed) startSnip() else toggleAppMenu()
            KeyEvent.KEYCODE_V -> toggleClipboard()
            KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_SEMICOLON -> toggleEmoji()
            KeyEvent.KEYCODE_I -> launchApp(null, packageName)
            KeyEvent.KEYCODE_A -> {
                if (shellLayout == ShellLayout.SHELF) launchAssistant() else {
                    if (appMenuVisible) hideAppMenu()
                    if (spotlight.isShowing) spotlight.hide()
                    notificationCenter?.hide()
                    controlPanel?.toggle(panelOffset(), fromBottom = true)
                }
            }
            KeyEvent.KEYCODE_C -> launchAssistant()
            KeyEvent.KEYCODE_N -> {
                if (appMenuVisible) hideAppMenu()
                if (spotlight.isShowing) spotlight.hide()
                controlPanel?.hide()
                notificationCenter?.toggle(panelOffset(), fromBottom = true)
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> tileFrontApp("tiled-left")
            KeyEvent.KEYCODE_DPAD_RIGHT -> tileFrontApp("tiled-right")
            KeyEvent.KEYCODE_DPAD_UP -> tileFrontApp("maximized")
            KeyEvent.KEYCODE_DPAD_DOWN -> minimizeFrontApp()
            else -> return false
        }
        return true
    }

    private fun handleMacKeys(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val key = event.keyCode
        // App switcher: Cmd+Tab (or Alt+Tab) opens it, Tab cycles, letting go of Cmd switches.
        if (barDockLayout) {
            if (down && event.isCtrlPressed && event.isAltPressed && key == KeyEvent.KEYCODE_G) { launchAssistant(); return true }
            if (!down && (key == KeyEvent.KEYCODE_META_LEFT || key == KeyEvent.KEYCODE_META_RIGHT ||
                        key == KeyEvent.KEYCODE_ALT_LEFT || key == KeyEvent.KEYCODE_ALT_RIGHT) && appSwitcher.isShowing) {
                appSwitcher.commit()
                return false
            }
            if (down && appSwitcher.isShowing) {
                when (key) {
                    KeyEvent.KEYCODE_TAB -> { if (event.isShiftPressed) appSwitcher.previous() else appSwitcher.next(); return true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { appSwitcher.next(); return true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { appSwitcher.previous(); return true }
                    KeyEvent.KEYCODE_Q -> { appSwitcher.quitSelected(); return true }
                    KeyEvent.KEYCODE_ESCAPE -> { appSwitcher.hide(); return true }
                }
            }
            if (down && key == KeyEvent.KEYCODE_TAB && (event.isMetaPressed || event.isAltPressed) && !event.isCtrlPressed) {
                showAppSwitcher(event.isShiftPressed)
                return true
            }
        }
        if (!down) return false
        // Ctrl+Alt+T opens the terminal.
        if (key == KeyEvent.KEYCODE_T && event.isCtrlPressed && event.isAltPressed) {
            launchApp(null, null, Intent(context, io.github.mackdex.activities.TerminalActivity::class.java))
            return true
        }
        // Cmd+Tab and Alt+Tab were handled above by MackDex's own App Switcher.
        // Ctrl+Up and F3: Mission Control.
        if ((key == KeyEvent.KEYCODE_DPAD_UP && event.isCtrlPressed && !event.isMetaPressed) ||
            key == KeyEvent.KEYCODE_F3
        ) {
            toggleMissionControl()
            return true
        }
        if (!barDockLayout) return handleWindowsKeys(event)
        if (event.repeatCount != 0 || !event.isMetaPressed) return false
        if (event.isCtrlPressed) when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { tileFrontApp("tiled-left"); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { tileFrontApp("tiled-right"); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_F -> { tileFrontApp("maximized"); return true }
        }
        if (event.isCtrlPressed && key == KeyEvent.KEYCODE_SPACE) { toggleEmoji(); return true }
        if (event.isCtrlPressed || event.isAltPressed) return false
        when (key) {
            KeyEvent.KEYCODE_H, KeyEvent.KEYCODE_M -> minimizeFrontApp()
            KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_W -> closeFrontApp()
            KeyEvent.KEYCODE_COMMA -> launchApp(null, packageName)
            KeyEvent.KEYCODE_3 -> if (event.isShiftPressed) takeScreenshot() else return false
            KeyEvent.KEYCODE_4 -> if (event.isShiftPressed) startSnip() else return false
            KeyEvent.KEYCODE_V -> if (event.isShiftPressed) toggleClipboard() else return false
            else -> return false
        }
        return true
    }

    //Handle keyboard shortcuts
    override fun onKeyEvent(event: KeyEvent): Boolean {
        // Letting go of Alt or Cmd picks the highlighted window, as on a PC or a Mac. The key
        // handlers below only see keys going down, so the release is caught here.
        if (event.action == KeyEvent.ACTION_UP && appSwitcher.isShowing &&
            (event.keyCode == KeyEvent.KEYCODE_ALT_LEFT || event.keyCode == KeyEvent.KEYCODE_ALT_RIGHT ||
                event.keyCode == KeyEvent.KEYCODE_META_LEFT || event.keyCode == KeyEvent.KEYCODE_META_RIGHT)
        ) {
            appSwitcher.commit()
            return false
        }
        if (event.action == KeyEvent.ACTION_DOWN && handleMacKeys(event)) return true
        // Ctrl+Space or Meta+Space: Spotlight, as Cmd+Space is on a Mac. It acts on the key
        // going down, so it works however the keyboard releases the modifier.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            event.keyCode == KeyEvent.KEYCODE_SPACE && (event.isMetaPressed || event.isCtrlPressed)
        ) {
            toggleSpotlight()
            return true
        }
        if (event.action == KeyEvent.ACTION_UP) {
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && appMenuVisible) {
                hideAppMenu()
                return true
            }
            if (event.isAltPressed) {
                if (event.keyCode == KeyEvent.KEYCODE_L && sharedPreferences.getBoolean(
                        "enable_lock_desktop",
                        true
                    )
                )
                    lockScreen()
                else if (event.keyCode == KeyEvent.KEYCODE_P && sharedPreferences.getBoolean(
                        "enable_open_settings",
                        true
                    )
                )
                    launchApp(
                        null, null,
                        Intent(Settings.ACTION_SETTINGS)
                    )
                else if (event.keyCode == KeyEvent.KEYCODE_T && sharedPreferences.getBoolean(
                        "enable_open_terminal",
                        false
                    )
                )
                    launchApp(null, sharedPreferences.getString("app_terminal", "com.termux")!!)
                else if (event.keyCode == KeyEvent.KEYCODE_Q && sharedPreferences.getBoolean(
                        "enable_expand_notifications",
                        true
                    )
                )
                    performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
                else if (event.keyCode == KeyEvent.KEYCODE_W && sharedPreferences.getBoolean(
                        "enable_toggle_pin",
                        true
                    )
                )
                    togglePin()
                else if (event.keyCode == KeyEvent.KEYCODE_M && sharedPreferences.getBoolean(
                        "enable_open_music",
                        true
                    )
                )
                    launchApp(null, sharedPreferences.getString("app_music", "")!!)
                else if (event.keyCode == KeyEvent.KEYCODE_B && sharedPreferences.getBoolean(
                        "enable_open_browser",
                        true
                    )
                )
                    launchApp(null, sharedPreferences.getString("app_browser", "")!!)
                else if (event.keyCode == KeyEvent.KEYCODE_A && sharedPreferences.getBoolean(
                        "enable_open_assist",
                        true
                    )
                )
                    launchApp(null, sharedPreferences.getString("app_assistant", "")!!)
                else if (event.keyCode == KeyEvent.KEYCODE_R && sharedPreferences.getBoolean(
                        "enable_open_rec",
                        true
                    )
                )
                    launchApp(null, sharedPreferences.getString("app_rec", "")!!)
                else if (event.keyCode == KeyEvent.KEYCODE_D)
                    startActivity(
                        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                else if (event.keyCode == KeyEvent.KEYCODE_O) {
                    toggleSoftKeyboard()
                } else if (event.keyCode == KeyEvent.KEYCODE_F12)
                    DeviceUtils.softReboot()
                //Window management
                else if (event.keyCode == KeyEvent.KEYCODE_F3) {
                    if (tasks.isNotEmpty()) {
                        val task = tasks[0]
                        AppUtils.resizeTask(
                            context, "portrait", task.id, dockHeight
                        )
                    }
                } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (tasks.isNotEmpty()) {
                        val task = tasks[0]
                        if (event.isShiftPressed)
                            launchApp(
                                "maximized",
                                task.packageName,
                                newInstance = true,
                                rememberMode = false
                            )
                        else
                            AppUtils.resizeTask(
                                context, "maximized", task.id, dockHeight
                            )
                    }
                } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (tasks.isNotEmpty()) {
                        val task = tasks[0]
                        if (event.isShiftPressed)
                            launchApp(
                                "tiled-left",
                                task.packageName,
                                newInstance = true,
                                rememberMode = false
                            )
                        else
                            AppUtils.resizeTask(
                                context, "tiled-left", task.id, dockHeight
                            )
                        return true
                    }
                } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (tasks.isNotEmpty()) {
                        val task = tasks[0]
                        if (event.isShiftPressed)
                            launchApp(
                                "tiled-right",
                                task.packageName,
                                newInstance = true,
                                rememberMode = false
                            )
                        else
                            AppUtils.resizeTask(
                                context, "tiled-right", task.id, dockHeight
                            )
                        return true
                    }
                } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (tasks.isNotEmpty()) {
                        val task = tasks[0]
                        if (event.isShiftPressed)
                            launchApp(
                                "standard",
                                task.packageName,
                                newInstance = true,
                                rememberMode = false
                            )
                        else
                            AppUtils.resizeTask(
                                context, "standard", task.id, dockHeight
                            )
                    }
                } else if (event.isShiftPressed) {
                    val index = when (event.keyCode) {
                        KeyEvent.KEYCODE_1 -> 0
                        KeyEvent.KEYCODE_2 -> 1
                        KeyEvent.KEYCODE_3 -> 2
                        KeyEvent.KEYCODE_4 -> 3
                        KeyEvent.KEYCODE_N -> 4
                        else -> -1
                    }
                    if (index == 4 && sharedPreferences.getBoolean("enable_new_instance", true)) {
                        if (tasks.isNotEmpty()) {
                            val task = tasks[0]
                            launchApp(null, task.packageName, newInstance = true)
                        }
                    } else if (index != -1 && sharedPreferences.getBoolean("enable_tiling", true)) {
                        val displays = DeviceUtils.getDisplays(this)
                        if (tasks.isNotEmpty() && displays.size > index) {
                            val task = tasks[0]
                            launchApp(null, task.packageName, displayId = displays[index].displayId)
                        }
                    }
                }
            } else {
                if (event.keyCode == KeyEvent.KEYCODE_CTRL_RIGHT && sharedPreferences.getBoolean(
                        "enable_ctrl_back",
                        true
                    )
                ) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    return true
                } else if (event.keyCode == KeyEvent.KEYCODE_MENU && sharedPreferences.getBoolean(
                        "enable_menu_recents",
                        false
                    )
                ) {
                    performGlobalAction(GLOBAL_ACTION_RECENTS)
                    return true
                } else if (event.keyCode == KeyEvent.KEYCODE_F10 && sharedPreferences.getBoolean(
                        "enable_f10",
                        true
                    )
                ) {
                    performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
                    return true
                } else if ((event.keyCode == KeyEvent.KEYCODE_HOME || event.keyCode == KeyEvent.KEYCODE_META_LEFT) && sharedPreferences.getBoolean(
                        "enable_open_menu",
                        true
                    )
                ) {
                    toggleAppMenu()
                    return true
                }
            }
        }

        return super.onKeyEvent(event)
    }

    private fun toggleSoftKeyboard() {
        //TODO
        val kc = softKeyboardController
        val mode = kc.showMode
        if (mode == SHOW_MODE_AUTO || mode == SHOW_MODE_HIDDEN)
            kc.showMode = SHOW_MODE_IGNORE_HARD_KEYBOARD
        else
            kc.showMode = SHOW_MODE_HIDDEN
    }

    private fun togglePin() {
        if (isPinned) unpinDock() else pinDock()
    }

    private fun showDock() {
        //Hack to hide the dock on the lockscreen at boot
        dock!!.isVisible = !keyguardManager.isKeyguardLocked
        dockHandle!!.visibility = View.GONE

        val shownWidth = when {
            dockInReservedStrip -> WindowManager.LayoutParams.MATCH_PARENT
            barDockLayout -> WindowManager.LayoutParams.WRAP_CONTENT
            else -> dockLayoutParams.width
        }
        if (dockLayoutParams.height != dockHeight || dockLayoutParams.width != shownWidth) {
            dockLayoutParams.height = dockHeight
            dockLayoutParams.width = shownWidth
            dockWindowManager().updateViewLayout(dock, dockLayoutParams)
        }

        dockHandler.removeCallbacks(hideDockRunnable)
        dockHandler.removeCallbacks(runningTasksUpdate)
        updateRunningTasks()
        val anim = AnimationUtils.loadAnimation(context, R.anim.slide_up)
        dockLayout.visibility = View.VISIBLE
        dockLayout.startAnimation(anim)
    }

    fun pinDock() {
        isPinned = true
        pinBtn.setImageResource(R.drawable.ic_pin)
        if (dockLayout.isGone)
            showDock()
    }

    private fun unpinDock() {
        // Its space is reserved, so hiding it would only leave an empty strip.
        if (dockInReservedStrip) return
        pinBtn.setImageResource(R.drawable.ic_unpin)
        isPinned = false
        if (dockLayout.isVisible)
            hideDock(500)
    }

    private fun hideDock(delay: Int) {
        // Only the dock's own pending hide: this handler also carries the weather refresh, the
        // helper-ready hook and the running-apps update, which must not be dropped with it.
        dockHandler.removeCallbacks(hideDockRunnable)
        dockHandler.postDelayed(hideDockRunnable, delay.toLong())
    }

    private val hideDockRunnable = Runnable {
            if (!isPinned && !serviceStopped) {
                val animation = AnimationUtils.loadAnimation(context, R.anim.slide_down)
                animation.setAnimationListener(object : Animation.AnimationListener {
                    override fun onAnimationStart(p1: Animation) {}
                    override fun onAnimationEnd(p1: Animation) {
                        dockLayout.visibility = View.GONE
                        val activationMethod =
                            sharedPreferences.getString("activation_method", "swipe")!!
                        if (activationMethod == "swipe") {
                            val height =
                                prefInt("dock_activation_area", 10)
                            dockLayoutParams.height = Utils.dpToPx(context, height)
                            // Hidden floating dock: widen the window so the swipe area spans the edge.
                            if (barDockLayout)
                                dockLayoutParams.width = WindowManager.LayoutParams.MATCH_PARENT
                            dockWindowManager().updateViewLayout(dock, dockLayoutParams)
                        } else {
                            dock!!.visibility = View.GONE
                            dockHandle!!.visibility = View.VISIBLE
                        }
                        if (sharedPreferences.getBoolean("first_hide", true))
                            showFirstDockHideDialog(activationMethod)
                    }

                    override fun onAnimationRepeat(p1: Animation) {}
                })
                dockLayout.startAnimation(animation)
            }
    }

    private val runningTasksUpdate = Runnable { updateRunningTasks() }

    /**
     * Some systems (Samsung One UI is one known case) send window-change
     * events in bursts of hundreds per second. Coalesce them and refresh once the burst
     * settles; the last change always triggers a refresh.
     */
    private fun scheduleRunningTasksUpdate() {
        dockHandler.removeCallbacks(runningTasksUpdate)
        dockHandler.postDelayed(runningTasksUpdate, WINDOW_CHANGE_SETTLE_MS)
    }

    private fun getDefaultLaunchMode(app: String?): String {
        if (app == null)
            return "standard"
        val mode: String? = db.getLaunchMode(app)
        return if (sharedPreferences.getBoolean("remember_launch_mode", true) && mode != null)
            mode
        else if (AppUtils.isGame(
                packageManager,
                app
            ) && sharedPreferences.getBoolean("launch_games_fullscreen", true)
        )
            "fullscreen"
        else
            sharedPreferences.getString("launch_mode", "standard")!!
    }

    private fun launchApp(
        mode: String?,
        packageName: String?,
        intent: Intent? = null,
        app: App? = null,
        displayId: Int = Display.DEFAULT_DISPLAY,
        newInstance: Boolean = false,
        rememberMode: Boolean = true
    ) {
        (packageName ?: app?.packageName)?.let { restoreMinimized(it) }
        var launchMode = mode
        if (launchMode == null)
            launchMode = getDefaultLaunchMode(packageName)
        else
            if (rememberMode && sharedPreferences.getBoolean(
                    "remember_launch_mode",
                    true
                ) && packageName != null
            )
                db.saveLaunchMode(packageName, launchMode)

        val options = AppUtils.makeActivityOptions(context, launchMode, dockHeight, displayId)

        //Used only for work apps
        // Starting an activity can fail for reasons outside MackDex (no app handles the link, the
        // page is not open to other apps, a work profile is locked). That is a message for the
        // user, never a reason for the whole shell to stop.
        try {
            if (app != null && app.userHandle != Process.myUserHandle())
                launcherApps.startMainActivity(
                    app.componentName,
                    app.userHandle,
                    null,
                    options.toBundle()
                )
            else {
                val launchIntent: Intent = (if (intent == null && packageName != null)
                    packageManager.getLaunchIntentForPackage(packageName)
                else
                    intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) ?: return

                if (newInstance)
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)

                context.startActivity(launchIntent, options.toBundle())
            }
        } catch (e: Exception) {
            Log.w("MackDex/Launch", "Could not start ${packageName ?: intent?.action}", e)
            Toast.makeText(context, R.string.launch_failed, Toast.LENGTH_SHORT).show()
            return
        }

        if (appMenuVisible)
            hideAppMenu()

        if (launchMode == "fullscreen" && sharedPreferences.getBoolean("auto_unpin", true)) {
            if (isPinned)
                unpinDock()
        } else {
            if (!isPinned && sharedPreferences.getBoolean("auto_pin", true))
                pinDock()
        }
        //Hack to ensure the launched app is already on the top of the stack
        dockHandler.postDelayed({ updateRunningTasks() }, 1200)

        if (quickSettingsPanelVisible)
            hideQuickSettingsPanel()
    }

    private fun setOrientation() {
        dockLayoutParams.screenOrientation =
            if (sharedPreferences.getBoolean("lock_landscape", false))
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

        dockWindowManager().updateViewLayout(dock, dockLayoutParams)
    }

    private var spotlightApps: List<App>? = null
    private val spotlight by lazy {
        io.github.mackdex.spotlight.Spotlight(
            context, windowManager,
            apps = {
                drawerApps.ifEmpty { spotlightApps ?: AppUtils.getInstalledApps(context).also { spotlightApps = it } }
            },
            launch = { app -> launchApp(null, app.packageName, null, app) },
            open = { intent -> launchApp(null, null, intent) }
        ).closedWith { it.hide() }
    }

    private fun toggleSpotlight() {
        if (appMenuVisible) hideAppMenu()
        controlPanel?.hide()
        notificationCenter?.hide()
        spotlight.toggle()
    }

    private fun toggleAppMenu() {
        if (spotlight.isShowing) spotlight.hide()
        if (appMenuVisible)
            hideAppMenu()
        else
            showAppMenu()
    }

    private var startMenu: io.github.mackdex.desktop.StartMenu? = null
    private val trayOverflow by lazy { io.github.mackdex.desktop.TrayOverflow(context, windowManager) { shellLayout }.closedWith { it.hide() } }

    /** Windows 11's Start menu, which has its own layout instead of the shared drawer. */
    private fun showStartMenu() {
        taskView.hide()
        controlPanel?.hide()
        notificationCenter?.hide()
        val menu = startMenu ?: io.github.mackdex.desktop.StartMenu(
            context, windowManager, this,
            object : io.github.mackdex.desktop.StartMenu.Callbacks {
                override fun dismiss() = hideAppMenu()
                override fun power() {
                    hideAppMenu()
                    showPowerMenu()
                }
                override fun account() { hideAppMenu(); openAccount(0) }
            }
        ).also { startMenu = it }
        val displayId =
            if (preferSecondaryDisplay) DeviceUtils.getSecondaryDisplay(context).displayId else Display.DEFAULT_DISPLAY
        val bounds = DeviceUtils.getDisplayBounds(context, displayId)
        run {
            val ownName = sharedPreferences.getString("user_name", "").orEmpty()
            val iconUri = sharedPreferences.getString("user_icon_uri", "default")
            val own = if (iconUri != "default")
                Utils.getCircularBitmap(Utils.getBitmapFromUri(context, Uri.parse(iconUri))) else null
            val system = AppUtils.isSystemApp(context, packageName)
            menu.setUser(ownName.ifEmpty { if (system) DeviceUtils.getUserName(context) else "" },
                own ?: if (system) DeviceUtils.getUserIcon(context) else null)
        }
        serviceScope.launch(Dispatchers.Default) {
            val hidden = sharedPreferences.getStringSet("hidden_apps_grid", setOf())!!
            val apps = fetchInstalledApps().filterNot { hidden.contains(it.packageName) }
            withContext(Dispatchers.Main) { menu.setApps(apps) }
        }
        menu.show(dockHeight, bounds.width(), bounds.height())
        appMenuVisible = true
    }

    private var chromeLauncher: io.github.mackdex.desktop.ChromeLauncher? = null

    private fun showChromeLauncher() {
        taskView.hide()
        controlPanel?.hide()
        notificationCenter?.hide()
        val menu = chromeLauncher ?: io.github.mackdex.desktop.ChromeLauncher(
            context, windowManager, this,
            object : io.github.mackdex.desktop.StartMenu.Callbacks {
                override fun dismiss() = hideAppMenu()
                override fun power() { hideAppMenu(); showPowerMenu() }
                override fun account() { hideAppMenu(); openAccount(0) }
            }
        ).also { chromeLauncher = it }
        val displayId =
            if (preferSecondaryDisplay) DeviceUtils.getSecondaryDisplay(context).displayId else Display.DEFAULT_DISPLAY
        val bounds = DeviceUtils.getDisplayBounds(context, displayId)
        serviceScope.launch(Dispatchers.Default) {
            val hidden = sharedPreferences.getStringSet("hidden_apps_grid", setOf())!!
            val apps = fetchInstalledApps().filterNot { hidden.contains(it.packageName) }
            withContext(Dispatchers.Main) { menu.setApps(apps) }
        }
        menu.show(dockHeight, bounds.width(), bounds.height())
        appMenuVisible = true
    }

    private var win10Menu: io.github.mackdex.desktop.Win10StartMenu? = null

    private fun showWin10Menu() {
        taskView.hide()
        controlPanel?.hide()
        notificationCenter?.hide()
        val menu = win10Menu ?: io.github.mackdex.desktop.Win10StartMenu(
            context, windowManager, this,
            object : io.github.mackdex.desktop.StartMenu.Callbacks {
                override fun dismiss() = hideAppMenu()
                override fun power() { hideAppMenu(); showPowerMenu() }
                override fun files() { hideAppMenu(); openFiles() }
                override fun settings() { hideAppMenu(); launchApp(null, packageName) }
                override fun account() { hideAppMenu(); openAccount(0) }
            }
        ).also { win10Menu = it }
        val displayId =
            if (preferSecondaryDisplay) DeviceUtils.getSecondaryDisplay(context).displayId else Display.DEFAULT_DISPLAY
        val bounds = DeviceUtils.getDisplayBounds(context, displayId)
        run {
            val iconUri = sharedPreferences.getString("user_icon_uri", "default")
            val own = if (iconUri != "default")
                Utils.getCircularBitmap(Utils.getBitmapFromUri(context, Uri.parse(iconUri))) else null
            menu.setUser(null, own ?: if (AppUtils.isSystemApp(context, packageName)) DeviceUtils.getUserIcon(context) else null)
        }
        serviceScope.launch(Dispatchers.Default) {
            val hidden = sharedPreferences.getStringSet("hidden_apps_grid", setOf())!!
            val apps = fetchInstalledApps().filterNot { hidden.contains(it.packageName) }
            withContext(Dispatchers.Main) { menu.setApps(apps) }
        }
        menu.show(dockHeight, bounds.width(), bounds.height())
        appMenuVisible = true
    }

    fun showAppMenu() {
        if (shellLayout == ShellLayout.CENTERED) {
            showStartMenu()
            return
        }
        if (shellLayout == ShellLayout.CLASSIC) {
            showWin10Menu()
            return
        }
        if (shellLayout == ShellLayout.SHELF) {
            showChromeLauncher()
            return
        }
        val layoutParams: WindowManager.LayoutParams?
        val displayId =
            if (preferSecondaryDisplay) DeviceUtils.getSecondaryDisplay(context).displayId else Display.DEFAULT_DISPLAY
        val deviceWidth = DeviceUtils.getDisplayBounds(context, displayId).width()
        val deviceHeight = DeviceUtils.getDisplayBounds(context, displayId).height()
        val margins = Utils.dpToPx(context, 2)
        val statusBarHeight = DeviceUtils.getStatusBarHeight(context)
        val usableHeight = deviceHeight - dockHeight - statusBarHeight - margins
        // In Bar + Dock the drawer is Launchpad: it fills the screen above the dock.
        val launchpad = barDockLayout
        val avatar = appMenu!!.findViewById<View>(R.id.avatar_iv)
        avatar.isVisible = !launchpad
        powerBtn.isVisible = !launchpad
        val searchParams = searchEntry.layoutParams as LinearLayout.LayoutParams
        val inset = if (launchpad) (deviceWidth * 0.28f).toInt() else 0
        searchParams.marginStart = inset
        searchParams.marginEnd = inset
        searchEntry.layoutParams = searchParams
        if (launchpad || sharedPreferences.getBoolean("app_menu_fullscreen", false)) {
            layoutParams =
                Utils.makeWindowParams(
                    -1,
                    usableHeight + margins,
                    context,
                    preferSecondaryDisplay
                )
            layoutParams.y = dockHeight
            if (sharedPreferences.getInt("dock_layout", -1) != 0) {
                val padding = Utils.dpToPx(context, 24)
                appMenu!!.setPadding(padding, padding, padding, padding)
                searchEntry.gravity = Gravity.CENTER
                searchLayout.gravity = Gravity.CENTER
                // Launchpad is seven wide, with room at the sides, like macOS's.
                val columns = if (launchpad) 7 else 10
                appsGv.layoutManager = GridLayoutManager(context, columns)
                favoritesGv.layoutManager = GridLayoutManager(context, columns)
                val side = if (launchpad) (deviceWidth * 0.12f).toInt() else 0
                for (grid in listOf(appsGv, favoritesGv)) grid.setPadding(side, 0, side, 0)
            } else {
                appsGv.layoutManager = GridLayoutManager(context, 5)
                favoritesGv.layoutManager = GridLayoutManager(context, 5)
            }
            appMenu!!.setBackgroundResource(R.drawable.rect)
        } else {
            val width = Utils.dpToPx(
                context,
                prefInt("app_menu_width", 650)
            )
            val height = Utils.dpToPx(
                context,
                prefInt("app_menu_height", 540)
            )
            layoutParams = Utils.makeWindowParams(
                width.coerceAtMost(deviceWidth - margins * 2), height.coerceAtMost(usableHeight),
                context, preferSecondaryDisplay
            )
            layoutParams.x = if (shellLayout.centredDrawer) 0 else margins
            layoutParams.y = margins + dockHeight +
                    if (barDockLayout) Utils.dpToPx(context, FLOATING_DOCK_MARGIN_DP * 2) else 0
            appsGv.layoutManager = GridLayoutManager(
                context,
                prefInt("num_columns", 5)
            )
            favoritesGv.layoutManager = GridLayoutManager(
                context,
                prefInt("num_columns", 5)
            )
            val padding = Utils.dpToPx(context, 10)
            appMenu!!.setPadding(padding, padding, padding, padding)
            searchEntry.gravity = Gravity.START
            searchLayout.gravity = Gravity.START
            appMenu!!.setBackgroundResource(R.drawable.round_rect)
        }
        layoutParams.flags = (WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        val hAlign = if (shellLayout.centredDrawer || sharedPreferences.getBoolean(
                "center_app_menu",
                false
            )
        ) Gravity.CENTER_HORIZONTAL else Gravity.START
        layoutParams.gravity = Gravity.BOTTOM or hAlign
        ColorUtils.applyMainColor(context, sharedPreferences, appMenu!!)
        if (launchpad) {
            appMenu!!.setBackgroundResource(R.drawable.launchpad_bg)
            appMenu!!.backgroundTintList = null
            appMenu!!.background.clearColorFilter()
        }
        ColorUtils.applyColor(appsSeparator, getMainColors(sharedPreferences, this)[4])

        //Load apps
        updateAppMenu()
        loadFavoriteApps()

        //Load user info
        val avatarIv = appMenu!!.findViewById<ImageView>(R.id.avatar_iv)
        val userNameTv = appMenu!!.findViewById<TextView>(R.id.user_name_tv)

        if (AppUtils.isSystemApp(context, packageName)) {
            val name = DeviceUtils.getUserName(context)
            if (name != null) userNameTv.text = name
            val icon = DeviceUtils.getUserIcon(context)
            if (icon != null) avatarIv.setImageBitmap(icon)
        } else {
            val name = sharedPreferences.getString("user_name", "")
            if (name!!.isNotEmpty()) userNameTv.text = name
            val iconUri = sharedPreferences.getString("user_icon_uri", "default")
            if (iconUri != "default") {
                val bitmap = Utils.getBitmapFromUri(context, Uri.parse(iconUri))
                val icon = Utils.getCircularBitmap(bitmap)
                if (icon != null)
                    avatarIv.setImageBitmap(icon)
            } else avatarIv.setImageResource(R.drawable.ic_user)
        }

        //Work around android showing the ime system ui bar
        val softwareKeyboard =
            context.resources.configuration.keyboard == Configuration.KEYBOARD_NOKEYS
        val tabletMode = sharedPreferences.getInt("dock_layout", -1) == 1

        searchEt.showSoftInputOnFocus = softwareKeyboard || tabletMode
        searchEt.requestFocus()

        if (appMenu?.isAttachedToWindow != true) windowManager.addView(appMenu, layoutParams)
        appMenuVisible = true
    }

    fun hideAppMenu() {
        if (startMenu?.isShowing == true) {
            startMenu?.hide()
            appMenuVisible = false
            return
        }
        if (chromeLauncher?.isShowing == true) {
            chromeLauncher?.hide()
            appMenuVisible = false
            return
        }
        if (win10Menu?.isShowing == true) {
            win10Menu?.hide()
            appMenuVisible = false
            return
        }
        hideFolderPopup()
        openFolder = null
        searchEt.setText("")
        // The flag can outlive the window (a rebuild while the menu was open), so ask the view.
        appMenu?.takeIf { it.isAttachedToWindow }?.let {
            try { windowManager.removeView(it) } catch (_: IllegalArgumentException) {}
        }
        appMenuVisible = false
    }

    private suspend fun fetchInstalledApps(): ArrayList<App> = withContext(Dispatchers.Default) {
        return@withContext AppUtils.getInstalledApps(context)
    }

    private fun updateAppMenu(recreateAdapter: Boolean = false) {
        serviceScope.launch(Dispatchers.Default) {
            val hiddenApps = sharedPreferences.getStringSet(
                "hidden_apps_grid",
                setOf()
            )!!
            val apps = fetchInstalledApps().filterNot { hiddenApps.contains(it.packageName) }

            val groups = AppFolders.group(context, sharedPreferences, apps)

            withContext(Dispatchers.Main) {
                if (appMenu == null) return@withContext
                drawerApps = apps
                drawerGroups = groups
                drawerShowing = null
                renderDrawer()
            }
        }
    }

    /**
     * Shows what the drawer should show right now: search results while a query is typed,
     * the apps of the open folder, the folders, or every app when folders are turned off.
     */
    private fun renderDrawer() {
        val query = searchEt.text?.toString().orEmpty()
        val large = (sharedPreferences.getBoolean("app_menu_fullscreen", false) || barDockLayout)
                && sharedPreferences.getInt("dock_layout", -1) != 0
        val group = drawerGroups.firstOrNull { it.folder == openFolder }
        // Launchpad lays every app out on pages that are swiped sideways, like macOS's.
        val paged = barDockLayout && query.length <= 1 && openFolder == null && large
        if (paged) {
            if (appsGv.width == 0 || appsGv.height == 0) {
                appsGv.post { renderDrawer() }
                return
            }
            showLaunchpadPages()
            return
        } else if (pagedMode) leavePages(large)
        if (query.length > 1 || !AppFolders.isEnabled(sharedPreferences)) {
            folderHeader.visibility = View.GONE
            var adapter = appsGv.adapter
            if (adapter !is AppAdapter || drawerShowing != "all") {
                adapter = AppAdapter(context, drawerApps, this, large, iconPackUtils)
                appsGv.adapter = adapter
                drawerShowing = "all"
            }
            adapter.filter(query)
        } else if (group != null) {
            folderHeader.visibility = View.VISIBLE
            folderTitleTv.text = getString(group.folder.titleRes)
            if (drawerShowing != group.folder) {
                appsGv.adapter = AppAdapter(context, group.apps, this, large, iconPackUtils)
                drawerShowing = group.folder
            }
        } else {
            openFolder = null
            folderHeader.visibility = View.GONE
            if (drawerShowing != "folders") {
                appsGv.adapter = FolderAdapter(context, drawerGroups, iconPackUtils) { folder ->
                    openFolder = folder
                    renderDrawer()
                }
                drawerShowing = "folders"
            }
        }
    }


    /** The grid of every app, split into pages that fill the space under the search field. */
    private fun showLaunchpadPages() {
        val pageWidth = appsGv.width
        val pageHeight = appsGv.height
        val columns = 7
        val rows = (pageHeight / Utils.dpToPx(context, 112)).coerceAtLeast(1)
        val perPage = columns * rows
        val entries = launchpadStore.arrange(drawerApps)
        launchpadEntries = entries
        val chunks = entries.map { launchpadItem(it) }.chunked(perPage)
        val key = "pages:${chunks.size}:$perPage:$launchpadVersion:$pageWidth:$pageHeight:${shellLayout.id}"
        if (drawerShowing == key && pagedMode) {
            // Opened again: start on the first page, snapped, however it was left.
            appsGv.stopScroll()
            appsGv.scrollToPosition(0)
            appsGv.post { appsGv.requestLayout() }
            return
        }
        folderHeader.visibility = View.GONE
        if (!pagedMode) {
            pagedMode = true
            appsGv.setPadding(0, 0, 0, 0)
            appsGv.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            pageSnap.attachToRecyclerView(appsGv)
            // Added once per entry into paged mode and removed on leaving it (see leavePages).
            appsGv.removeOnScrollListener(pageDotListener)
            appsGv.addOnScrollListener(pageDotListener)
        }
        val side = (pageWidth * 0.12f).toInt()
        appsGv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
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
                    AppAdapter(context, chunks[position], this@DockService, true, iconPackUtils, launchpadDrag)
            }
        }
        drawerShowing = key
        pageDots.removeAllViews()
        val dot = Utils.dpToPx(context, 7)
        repeat(chunks.size) {
            pageDots.addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dot, dot).apply { setMargins(dot / 2, 0, dot / 2, 0) }
                setBackgroundResource(R.drawable.circle)
            })
        }
        pageDots.isVisible = chunks.size > 1
        markPageDot()
    }

    /** Fills the dot of the page in view and dims the others. */
    private fun markPageDot() {
        val snap = pageSnap.findSnapView(appsGv.layoutManager) ?: return
        val current = appsGv.getChildAdapterPosition(snap)
        for (i in 0 until pageDots.childCount) pageDots.getChildAt(i).apply {
            alpha = if (i == current) 0.95f else 0.35f
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        }
    }

    /** Back from pages to the plain grid used for search results and folders. */
    private val pageDotListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = markPageDot()
    }

    private fun leavePages(large: Boolean) {
        pagedMode = false
        pageSnap.attachToRecyclerView(null)
        appsGv.removeOnScrollListener(pageDotListener)
        pageDots.isVisible = false
        drawerShowing = null
        val side = (appsGv.width * 0.12f).toInt()
        appsGv.setPadding(side, 0, side, 0)
        appsGv.layoutManager = GridLayoutManager(context, 7)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showDockAppContextMenu(app: DockApp, anchor: View) {
        val view = LayoutInflater.from(context).inflate(R.layout.task_list, null)
        ColorUtils.applyMainColor(context, sharedPreferences, view)
        val layoutParams = Utils.makeWindowParams(-2, -2, context, preferSecondaryDisplay)
        view.setBackgroundResource(R.drawable.round_rect)
        ColorUtils.applyMainColor(context, sharedPreferences, view)
        if (shellLayout.hasPanels) view.setBackgroundResource(io.github.mackdex.desktop.WinStyle(shellLayout).panel)
        layoutParams.gravity = Gravity.BOTTOM or Gravity.START
        layoutParams.flags =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        layoutParams.y = Utils.dpToPx(context, 2) + dockHeight
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        layoutParams.x = location[0]
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE)
                windowManager.removeView(view)

            false
        }
        val actionsLv = view.findViewById<ListView>(R.id.tasks_lv)
        actionsLv.adapter = AppActionsAdapter(context, getDockAppActions(app))
        // "Left" and "Right" appear in two submenus: moving the icon and snapping the window.
        var snapMenuOpen = false
        actionsLv.setOnItemClickListener { adapterView, _, position, _ ->
            if (adapterView.getItemAtPosition(position) is Action) {
                val action = adapterView.getItemAtPosition(position) as Action
                if (snapMenuOpen && (action.text == getString(R.string.left) || action.text == getString(R.string.right))) {
                    val side = if (action.text == getString(R.string.left)) "tiled-left" else "tiled-right"
                    activityManagerWrapper?.resizeTask(app.tasks[0].id, AppUtils.makeLaunchBounds(this, side, dockHeight))
                    windowManager.removeView(view)
                    return@setOnItemClickListener
                }
                snapMenuOpen = action.text == getString(R.string.snap)
                if (action.text == getString(R.string.pin) || action.text == getString(R.string.unpin)) {
                    if (AppUtils.isPinned(context, app, AppUtils.DOCK_PINNED_LIST))
                        AppUtils.unpinApp(
                            context,
                            app.packageName,
                            AppUtils.DOCK_PINNED_LIST
                        ) else
                        AppUtils.pinApp(context, app, AppUtils.DOCK_PINNED_LIST)
                    loadPinnedApps()
                    if (isPinned)
                        updateRunningTasks()
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.left)) {
                    AppUtils.moveApp(this, app, AppUtils.DOCK_PINNED_LIST, 0)
                    loadPinnedApps()
                    updateRunningTasks()
                } else if (action.text == getString(R.string.right)) {
                    AppUtils.moveApp(this, app, AppUtils.DOCK_PINNED_LIST, 1)
                    loadPinnedApps()
                    updateRunningTasks()
                } else if (action.text == getString(R.string.move)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_arrow_back, getString(R.string.left)))
                    actions.add(Action(R.drawable.ic_arrow_right, getString(R.string.right)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == getString(R.string.resize)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_standard, getString(R.string.standard)))
                    actions.add(Action(R.drawable.ic_maximized, getString(R.string.maximized)))
                    actions.add(Action(R.drawable.ic_portrait, getString(R.string.portrait)))
                    actions.add(Action(R.drawable.ic_fullscreen, getString(R.string.fullscreen)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == getString(R.string.snap)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_snap_top, getString(R.string.top)))
                    actions.add(Action(R.drawable.ic_snap_bottom, getString(R.string.bottom)))
                    actions.add(Action(R.drawable.ic_snap_left, getString(R.string.left)))
                    actions.add(Action(R.drawable.ic_snap_right, getString(R.string.right)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == getString(R.string.standard)) {
                    activityManagerWrapper?.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(this, "standard", dockHeight)
                    )
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.maximized)) {
                    activityManagerWrapper?.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(this, "maximized", dockHeight)
                    )
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.portrait)) {
                    activityManagerWrapper?.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(this, "portrait", dockHeight)
                    )
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.fullscreen)) {
                    activityManagerWrapper?.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(this, "fullscreen", dockHeight)
                    )
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.top)) {
                    activityManagerWrapper?.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(this, "tiled-top", dockHeight)
                    )
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.bottom)) {
                    activityManagerWrapper?.resizeTask(
                        app.tasks[0].id,
                        AppUtils.makeLaunchBounds(this, "tiled-bottom", dockHeight)
                    )
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.close)) {
                    activityManagerWrapper?.removeTask(app.tasks[0].id)
                    windowManager.removeView(view)
                } else if (action.text.isBlank()) {
                    actionsLv.adapter = AppActionsAdapter(context, getDockAppActions(app))
                }
            }
        }
        windowManager.addView(view, layoutParams)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showAppContextMenu(app: App, anchor: View) {
        val view = LayoutInflater.from(context).inflate(R.layout.task_list, null)
        val layoutParams = Utils.makeWindowParams(-2, -2, context, preferSecondaryDisplay)
        ColorUtils.applyMainColor(context, sharedPreferences, view)
        layoutParams.gravity = Gravity.START or Gravity.TOP
        layoutParams.flags =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        layoutParams.x = location[0]
        layoutParams.y = location[1] + Utils.dpToPx(context, anchor.measuredHeight / 2)
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE)
                windowManager.removeView(view)

            false
        }
        val actionsLv = view.findViewById<ListView>(R.id.tasks_lv)
        actionsLv.adapter = AppActionsAdapter(context, getAppActions(app))
        var pickingFolder = false
        actionsLv.setOnItemClickListener { adapterView, _, position, _ ->
            if (adapterView.getItemAtPosition(position) is Action) {
                val action = adapterView.getItemAtPosition(position) as Action
                val pickedFolder = if (pickingFolder)
                    AppFolder.values().firstOrNull { getString(it.titleRes) == action.text } else null
                pickingFolder = false
                if (pickedFolder != null) {
                    AppFolders.setFolder(sharedPreferences, app.packageName, pickedFolder)
                    updateAppMenu()
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.move_to_folder)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    for (folder in AppFolder.values())
                        actions.add(Action(R.drawable.ic_folder, getString(folder.titleRes)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                    pickingFolder = true
                } else if (action.text == getString(R.string.manage)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_info, getString(R.string.app_info)))
                    if (sharedPreferences.getBoolean("enable_app_hiding_grid", false))
                        actions.add(
                            Action(
                                R.drawable.ic_hide,
                                getString(R.string.hide)
                            )
                        )
                    if (!AppUtils.isSystemApp(
                            context,
                            app.packageName
                        ) || sharedPreferences.getBoolean("allow_sysapp_uninstall", false)
                    ) actions.add(Action(R.drawable.ic_uninstall, getString(R.string.uninstall)))
                    if (sharedPreferences.getBoolean("allow_app_freeze", false))
                        actions.add(
                            Action(
                                R.drawable.ic_freeze,
                                getString(R.string.freeze)
                            )
                        )
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == getString(R.string.shortcuts)) {
                    actionsLv.adapter = AppShortcutAdapter(
                        context,
                        DeepShortcutManager.getShortcuts(app.packageName, context)!!
                    )
                } else if (action.text == "") {
                    actionsLv.adapter = AppActionsAdapter(context, getAppActions(app))
                } else if (action.text == getString(R.string.open_as)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.add(Action(R.drawable.ic_standard, getString(R.string.standard)))
                    actions.add(Action(R.drawable.ic_maximized, getString(R.string.maximized)))
                    actions.add(Action(R.drawable.ic_portrait, getString(R.string.portrait)))
                    actions.add(Action(R.drawable.ic_fullscreen, getString(R.string.fullscreen)))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == getString(R.string.add_to)) {
                    val actions = ArrayList<Action>()
                    actions.add(Action(R.drawable.ic_arrow_back, ""))
                    actions.addAll(getPinActions(app))
                    actionsLv.adapter = AppActionsAdapter(context, actions)
                } else if (action.text == getString(R.string.launch_in)) {
                    actionsLv.adapter = DisplaysAdapter(context, DeviceUtils.getDisplays(this))
                } else if (action.text == getString(R.string.app_info)) {
                    launchApp(
                        null, null, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData("package:${app.packageName}".toUri())
                    )
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.hide)) {
                    val savedApps = sharedPreferences.getStringSet(
                        "hidden_apps_grid",
                        setOf()
                    )!!
                    val hiddenApps = mutableSetOf<String>()
                    hiddenApps.addAll(savedApps)
                    hiddenApps.add(app.packageName)

                    sharedPreferences.edit {
                        putStringSet("hidden_apps_grid", hiddenApps)
                    }

                    if (AppUtils.isPinned(this, app, AppUtils.PINNED_LIST))
                        AppUtils.unpinApp(this, app.packageName, AppUtils.PINNED_LIST)
                    if (AppUtils.isPinned(this, app, AppUtils.DOCK_PINNED_LIST))
                        AppUtils.unpinApp(this, app.packageName, AppUtils.DOCK_PINNED_LIST)
                    if (AppUtils.isPinned(this, app, AppUtils.DESKTOP_LIST))
                        AppUtils.unpinApp(this, app.packageName, AppUtils.DESKTOP_LIST)
                    updateAppMenu()
                    loadFavoriteApps()
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.uninstall)) {
                    AppUtils.uninstallApp(this, app.packageName)
                    if (appMenuVisible)
                        hideAppMenu()
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.freeze)) {
                    val status = DeviceUtils.runAsRoot("pm disable ${app.packageName}")
                    if (status != "error") Toast.makeText(
                        context,
                        R.string.app_frozen,
                        Toast.LENGTH_SHORT
                    ).show() else Toast.makeText(
                        context,
                        R.string.something_wrong,
                        Toast.LENGTH_SHORT
                    ).show()
                    windowManager.removeView(view)
                    if (appMenuVisible) hideAppMenu()
                } else if (action.text == getString(R.string.favorites)) {
                    AppUtils.pinApp(context, app, AppUtils.PINNED_LIST)
                    windowManager.removeView(view)
                    loadFavoriteApps()
                } else if (action.text == getString(R.string.remove)) {
                    AppUtils.unpinApp(context, app.packageName, AppUtils.PINNED_LIST)
                    windowManager.removeView(view)
                    loadFavoriteApps()
                } else if (action.text == getString(R.string.desktop)) {
                    AppUtils.pinApp(context, app, AppUtils.DESKTOP_LIST)
                    sendBroadcast(
                        Intent(DOCK_SERVICE_ACTION)
                            .setPackage(packageName)
                            .putExtra("action", DESKTOP_APP_PINNED)
                    )
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.dock)) {
                    AppUtils.pinApp(context, app, AppUtils.DOCK_PINNED_LIST)
                    loadPinnedApps()
                    updateRunningTasks()
                    windowManager.removeView(view)
                } else if (action.text == getString(R.string.standard)) {
                    windowManager.removeView(view)
                    launchApp("standard", app.packageName, null, app, newInstance = true)
                } else if (action.text == getString(R.string.maximized)) {
                    windowManager.removeView(view)
                    launchApp("maximized", app.packageName, null, app, newInstance = true)
                } else if (action.text == getString(R.string.portrait)) {
                    windowManager.removeView(view)
                    launchApp("portrait", app.packageName, null, app, newInstance = true)
                } else if (action.text == getString(R.string.fullscreen)) {
                    windowManager.removeView(view)
                    launchApp("fullscreen", app.packageName, null, app, newInstance = true)
                }
            } else if (adapterView.getItemAtPosition(position) is ShortcutInfo) {
                val shortcut = adapterView.getItemAtPosition(position) as ShortcutInfo
                windowManager.removeView(view)
                DeepShortcutManager.startShortcut(shortcut, context)
            } else if (adapterView.getItemAtPosition(position) is Display) {
                val display = adapterView.getItemAtPosition(position) as Display
                windowManager.removeView(view)
                launchApp(
                    null,
                    app.packageName,
                    null,
                    app,
                    display.displayId,
                    sharedPreferences.getBoolean("launch_new_instance_secondary", true)
                )
            }
        }
        windowManager.addView(view, layoutParams)
    }

    override fun onSharedPreferenceChanged(p1: SharedPreferences, preference: String?) {
        if (preference == null)
            return
        if (preference == "shell_layout")
            restartUI()
        else if (preference.startsWith("theme"))
            applyTheme()
        else if (preference == "menu_icon_uri")
            updateMenuIcon()
        else if (preference.startsWith("icon_")) {
            val iconPack = sharedPreferences.getString("icon_pack", "")!!
            iconPackUtils = if (iconPack.isNotEmpty()) {
                IconPackUtils(this)
            } else
                null

            updateRunningTasks(true)
            updateAppMenu(true)
            loadFavoriteApps()
        } else if (preference == "tint_indicators") {
            updateRunningTasks(true)
        } else if (preference == "lock_landscape")
            setOrientation()
        else if (preference == "center_running_apps") {
            placeRunningApps()
            updateRunningTasks()
        } else if (preference == "dock_activation_area")
            updateDockTrigger()
        else if (preference.startsWith("enable_corner_"))
            updateCorners()
        else if (preference == NetworkStatus.PREF_PINNED || preference == "sim_lte_label")
            networkRefresh?.invoke()
        else if (preference.startsWith("enable_nav_")) {
            updateNavigationBar()
        } else if (preference.startsWith("enable_qs_")) {
            updateQuickSettings()
        } else if (preference == "round_dock")
            updateDockShape()
        else if (preference.startsWith("max_running_apps")) {
            maxApps = prefInt("max_running_apps", 10)
            maxAppsLandscape =
                prefInt("max_running_apps_landscape", 10)
            updateRunningTasks()
        } else if (preference == "activation_method") {
            updateActivationMethod()
        } else if (preference == "handle_opacity")
            dockHandle!!.alpha = prefFloat("handle_opacity", 0.5f)
        else if (preference == "dock_height")
            updateDockHeight()
        else if (preference == "handle_position")
            updateHandlePosition()
        else if (preference.startsWith("show_battery_level"))
            updateBatteryBtn()
        else if (preference == "dock_background_alpha")
            applyDockAlpha()
        else if (preference == "override_dock_background_alpha")
            updateDockBackgroundColor()
        else if (preference == "prefer_last_display") {
            preferSecondaryDisplay = sharedPreferences.getBoolean("prefer_last_display", false)
            if (DeviceUtils.getDisplays(this).size > 1)
                restartUI()
        }
    }

    private fun updateDockTrigger() {
        if (!isPinned) {
            val height = prefInt("dock_activation_area", 10)
            dockLayoutParams.height = Utils.dpToPx(context, height)
            dockWindowManager().updateViewLayout(dock, dockLayoutParams)
        }
    }

    private fun updateActivationMethod() {
        if (!isPinned) {
            val method = sharedPreferences.getString("activation_method", "swipe")
            if (method == "swipe") {
                dockHandle!!.visibility = View.GONE
                updateDockTrigger()
                dock!!.visibility = View.VISIBLE
            } else {
                dock!!.visibility = View.GONE
                dockHandle!!.visibility = View.VISIBLE
            }
        }
    }

    private fun updateDockHeight() {
        dockHeight =
            Utils.dpToPx(context, prefInt("dock_height", 56))
        if (isPinned) {
            dockLayoutParams.height = dockHeight
            dockWindowManager().updateViewLayout(dock, dockLayoutParams)
        }
    }

    /**
     * On Windows 11 the launcher, search and running apps are one group in the middle of the bar.
     * The apps are laid out in the exact middle with the launcher part on their left, which leaves
     * the group left of centre; this moves both right so the group's middle is the bar's middle,
     * as far as the tray on the right leaves room.
     */
    private fun centreStartGroup() {
        val bar = dock ?: return
        val nav = bar.findViewById<View>(R.id.nav_panel)
        val apps = bar.findViewById<View>(R.id.apps_lv)
        val tray = bar.findViewById<View>(R.id.system_tray)
        if (shellLayout != ShellLayout.CENTERED || nav.width == 0) {
            nav.translationX = 0f; apps.translationX = 0f
            return
        }
        val room = (tray.left - apps.right - Utils.dpToPx(context, 12)).coerceAtLeast(0)
        val shift = (nav.width / 2f).coerceAtMost(room.toFloat())
        nav.translationX = shift
        apps.translationX = shift
    }

    private fun placeRunningApps() {
        val layoutParams = RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT
        )
        val navPanel = dock!!.findViewById<View>(R.id.nav_panel)
        val navParams = navPanel.layoutParams as RelativeLayout.LayoutParams
        navParams.removeRule(RelativeLayout.ALIGN_PARENT_START)
        navParams.removeRule(RelativeLayout.START_OF)
        when (shellLayout) {
            ShellLayout.BAR_DOCK -> {
                layoutParams.width = RelativeLayout.LayoutParams.WRAP_CONTENT
                layoutParams.addRule(RelativeLayout.END_OF, R.id.nav_panel)
                layoutParams.addRule(RelativeLayout.CENTER_VERTICAL)
                navParams.addRule(RelativeLayout.ALIGN_PARENT_START)
            }

            ShellLayout.CENTERED -> {
                // Apps in the middle, with the launcher button riding on their left. The whole
                // group is then moved right by half of what sits left of the apps, so the group
                // (heart, launcher, search, apps) is what is centred, as on Windows 11.
                layoutParams.width = RelativeLayout.LayoutParams.WRAP_CONTENT
                layoutParams.addRule(RelativeLayout.CENTER_IN_PARENT)
                navParams.addRule(RelativeLayout.START_OF, R.id.apps_lv)
                val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> centreStartGroup() }
                navPanel.addOnLayoutChangeListener(listener)
                dock!!.findViewById<View>(R.id.apps_lv).addOnLayoutChangeListener(listener)
            }

            ShellLayout.SHELF -> {
                layoutParams.width = RelativeLayout.LayoutParams.WRAP_CONTENT
                layoutParams.addRule(RelativeLayout.CENTER_IN_PARENT)
                navParams.addRule(RelativeLayout.ALIGN_PARENT_START)
            }

            ShellLayout.CLASSIC -> {
                layoutParams.addRule(RelativeLayout.END_OF, R.id.nav_panel)
                layoutParams.addRule(RelativeLayout.START_OF, R.id.system_tray)
                layoutParams.addRule(RelativeLayout.CENTER_VERTICAL)
                navParams.addRule(RelativeLayout.ALIGN_PARENT_START)
            }
        }
        navPanel.layoutParams = navParams
        tasksGv.layoutParams = layoutParams
    }

    private fun loadPinnedApps() {
        pinnedApps = AppUtils.getPinnedApps(context, AppUtils.DOCK_PINNED_LIST)
    }

    private fun updateRunningTasks(recreateAdapter: Boolean = false) {
        if (draggingDockIcon) return
        val now = System.currentTimeMillis()
        if (now - lastUpdate < 500 && !recreateAdapter)
            return
        lastUpdate = now

        val apps = ArrayList<DockApp>()
        // The terminal is the first app in the dock, ahead of the pinned apps.
        ContextCompat.getDrawable(context, R.drawable.ic_terminal_app)?.let {
            apps.add(DockApp(getString(R.string.terminal), TERMINAL_KEY, it))
        }
        if (::pinnedApps.isInitialized)
            pinnedApps.forEach { pinnedApp ->
                apps.add(DockApp(pinnedApp.name, pinnedApp.packageName, pinnedApp.icon))
            }

        // An entry is its icon plus 12dp of side margins; icons are smaller in the strip.
        val gridSize = if (dockInReservedStrip) dockHeight - Utils.dpToPx(context, 3)
        else Utils.dpToPx(context, 52)

        //TODO: We can eliminate another for
        //TODO: Don't do anything if tasks has not changed
        val nApps =
            if (orientation == Configuration.ORIENTATION_PORTRAIT) maxApps else maxAppsLandscape
        if (systemApp || DeviceUtils.hasShizukuPermission()) {
            if (systemApp)
                tasks = AppUtils.getRunningTasks(activityManager, null, packageManager, nApps)
            else if (DeviceUtils.hasShizukuPermission())
                tasks = AppUtils.getRunningTasks(
                    activityManager,
                    activityManagerWrapper,
                    packageManager,
                    nApps
                )
            for (j in 1..tasks.size) {
                val task = tasks[tasks.size - j]
                val index = AppUtils.containsTask(apps, task)
                if (index != -1)
                    apps[index].addTask(task)
                else
                    apps.add(DockApp(task))
            }
        } else {
            tasks = AppUtils.getRecentTasks(context, nApps)
            tasks.reversed().forEach { task ->
                val index = AppUtils.containsTask(apps, task)
                if (index == -1)
                    apps.add(DockApp(task))
            }
        }

        // Finder has its own fixed place at the head of the dock.
        if (barDockLayout) finderPackage?.let { finder -> apps.removeAll { it.packageName == finder } }

        tasksGv.layoutParams.width = gridSize * apps.size
        val adapter = tasksGv.adapter
        if (adapter is DockAppAdapter && !recreateAdapter)
            adapter.updateApps(apps)
        else
            tasksGv.adapter = DockAppAdapter(
                context, apps, this, iconPackUtils,
                maxHeight = if (dockInReservedStrip) dockHeight - Utils.dpToPx(context, 4) else 0,
                plainIcons = shellLayout != ShellLayout.SHELF,
                indicator = when (shellLayout) {
                    ShellLayout.CENTERED, ShellLayout.CLASSIC -> DockAppAdapter.INDICATOR_LINE
                    else -> DockAppAdapter.INDICATOR_DOT
                },
                dragStarter = object : DockAppAdapter.DragStarter {
                    override fun canDrag(position: Int) = position in 1..pinnedApps.size
                    override fun startDrag(holder: RecyclerView.ViewHolder) = dockDragHelper.startDrag(holder)
                }
            )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        orientation = newConfig.orientation
        orientationValue =
            if (orientation == Configuration.ORIENTATION_PORTRAIT) "" else "_landscape"
        // The system can report a configuration change to a service it has created but not yet
        // connected (right after the app was killed and restarted). There is no dock to update
        // then, and touching it crashed the process, twice in a row, before the desktop came back.
        if (serviceStopped || !::context.isInitialized || dock == null) return
        updateRunningTasks()
        updateNavigationBar()
        updateQuickSettings()
        updateBatteryBtn()
        if (appMenuVisible)
            hideAppMenu()
    }

    private fun updateDockShape() {
        dockLayout.setBackgroundResource(
            if (barDockLayout || sharedPreferences.getBoolean(
                    "round_dock",
                    false
                )
            ) R.drawable.round_rect else R.drawable.rect
        )
        updateDockBackgroundColor()
    }

    private fun updateNavigationBar() {
        appsBtn.visibility =
            if (sharedPreferences.getBoolean(
                    "enable_nav_apps$orientationValue",
                    true
                )
            ) View.VISIBLE else View.GONE
        backBtn.visibility =
            if (sharedPreferences.getBoolean(
                    "enable_nav_back$orientationValue",
                    true
                )
            ) View.VISIBLE else View.GONE
        homeBtn.visibility =
            if (sharedPreferences.getBoolean(
                    "enable_nav_home$orientationValue",
                    true
                )
            ) View.VISIBLE else View.GONE
        recentBtn.visibility = if (sharedPreferences.getBoolean(
                "enable_nav_recents$orientationValue",
                true
            )
        ) View.VISIBLE else View.GONE
        assistBtn.visibility = if (sharedPreferences.getBoolean(
                "enable_nav_assist$orientationValue",
                false
            )
        ) View.VISIBLE else View.GONE
        if (barDockLayout) {
            // Apps only: keep the launcher button, drop Back / Home / Recents / Assistant.
            listOf(backBtn, homeBtn, recentBtn, assistBtn).forEach { it.visibility = View.GONE }
        } else if (gestureNavigation) {
            listOf(backBtn, homeBtn, recentBtn).forEach { it.visibility = View.GONE }
        }
        // The Windows taskbars have no assistant button; ChromeOS keeps the heart in that slot.
        if (shellLayout.isWindows) assistBtn.visibility = View.GONE
    }

    /** Set while a bar shows the network readout; runs it again at once, for when the pin changes. */
    private var networkRefresh: (() -> Unit)? = null

    private fun networkPinned() = sharedPreferences.getBoolean(NetworkStatus.PREF_PINNED, true)

    /**
     * Live download/upload speed and mobile signal for the bar, refreshed every second. It follows
     * the connection: it shows "Offline" with no link, the speed with a link, a crossed signal icon
     * with no SIM or no service, and nothing at all in airplane mode or once it has been unpinned.
     * Press and hold (or right-click) it to unpin; pin it again from the bar's menu or Appearance.
     */
    private fun startNetworkIndicators(bar: View, windowsTray: Boolean = false) {
        val speed = bar.findViewById<TextView>(R.id.net_speed)
        val signal = bar.findViewById<ImageView>(R.id.sim_signal)
        val type = bar.findViewById<TextView>(R.id.sim_type)
        val drawable = io.github.mackdex.utils.SignalDrawable(0)
        signal.setImageDrawable(drawable)
        val status = NetworkStatus(this) { sharedPreferences.getString("sim_lte_label", "4G") ?: "4G" }
        status.start()
        val pieces = listOf<View>(speed, signal, type)
        pieces.forEach { piece ->
            piece.setOnLongClickListener { showNetworkMenu(speed); true }
            piece.setOnContextClickListener { showNetworkMenu(speed); true }
        }

        lateinit var tick: Runnable
        tick = Runnable {
            if (!bar.isAttachedToWindow || serviceStopped) return@Runnable
            // Nobody can see the tray while the screen is off or the bar is hidden (lock
            // screen): look again in a while instead of polling the radios every second.
            if (!bar.isShown || bar.display?.state != Display.STATE_ON) {
                bar.postDelayed(tick, 5000)
                return@Runnable
            }
            updateTray(bar, extrasOnly = windowsTray)
            if (!networkPinned()) {
                pieces.forEach { it.isVisible = false }
                bar.postDelayed(tick, 3000)
                return@Runnable
            }
            val now = status.sample()
            if (now.airplane) {
                // The aeroplane (from updateTray) stands in for the readout.
                pieces.forEach { it.isVisible = false }
                bar.postDelayed(tick, 2000)
                return@Runnable
            }
            speed.isVisible = true
            if (now.link == NetworkStatus.Link.OFFLINE) {
                speed.text = getString(R.string.net_offline)
                speed.alpha = 0.6f
            } else {
                speed.text = "↓ ${NetworkStatus.format(now.downBytesPerSecond)}\n↑ ${NetworkStatus.format(now.upBytesPerSecond)}"
                // Dim while nothing moves, so activity stands out at a glance.
                speed.alpha = if (now.idle) 0.65f else 1f
            }

            // No SIM (or one that is locked): a greyed-out, crossed icon and no label.
            // A SIM without service (out of range): the same icon, no label.
            signal.isVisible = true
            drawable.crossed = !now.inService
            drawable.bars = now.bars
            type.text = now.type
            type.isVisible = now.type.isNotEmpty()
            signal.contentDescription = when {
                !now.simReady -> getString(R.string.net_no_sim)
                !now.inService -> getString(R.string.net_no_service)
                else -> getString(R.string.net_signal_description, now.type, now.bars)
            }
            drawable.invalidateSelf()
            bar.postDelayed(tick, 1000)
        }
        networkRefresh = { bar.removeCallbacks(tick); bar.post(tick) }
        bar.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                status.stop()
                bar.removeCallbacks(tick)
                if (networkRefresh != null && bar.isAttachedToWindow.not()) networkRefresh = null
            }
        })
        bar.post(tick)
    }

    /** Unpin (or pin) the speed and SIM readout, from a press and hold on it. */
    private fun showNetworkMenu(anchor: View) {
        val pinned = networkPinned()
        val label = getString(if (pinned) R.string.net_unpin else R.string.net_pin)
        if (barDockLayout) showBarMenu(anchor, listOf(MenuEntry(label) { setNetworkPinned(!pinned) }))
        else showTaskbarPopup(anchor, 250) { entry(label) { setNetworkPinned(!pinned) } }
    }

    private fun setNetworkPinned(pinned: Boolean) {
        sharedPreferences.edit { putBoolean(NetworkStatus.PREF_PINNED, pinned) }
    }


    /**
     * The right side of the macOS menu bar follows the system: an icon shows only while its switch
     * is on (Bluetooth, Wi-Fi, Do Not Disturb, Night Light, Dark Style, Battery Saver, Rotation Lock),
     * the sound icon only when the ringer is on vibrate or silent, and airplane mode swaps Wi-Fi,
     * SIM and speed for an aeroplane.
     */
    private fun updateTray(bar: View, extrasOnly: Boolean = false) {
        fun icon(id: Int) = bar.findViewById<ImageView>(id)
        fun show(id: Int, on: Boolean) = icon(id).apply {
            isVisible = on
            setColorFilter(android.graphics.Color.WHITE)
        }
        val global = { key: String -> Settings.Global.getInt(contentResolver, key, 0) }
        val airplane = global(Settings.Global.AIRPLANE_MODE_ON) == 1
        show(R.id.tray_airplane, airplane)
        show(R.id.tray_dnd, global("zen_mode") != 0)
        show(R.id.tray_night, Settings.Secure.getInt(contentResolver, "night_display_activated", 0) == 1)
        val nightMode = Settings.Secure.getInt(contentResolver, "ui_night_mode", 0)
        val dark = when (nightMode) {
            2 -> true
            1 -> false
            else -> resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        show(R.id.tray_dark, dark)
        show(R.id.tray_saver, (getSystemService(POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode)
        show(R.id.tray_rotation, Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0)
        // Bluetooth only while it is on, in every layout, and checked on each pass so that an icon
        // can never linger after it was switched off. (The bar's own setting can still hide it.)
        val bluetoothWanted = bluetoothIsOn() &&
                (barDockLayout || sharedPreferences.getBoolean("enable_qs_bluetooth$orientationValue", true))
        if (barDockLayout) show(R.id.bluetooth_btn, bluetoothWanted).setImageResource(R.drawable.ic_bluetooth)
        else icon(R.id.bluetooth_btn).apply { isVisible = bluetoothWanted; setImageResource(R.drawable.ic_bluetooth) }
        if (extrasOnly) {
            // In airplane mode the SIM has no signal to show.
            if (airplane) for (id in listOf(R.id.sim_signal, R.id.sim_type)) bar.findViewById<View>(id).visibility = View.GONE
            return
        }
        show(R.id.wifi_btn, !airplane && wifiManager.isWifiEnabled)
        for (id in listOf(R.id.net_speed, R.id.sim_signal, R.id.sim_type)) {
            if (airplane) bar.findViewById<View>(id).visibility = View.GONE
        }
        val ringer = (getSystemService(AUDIO_SERVICE) as android.media.AudioManager).ringerMode
        show(R.id.volume_btn, ringer != android.media.AudioManager.RINGER_MODE_NORMAL).setImageResource(
            if (ringer == android.media.AudioManager.RINGER_MODE_VIBRATE) R.drawable.ic_vibrate else R.drawable.ic_volume_off
        )
    }

    private fun updateQuickSettings() {
        if (shellLayout.isWindows || shellLayout == ShellLayout.SHELF) dock?.let { updateTray(it, extrasOnly = true) }
        if (barDockLayout) {
            // The top bar always shows the full tray; the dock's own tray is hidden.
            listOf(batteryBtn, dateTv, statusArea)
                .forEach { it.isVisible = true }
            notificationBtn.visibility = View.GONE
            pinBtn.isVisible = false
            return
        }
        val notifEnabled = sharedPreferences.getBoolean("enable_qs_notif$orientationValue", true)
        if (shellLayout.isWindows) updateNotificationCount() else notificationBtn.isVisible = notifEnabled

        val bluetoothEnabled =
            sharedPreferences.getBoolean("enable_qs_bluetooth$orientationValue", true)
        // Only a Bluetooth that is on is worth a place in the tray.
        bluetoothBtn.isVisible = bluetoothEnabled && bluetoothIsOn()

        val batteryEnabled =
            sharedPreferences.getBoolean("enable_qs_battery$orientationValue", true)
        batteryBtn.isVisible = batteryEnabled

        val wifiEnabled = sharedPreferences.getBoolean("enable_qs_wifi$orientationValue", true)
        wifiBtn.isVisible = wifiEnabled

        pinBtn.isVisible = sharedPreferences.getBoolean("enable_qs_pin$orientationValue", true)

        val volumeEnabled = sharedPreferences.getBoolean("enable_qs_vol$orientationValue", true)
        volumeBtn.isVisible = volumeEnabled

        dateTv.isVisible = sharedPreferences.getBoolean("enable_qs_date$orientationValue", true)

        val statusEnabled = bluetoothEnabled || batteryEnabled || wifiEnabled || volumeEnabled
        statusArea.isVisible = notifEnabled || statusEnabled
        statusArea.setPadding(if (statusEnabled) Utils.dpToPx(context, 4) else 0)
    }

    private fun launchAssistant() {
        val assistant = sharedPreferences.getString("app_assistant", "")
        if (assistant!!.isNotEmpty()) launchApp(null, assistant) else {
            // The Gemini app when installed; else the assistant the system has chosen, then the
            // Google app, then whatever answers the intent (which may open a chooser).
            if (packageManager.getLaunchIntentForPackage("com.google.android.apps.bard") != null) {
                launchApp(null, "com.google.android.apps.bard")
                return
            }
            val chosen = Settings.Secure.getString(contentResolver, "assistant")
                ?.let { android.content.ComponentName.unflattenFromString(it)?.packageName }
            val candidates = listOfNotNull(chosen, "com.google.android.googlequicksearchbox", null).distinct()
            for (pkg in candidates) {
                try {
                    startActivity(
                        Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .apply { if (pkg != null) setPackage(pkg) }
                    )
                    return
                } catch (_: ActivityNotFoundException) {
                }
            }
        }
    }

    private fun openBluetoothSettings() {
        launchApp(
            null, null,
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        )
    }

    private fun openWiFiSettings() {
        launchApp(
            null, null,
            Intent(Settings.ACTION_WIFI_SETTINGS)
        )
    }

    private fun showSystemWiFiPanel() {
        startActivity(Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun toggleQuickSettingsPanel(selectedTab: Int = 0) {
        // A tap on the top bar while the panel is open first closes it as an outside touch;
        // without this guard the same tap would then reopen it.
        if (SystemClock.uptimeMillis() - quickSettingsHiddenAt < QS_REOPEN_GUARD_MS)
            return
        if (!quickSettingsPanelVisible)
            showQuickSettingsPanel(selectedTab)
        else
            hideQuickSettingsPanel()
    }

    private fun hideQuickSettingsPanel() {
        quickSettingsHiddenAt = SystemClock.uptimeMillis()
        windowManager.removeView(quickSettingsPanel)
        quickSettingsPanelVisible = false
        quickSettingsPanel = null
        notificationsLv = null
        wifiButton = null
        bluetoothButton = null
    }

    @SuppressLint("ClickableViewAccessibility", "MissingPermission")
    private fun showQuickSettingsPanel(selectedTab: Int = 0) {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val layoutParams = Utils.makeWindowParams(
            Utils.dpToPx(context, 400), Utils.dpToPx(context, 305), context,
            preferSecondaryDisplay
        )
        layoutParams.flags =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        layoutParams.x = Utils.dpToPx(context, 2)
        if (barDockLayout) {
            layoutParams.y = Utils.dpToPx(context, 4) + topBarHeight
            layoutParams.gravity = Gravity.TOP or Gravity.END
        } else {
            layoutParams.y = Utils.dpToPx(context, 2) + dockHeight
            layoutParams.gravity = Gravity.BOTTOM or Gravity.END
        }
        quickSettingsPanel =
            LayoutInflater.from(ContextThemeWrapper(context, R.style.AppTheme_Dock))
                .inflate(R.layout.quick_settings_panel, null) as LinearLayout
        quickSettingsPanel!!.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE
                && (barDockLayout || event.y < quickSettingsPanel!!.measuredHeight || event.x < quickSettingsPanel!!.x)
            )
                hideQuickSettingsPanel()

            false
        }
        val tabLayout = quickSettingsPanel!!.findViewById<TabLayout>(R.id.qs_tab_layout)
        val notificationArea =
            quickSettingsPanel!!.findViewById<LinearLayout>(R.id.notifications_layout)
        val quickSettingsArea =
            quickSettingsPanel!!.findViewById<LinearLayout>(R.id.quick_settings_layout)
        val cancelAllButton = quickSettingsPanel!!.findViewById<ImageView>(R.id.cancel_all_n_btn)
        cancelAllButton.setOnClickListener { notificationBridge?.cancelAll() }
        val volumeButton = quickSettingsPanel!!.findViewById<ImageView>(R.id.volume_btn)
        val volumeSeekbar = quickSettingsPanel!!.findViewById<SeekBar>(R.id.volume_seekbar)
        val brightnessButton = quickSettingsPanel!!.findViewById<ImageView>(R.id.brightness_btn)
        val brightnessSeekbar = quickSettingsPanel!!.findViewById<SeekBar>(R.id.brightness_seekbar)
        brightnessSeekbar.progress =
            DeviceUtils.getSystemSetting(this, Settings.System.SCREEN_BRIGHTNESS, "0").toInt()
        val canWriteSettings = DeviceUtils.canWriteSettings(this)
        brightnessSeekbar.setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(
                p0: SeekBar?,
                p1: Int,
                p2: Boolean
            ) {
                if (canWriteSettings) {
                    DeviceUtils.putSystemSetting(
                        this@DockService,
                        Settings.System.SCREEN_BRIGHTNESS,
                        p1.toString()
                    )
                } else
                    showSettingsPermissionDialog()
            }

            override fun onStartTrackingTouch(p0: SeekBar?) {

            }

            override fun onStopTrackingTouch(p0: SeekBar?) {

            }
        })
        volumeSeekbar.max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        volumeSeekbar.progress = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeSeekbar.setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
            }

            override fun onStartTrackingTouch(p1: SeekBar) {}
            override fun onStopTrackingTouch(p1: SeekBar) {}
        })

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(p0: TabLayout.Tab?) {
                notificationArea.isVisible = p0!!.position == 0
                cancelAllButton.isVisible = p0.position == 0
                quickSettingsArea.isVisible = p0.position == 1
            }

            override fun onTabUnselected(p0: TabLayout.Tab?) {

            }

            override fun onTabReselected(p0: TabLayout.Tab?) {

            }

        })
        tabLayout.selectTab(tabLayout.getTabAt(selectedTab))
        ColorUtils.applySecondaryColor(context, sharedPreferences, volumeButton)
        wifiButton = quickSettingsPanel!!.findViewById(R.id.wifi_btn)
        val wifiTile = quickSettingsPanel!!.findViewById<LinearLayout>(R.id.wifi_tile)
        bluetoothButton = quickSettingsPanel!!.findViewById<ImageView>(R.id.bluetooth_btn)
        val bluetoothTile = quickSettingsPanel!!.findViewById<LinearLayout>(R.id.bluetooth_tile)
        val notificationsBtn = quickSettingsPanel!!.findViewById<ImageView>(R.id.notifications_btn)
        val orientationBtn = quickSettingsPanel!!.findViewById<ImageView>(R.id.btn_orientation)
        val touchModeBtn = quickSettingsPanel!!.findViewById<ImageView>(R.id.btn_touch_mode)
        val screenshotBtn = quickSettingsPanel!!.findViewById<ImageView>(R.id.btn_screenshot)
        val screencapBtn = quickSettingsPanel!!.findViewById<ImageView>(R.id.btn_screencast)
        val settingsBtn = quickSettingsPanel!!.findViewById<ImageView>(R.id.btn_settings)
        wifiButton!!.setOnClickListener {
            if (DeviceUtils.hasShizukuPermission() && wifiManagerWrapper?.isAlive() == true)
                wifiManagerWrapper?.setWifiEnabled(!wifiManager.isWifiEnabled)
            else {
                showSystemWiFiPanel()
                hideQuickSettingsPanel()
            }
        }
        wifiTile.setOnClickListener {
            showSystemWiFiPanel()
            hideQuickSettingsPanel()
        }

        bluetoothButton?.setOnClickListener {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                if (!bluetoothManager.adapter.isEnabled)
                    bluetoothManager.adapter?.enable()
                else
                    bluetoothManager.adapter?.disable()
            } else {
                if (DeviceUtils.hasShizukuPermission() && bluetoothManagerWrapper?.isAlive() == true)
                    bluetoothManagerWrapper?.setBluetoothEnabled(!bluetoothManager.adapter.isEnabled)
                else {
                    openBluetoothSettings()
                }
            }
        }
        bluetoothTile.setOnClickListener {
            openBluetoothSettings()
        }

        notificationsLv = quickSettingsPanel!!.findViewById(R.id.notification_lv)

        ColorUtils.applySecondaryColor(context, sharedPreferences, wifiTile)
        ColorUtils.applySecondaryColor(context, sharedPreferences, bluetoothTile)
        ColorUtils.applySecondaryColor(context, sharedPreferences, brightnessButton)
        ColorUtils.applySecondaryColor(context, sharedPreferences, notificationsBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, orientationBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, touchModeBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, screencapBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, screenshotBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, settingsBtn)
        touchModeBtn.setOnClickListener {
            hideQuickSettingsPanel()
            DockLayoutDialog(context, true)
        }
        orientationBtn.setImageResource(
            if (sharedPreferences.getBoolean(
                    "lock_landscape",
                    true
                )
            ) R.drawable.ic_screen_rotation_off else R.drawable.ic_screen_rotation_on
        )
        orientationBtn.setOnClickListener {
            sharedPreferences.edit {
                putBoolean("lock_landscape", !sharedPreferences.getBoolean("lock_landscape", true))
            }
            orientationBtn
                .setImageResource(
                    if (sharedPreferences.getBoolean(
                            "lock_landscape",
                            true
                        )
                    ) R.drawable.ic_screen_rotation_off else R.drawable.ic_screen_rotation_on
                )
        }
        screenshotBtn.setOnClickListener {
            hideQuickSettingsPanel()
            takeScreenshot()
        }
        screencapBtn.setOnClickListener {
            hideQuickSettingsPanel()
            launchApp("standard", sharedPreferences.getString("app_rec", "")!!)
        }
        settingsBtn.setOnClickListener {
            hideQuickSettingsPanel()
            launchApp("standard", packageName)
        }
        notificationsBtn.setImageResource(
            if (sharedPreferences.getBoolean(
                    "show_notifications",
                    true
                )
            ) R.drawable.ic_notifications else R.drawable.ic_notifications_off
        )
        notificationsBtn.setOnClickListener {
            val showNotifications = sharedPreferences.getBoolean("show_notifications", true)
            sharedPreferences.edit { putBoolean("show_notifications", !showNotifications) }
            notificationsBtn.setImageResource(
                if (!showNotifications) R.drawable.ic_notifications else R.drawable.ic_notifications_off
            )
            if (showNotifications) Toast.makeText(
                context,
                R.string.popups_disabled,
                Toast.LENGTH_LONG
            ).show()
        }
        ColorUtils.applyMainColor(context, sharedPreferences, quickSettingsPanel!!)
        windowManager.addView(quickSettingsPanel, layoutParams)
        quickSettingsPanelVisible = true
        updateNotificationArea()
        updateWiFiStatus()
        updateBluetoothStatus()
    }

    /** Notifications to list in a panel: hidden apps removed, playing media first. */
    private fun panelNotifications(): Array<StatusBarNotification> {
        val all = notificationBridge?.notifications ?: return emptyArray()
        val ignoredApps = sharedPreferences.getStringSet("ignored_notifications_panel", setOf())!!
        return all.filterNotNull().filterNot { ignoredApps.contains(it.packageName) }
            .sortedWith(
                compareByDescending { AppUtils.isMediaNotification(it.notification) && it.isOngoing })
            .toTypedArray()
    }

    private fun updateNotificationArea() {
        if (notificationBridge?.notifications != null) {
            val notifications = panelNotifications()
            var adapter = notificationsLv!!.adapter
            if (adapter is NotificationAdapter)
                adapter.updateNotifications(notifications)
            else {
                adapter = NotificationAdapter(
                    context,
                    notifications,
                    this
                )
                notificationsLv!!.adapter = adapter
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showPowerMenu() {
        val layoutParams = Utils.makeWindowParams(
            Utils.dpToPx(context, 400),
            Utils.dpToPx(context, 120), context, preferSecondaryDisplay
        )
        layoutParams.gravity = Gravity.CENTER
        layoutParams.x = Utils.dpToPx(context, 10)
        layoutParams.flags = (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        powerMenu = LayoutInflater.from(context).inflate(R.layout.power_menu, null) as LinearLayout
        powerMenu!!.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE)
                hidePowerMenu()

            false
        }
        val powerOffBtn = powerMenu!!.findViewById<ImageButton>(R.id.power_off_btn)
        val restartBtn = powerMenu!!.findViewById<ImageButton>(R.id.restart_btn)
        val softRestartBtn = powerMenu!!.findViewById<ImageButton>(R.id.soft_restart_btn)
        val lockBtn = powerMenu!!.findViewById<ImageButton>(R.id.lock_btn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, powerOffBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, restartBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, softRestartBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, lockBtn)
        powerOffBtn.setOnClickListener {
            hidePowerMenu()
            DeviceUtils.shutdown()
        }
        restartBtn.setOnClickListener {
            hidePowerMenu()
            DeviceUtils.reboot()
        }
        softRestartBtn.setOnClickListener {
            hidePowerMenu()
            DeviceUtils.softReboot()
        }
        lockBtn.setOnClickListener {
            hidePowerMenu()
            lockScreen()
        }
        ColorUtils.applyMainColor(context, sharedPreferences, powerMenu!!)
        windowManager.addView(powerMenu, layoutParams)
        topRightCorner!!.visibility = if (sharedPreferences.getBoolean(
                "enable_corner_top_right",
                false
            )
        ) View.VISIBLE else View.GONE
        powerMenuVisible = true
    }

    private fun hidePowerMenu() {
        val menu = powerMenu
        powerMenu = null
        powerMenuVisible = false
        if (menu != null && menu.isAttachedToWindow) try { windowManager.removeViewImmediate(menu) } catch (_: IllegalArgumentException) {}
    }

    fun applyTheme() {
        updateDockBackgroundColor()
        ColorUtils.applyMainColor(context, sharedPreferences, appMenu!!)
        ColorUtils.applySecondaryColor(context, sharedPreferences, searchEntry)
        ColorUtils.applySecondaryColor(context, sharedPreferences, backBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, homeBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, recentBtn)
        // On ChromeOS this button is the support heart, which keeps its white circle.
        if (shellLayout != ShellLayout.SHELF) ColorUtils.applySecondaryColor(context, sharedPreferences, assistBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, pinBtn)
        ColorUtils.applySecondaryColor(context, sharedPreferences, powerBtn)
        // In the top bar the tray has no chip background to tint.
        if (statusArea.background != null)
            ColorUtils.applySecondaryColor(context, sharedPreferences, statusArea)
    }

    private fun updateCorners() {
        topRightCorner!!.visibility = if (sharedPreferences.getBoolean(
                "enable_corner_top_right",
                false
            )
        ) View.VISIBLE else View.GONE
        bottomRightCorner!!.visibility = if (sharedPreferences.getBoolean(
                "enable_corner_bottom_right",
                false
            )
        ) View.VISIBLE else View.GONE
    }

    private fun updateMenuIcon() {
        val iconUri = sharedPreferences.getString("menu_icon_uri", "default")
        if (iconUri == "default") appsBtn.setImageResource(R.drawable.ic_apps_menu) else {
            try {
                val icon = iconUri?.toUri()
                if (icon != null)
                    appsBtn.setImageURI(icon)
            } catch (_: Exception) {
            }
        }
    }

    private fun updateBatteryBtn() {
        batteryReceiver.attach(batteryBtn)
        if (barDockLayout || sharedPreferences.getBoolean("show_battery_level$orientationValue", false)) {
            batteryReceiver.showLevel = true
            batteryBtn.text = "${batteryReceiver.level}%"
        } else {
            batteryReceiver.showLevel = false
            batteryBtn.text = ""
        }
    }

    private fun toggleFavorites(visible: Boolean) {
        favoritesGv.visibility = if (visible) View.VISIBLE else View.GONE
        appsSeparator.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun loadFavoriteApps() {
        val apps = AppUtils.getPinnedApps(context, AppUtils.PINNED_LIST)
        toggleFavorites(apps.isNotEmpty())
        val menuFullscreen = sharedPreferences.getBoolean("app_menu_fullscreen", false)
        val phoneLayout = sharedPreferences.getInt("dock_layout", -1) == 0
        favoritesGv.adapter =
            AppAdapter(context, apps, this, menuFullscreen && !phoneLayout, iconPackUtils)
    }

    fun takeScreenshot() {
        performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
    }

    private fun lockScreen() {
        performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    }

    private fun updateHandlePositionValues() {
        val position = sharedPreferences.getString("handle_position", "start")
        handleLayoutParams.gravity =
            Gravity.BOTTOM or if (position == "start") Gravity.START else Gravity.END
        if (position == "end") {
            dockHandle!!.setBackgroundResource(R.drawable.dock_handle_bg_end)
            dockHandle!!.setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_expand_left,
                0,
                0,
                0
            )
        } else {
            dockHandle!!.setBackgroundResource(R.drawable.dock_handle_bg_start)
            dockHandle!!.setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_expand_right,
                0,
                0,
                0
            )
        }
    }

    private fun updateHandlePosition() {
        updateHandlePositionValues()
        windowManager.updateViewLayout(dockHandle, handleLayoutParams)
    }

    private fun updateDockBackgroundColor() {
        ColorUtils.applyMainColor(context, sharedPreferences, dockLayout)
        if (sharedPreferences.getBoolean("override_dock_background_alpha", false))
            applyDockAlpha()
        // Each layout has its own bar surface; the theme colour only applies to panels.
        dockLayout.setBackgroundResource(
            when (shellLayout) {
                ShellLayout.BAR_DOCK -> R.drawable.dock_glass
                ShellLayout.CENTERED -> R.drawable.taskbar_win11
                ShellLayout.CLASSIC -> R.drawable.taskbar_win10
                ShellLayout.SHELF -> R.drawable.shelf_bg
            }
        )
        dockLayout.backgroundTintList = null
        dockLayout.background?.clearColorFilter()
    }

    private fun applyDockAlpha() {
        val alpha = sharedPreferences.getInt("dock_background_alpha", 255)
        dockLayout.background.alpha = alpha
    }

    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(motionEvent)
        return false
    }

    /** Receivers registered in onServiceConnected, released in onDestroy so none leak. */
    private val ownReceivers = mutableListOf<BroadcastReceiver>()

    override fun onDestroy() {
        // Switching desktop mode off restores the navigation mode right as the service stops:
        // a rebuild queued by that change would add windows with a token that is already gone.
        serviceStopped = true
        // Everything below is released on its own: one step failing (a receiver that was never
        // registered because the service stopped before it finished connecting) must not leave
        // the windows on screen or the rest registered.
        fun release(what: String, step: () -> Unit) {
            try { step() } catch (e: Exception) { Log.w("MackDex/Service", "Could not release $what", e) }
        }
        release("pending work") {
            if (::dockHandler.isInitialized) dockHandler.removeCallbacksAndMessages(null)
            frontAppHandler.removeCallbacksAndMessages(null)
            bannerHandler.removeCallbacksAndMessages(null)
            serviceScope.cancel()
            if (moveThreadStarted) { moveHandler.removeCallbacksAndMessages(null); moveThread.quitSafely() }
        }
        release("windows") { removeAllViews() }
        release("helper listener") { io.github.mackdex.engine.Engine.removeReadyListener(engineReadyListener) }
        ownReceivers.forEach { release("receiver") { unregisterReceiver(it) } }
        ownReceivers.clear()
        release("clipboard") { if (clipboardStarted) clipboardHistory.stop() }
        release("navigation observer") { navModeObserver?.let { contentResolver.unregisterContentObserver(it) }; navModeObserver = null }
        release("preference listener") { sharedPreferences.unregisterOnSharedPreferenceChangeListener(this) }
        release("lock receiver") { lockStateReceiver?.let { unregisterReceiver(it) }; lockStateReceiver = null }
        release("battery receiver") { if (::batteryReceiver.isInitialized) unregisterReceiver(batteryReceiver) }
        release("sound receiver") { if (::soundEventsReceiver.isInitialized) unregisterReceiver(soundEventsReceiver) }
        release("display listener") {
            if (::displayListener.isInitialized && ::displayManager.isInitialized) displayManager.unregisterDisplayListener(displayListener)
        }
        release("network callback") { connectivityManager.unregisterNetworkCallback(wifiNetworkCallback) }
        // The notification listener lives on in this process and would keep calling this service.
        release("notification callback") { notificationBridge?.registerCallback(null) }
        release("notification service") { unbindService(notificationServiceConnection) }
        notificationBridge = null
        super.onDestroy()
    }

    fun performNavAction(key: String) {
        val action = sharedPreferences.getString("${key}_long_action", "none")
        when (action) {
            NAV_LONG_ACTIONS[0] -> return
            NAV_LONG_ACTIONS[1] -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            NAV_LONG_ACTIONS[2] -> launchAssistant()
            NAV_LONG_ACTIONS[3] -> lockScreen()
            NAV_LONG_ACTIONS[4] -> performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
        }
    }

    private fun createViews() {
        context = DeviceUtils.getDisplayContext(this, preferSecondaryDisplay)
        windowManager = context.getSystemService(WINDOW_SERVICE) as WindowManager
        orientation = context.resources.configuration.orientation
        orientationValue =
            if (orientation == Configuration.ORIENTATION_PORTRAIT) "" else "_landscape"

        createDock()
        createHotCorners()
        createAppMenu()
        notificationLayout = NotificationLayout(
            context,
            sharedPreferences,
            object : NotificationLayout.NotificationCancelListener {
                override fun onNotificationCancel(key: String) {
                    notificationBridge?.mCancelNotification(key)
                }
            })
        windowManager.addView(
            notificationLayout!!.notificationLayout,
            notificationLayout!!.notificationLayoutParams
        )
        applyTheme()
    }

    private fun createDock() {
        dock = LayoutInflater.from(
            androidx.appcompat.view.ContextThemeWrapper(
                context,
                R.style.AppTheme_Dock
            )
        ).inflate(R.layout.dock, null) as HoverInterceptorLayout

        dockLayout = dock!!.findViewById(R.id.dock_layout)
        dockHandle = LayoutInflater.from(context).inflate(R.layout.dock_handle, null) as Button
        appsBtn = dock!!.findViewById(R.id.apps_btn)
        tasksGv = dock!!.findViewById(R.id.apps_lv)
        // The macOS dock never scrolls; leaving scrolling on would steal an icon drag.
        val keepStill = barDockLayout
        val layoutManager = object : LinearLayoutManager(context, HORIZONTAL, false) {
            override fun canScrollHorizontally() = !keepStill && super.canScrollHorizontally()
        }
        tasksGv.layoutManager = layoutManager
        dockDragHelper.attachToRecyclerView(tasksGv)
        backBtn = dock!!.findViewById(R.id.back_btn)
        homeBtn = dock!!.findViewById(R.id.home_btn)
        recentBtn = dock!!.findViewById(R.id.recents_btn)
        assistBtn = dock!!.findViewById(R.id.assist_btn)
        pinBtn = dock!!.findViewById(R.id.pin_btn)
        // In Bar + Dock the tray and clock live in the top bar; the ids are the same, so
        // everything below that updates or listens to them works on either host.
        topBar = if (barDockLayout) createTopBar() else null
        titleBar = if (barDockLayout) null else createTopBar(titleOnly = true)
        val trayHost: View = topBar ?: dock!!
        notificationBtn = trayHost.findViewById(R.id.notifications_btn)
        statusArea = trayHost.findViewById(R.id.status_area)
        bluetoothBtn = trayHost.findViewById(R.id.bluetooth_btn)
        wifiBtn = trayHost.findViewById(R.id.wifi_btn)
        volumeBtn = trayHost.findViewById(R.id.volume_btn)
        batteryBtn = trayHost.findViewById(R.id.battery_btn)
        dateTv = trayHost.findViewById(R.id.date_btn)
        dock!!.findViewById<View>(R.id.system_tray).isGone = barDockLayout
        dock!!.setOnHoverListener { _, event ->
            if (event.action == MotionEvent.ACTION_HOVER_ENTER) {
                if (dockLayout.isGone) showDock()
            } else if (event.action == MotionEvent.ACTION_HOVER_EXIT) if (dockLayout.isVisible) {
                hideDock(500)
            }
            // With a mouse, the dock names the item under the pointer.
            if (barDockLayout) {
                if (event.action == MotionEvent.ACTION_HOVER_EXIT) {
                    hideDockLabel()
                    magnifier.clear()
                } else {
                    updateDockLabel(event.rawX.toInt())
                    if (sharedPreferences.getBoolean("dock_magnification", true))
                        magnifier.hover(event.rawX.toInt(), dockIcons())
                }
            }
            false
        }
        gestureDetector = GestureDetector(context, object : OnSwipeListener() {
            override fun onSwipe(direction: Direction): Boolean {
                if (direction == Direction.DOWN) {
                    if (appMenuVisible) hideAppMenu() else unpinDock()
                } else if (direction == Direction.LEFT) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
                return true
            }
        })
        dock!!.setOnTouchListener(this)
        dockLayout.setOnTouchListener(this)
        dockHandle!!.alpha = prefFloat("handle_opacity", 0.5f)
        dockHandle!!.setOnClickListener { pinDock() }
        appsBtn.setOnClickListener { toggleAppMenu() }
        // Right-click on the start button or launcher: the layout switcher and the system shortcuts,
        // dressed as the layout in use (the counterpart of the macOS logo menu).
        appsBtn.setOnContextClickListener { if (!barDockLayout) { showTaskbarMenu(appsBtn); true } else false }
        appsBtn.setOnLongClickListener {
            if (shellLayout == ShellLayout.SHELF || shellLayout.isWindows) { showTaskbarMenu(appsBtn); return@setOnLongClickListener true }
            launchApp(
                null, null,
                Intent(Settings.ACTION_APPLICATION_SETTINGS)
            )
            true
        }
        assistBtn.setOnClickListener { if (shellLayout == ShellLayout.SHELF) openAccount(4) else launchAssistant() }

        backBtn.setOnClickListener { performGlobalAction(GLOBAL_ACTION_BACK) }
        backBtn.setOnLongClickListener {
            performNavAction("enable_nav_back")
            true
        }
        homeBtn.setOnClickListener { performGlobalAction(GLOBAL_ACTION_HOME) }
        homeBtn.setOnLongClickListener {
            performNavAction("enable_nav_home")
            true
        }
        recentBtn.setOnClickListener { toggleMissionControl() }
        recentBtn.setOnLongClickListener {
            if (shellLayout.isWindows || shellLayout == ShellLayout.SHELF) showAppSwitcher() else performNavAction("enable_nav_recents")
            true
        }

        notificationBtn.setOnClickListener {
            if (sharedPreferences.getBoolean("enable_notif_panel", true)) {
                if (DeviceUtils.isServiceRunning(this, NotificationService::class.java)) {
                    toggleQuickSettingsPanel()
                } else {
                    NotificationPermissionDialog(this, true)
                }
            } else performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        }
        pinBtn.setOnClickListener { togglePin() }
        statusArea.setOnClickListener {
            toggleQuickSettingsPanel(1)
        }
        dateTv.setOnClickListener {
            launchApp(
                null,
                sharedPreferences.getString("app_clock", "com.android.deskclock")!!
            )
        }
        dateTv.setOnLongClickListener {
            launchApp(
                null, null,
                Intent(Settings.ACTION_DATE_SETTINGS)
            )
            true
        }

        run {
            // In every layout the clock opens notifications and the tray opens the control
            // panel; they hang under the top bar, or sit above the taskbar.
            val center = NotificationCenter(context, windowManager, object : NotificationCenter.Host,
                NotificationAdapter.OnNotificationClickListener by this {
                override fun notifications() = panelNotifications()
                override fun clearAllNotifications() {
                    notificationBridge?.cancelAll()
                }

                override fun launch(intent: Intent) = launchApp(null, null, intent)
            })
            notificationCenter = center
            dateTv.setOnClickListener {
                if (DeviceUtils.isServiceRunning(this, NotificationService::class.java)) {
                    if (appMenuVisible) hideAppMenu()
                    if (spotlight.isShowing) spotlight.hide()
                    controlPanel?.hide()
                    center.toggle(panelOffset(), fromBottom = !barDockLayout)
                } else
                    NotificationPermissionDialog(this, true)
            }
            notificationBtn.setOnClickListener { dateTv.performClick() }
            val panel = ControlPanel(context, windowManager, object : ControlPanel.Actions {
                override fun takeScreenshot() = this@DockService.takeScreenshot()
                override fun snip() = this@DockService.startSnip()
                override fun clipboard() = this@DockService.toggleClipboard()
                override fun emoji() = this@DockService.toggleEmoji()
                override fun lockScreen() = this@DockService.lockScreen()
                override fun showPowerMenu() = this@DockService.showPowerMenu()
                override fun openShellSettings() = launchApp(null, packageName)
                override fun launch(intent: Intent) = launchApp(null, null, intent)
            })
            controlPanel = panel
            statusArea.setOnClickListener {
                if (appMenuVisible) hideAppMenu()
                if (spotlight.isShowing) spotlight.hide()
                notificationCenter?.hide()
                panel.toggle(panelOffset(), fromBottom = !barDockLayout)
            }
            statusArea.setOnLongClickListener {
                performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
                true
            }
        }

        val reserved = reservedDockHeight
        dockInReservedStrip = reserved > 0
        dockHeight = if (dockInReservedStrip) reserved else
            Utils.dpToPx(context, prefInt("dock_height", 56))
        dockLayoutParams = Utils.makeWindowParams(
            -1, dockHeight, context, preferSecondaryDisplay, accessibilityWindow = dockInReservedStrip
        )
        dockLayoutParams.screenOrientation =
            if (sharedPreferences.getBoolean("lock_landscape", false))
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED


        updateNavigationBar()
        updateQuickSettings()
        updateDockShape()
        updateMenuIcon()
        loadPinnedApps()
        placeRunningApps()

        applyTaskbarStyle()
        applyMacDockStyle()
        if (dockInReservedStrip) {
            // A full-width strip over the navigation buttons, with the dock centred in it.
            dockLayoutParams.gravity = Gravity.BOTTOM
            dockLayoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            dockLayoutParams.fitInsetsTypes = 0
            dockLayoutParams.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            if (barDockLayout) {
                // A dark strip with the dock as a pill in the middle of it.
                dock!!.setBackgroundColor(getColor(R.color.top_bar_background))
                (dock as LinearLayout).gravity = Gravity.CENTER
                dockLayout.layoutParams = dockLayout.layoutParams.apply {
                    width = ViewGroup.LayoutParams.WRAP_CONTENT
                    height = dockHeight - Utils.dpToPx(context, 4)
                }
            }
            // The taskbar layouts fill the strip themselves. Either way the buttons
            // shrink to fit its height.
            val buttonSize = dockHeight - Utils.dpToPx(context, 16)
            val finderBtn = dock!!.findViewById<ImageView>(R.id.dock_finder_btn)
            for (button in listOf(dock!!.findViewById<ImageView>(R.id.dock_heart_btn), finderBtn, appsBtn, backBtn, homeBtn, recentBtn, assistBtn)) {
                button.layoutParams = (button.layoutParams as LinearLayout.LayoutParams).apply {
                    width = buttonSize
                    height = buttonSize
                    val margin = Utils.dpToPx(context, 4)
                    setMargins(margin, margin, margin, margin)
                }
            }
        } else if (barDockLayout) {
            // Floating pill: the window hugs its content and sits just above the screen edge.
            dockLayoutParams.width = WindowManager.LayoutParams.WRAP_CONTENT
            dockLayoutParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            dockLayoutParams.y = Utils.dpToPx(context, FLOATING_DOCK_MARGIN_DP)
            dockLayout.layoutParams = dockLayout.layoutParams.apply {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
            }
        } else {
            dockLayoutParams.gravity = Gravity.BOTTOM or Gravity.START
        }
        dockWindowManager().addView(dock, dockLayoutParams)
        dock!!.findViewById<View>(R.id.tray_clipboard).setOnClickListener { toggleClipboard() }
        if (shellLayout.isWindows) {
            dock!!.findViewById<View>(R.id.tray_chevron).apply {
                isVisible = true
                setOnClickListener {
                    if (trayOverflow.isShowing) trayOverflow.hide() else {
                        if (appMenuVisible) hideAppMenu()
                        trayOverflow.show(dockHeight)
                    }
                }
            }
            startNetworkIndicators(dock!!, windowsTray = true)
            listOf(appsBtn, statusArea, dateTv).forEach { it.setBackgroundResource(if (shellLayout == ShellLayout.CLASSIC) R.drawable.win10_hover_bg else R.drawable.win_hover_bg) }
        }

        if (shellLayout == ShellLayout.SHELF) {
            // The Shelf's status area also shows state icons, SIM signal and the speed readout.
            startNetworkIndicators(dock!!, windowsTray = true)
            listOf(appsBtn, statusArea).forEach { it.setBackgroundResource(R.drawable.win_hover_bg) }
        }

        //Dock handle
        handleLayoutParams = Utils.makeWindowParams(
            Utils.dpToPx(context, 22), -2, context,
            preferSecondaryDisplay
        )
        updateHandlePositionValues()
        windowManager.addView(dockHandle, handleLayoutParams)
    }

    /** An accessibility overlay is the only window type that may draw over the status bar. */
    private fun topBarWindowManager() = getSystemService(WINDOW_SERVICE) as WindowManager

    /**
     * Builds the bar across the top of the screen. In Bar + Dock it is the full system bar.
     * In the taskbar layouts ([titleOnly]) it is only the title bar of a maximised app:
     * its name and window buttons, shown while such an app is in front.
     */
    private fun createTopBar(titleOnly: Boolean = false): View {
        val bar = LayoutInflater.from(ContextThemeWrapper(this, R.style.AppTheme_Dock))
            .inflate(R.layout.top_bar, null)
        topBarHeight = maxOf(
            DeviceUtils.getStatusBarHeight(context),
            Utils.dpToPx(context, TOP_BAR_MIN_HEIGHT_DP)
        )
        val params = Utils.makeWindowParams(
            -1, topBarHeight, this, accessibilityWindow = true
        )
        params.gravity = Gravity.TOP
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        params.fitInsetsTypes = 0
        params.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS

        topBarTitle = bar.findViewById(R.id.top_app_title)
        // The macOS layout wears macOS buttons: traffic lights ahead of the logo and only
        // back and forward at the other end. The other layouts keep the Windows-style set.
        val mac = barDockLayout && sharedPreferences.getBoolean("mac_window_buttons", true)
        windowControls = listOf(
            bar.findViewById(R.id.top_nav_controls),
            bar.findViewById(if (mac) R.id.top_traffic_lights else R.id.top_window_controls)
        )
        if (mac) {
            bar.findViewById<View>(R.id.top_recents_btn).isGone = true
            val close = bar.findViewById<ImageView>(R.id.top_tl_close)
            val minimize = bar.findViewById<ImageView>(R.id.top_tl_minimize)
            val zoom = bar.findViewById<ImageView>(R.id.top_tl_zoom)
            close.setOnClickListener { closeFrontApp() }
            minimize.setOnClickListener { minimizeFrontApp() }
            zoom.setOnClickListener { toggleMaximize() }
            zoom.setOnLongClickListener { showBarMenu(it, windowTileEntries()); true }
            bindTrafficLights(listOf(close, minimize, zoom))
        }
        bar.findViewById<View>(R.id.top_back_btn).setOnClickListener {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
        bar.findViewById<View>(R.id.top_forward_btn).setOnClickListener { goForward() }
        bar.findViewById<View>(R.id.top_spotlight_btn).setOnClickListener { toggleSpotlight() }
        bar.findViewById<View>(R.id.tray_clipboard).setOnClickListener { toggleClipboard() }
        bar.findViewById<View>(R.id.top_recents_btn).setOnClickListener { toggleMissionControl() }
        bar.findViewById<View>(R.id.top_minimize_btn).setOnClickListener { minimizeFrontApp() }
        bar.findViewById<View>(R.id.top_maximize_btn).setOnClickListener { toggleMaximize() }
        bar.findViewById<View>(R.id.top_maximize_btn).setOnLongClickListener { showBarMenu(it, windowTileEntries()); true }
        bar.findViewById<View>(R.id.top_close_btn).setOnClickListener { closeFrontApp() }
        // An app may already be in front when the bar is built, for example after a restart.
        scheduleFrontAppRefresh()
        bar.findViewById<View>(R.id.top_menu_btn).apply {
            setOnClickListener { showBarMenu(it, systemMenuEntries()) }
            setOnLongClickListener {
                launchApp(null, packageName)
                true
            }
        }
        // The bar covers the system status bar, so a swipe down on it opens the system shade.
        val swipe = GestureDetector(this, object : OnSwipeListener() {
            override fun onSwipe(direction: Direction): Boolean {
                if (direction == Direction.DOWN) performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                return direction == Direction.DOWN
            }
        })
        bar.setOnTouchListener { _, event -> swipe.onTouchEvent(event) }

        if (!titleOnly) {
            buildGlobalMenus(bar)
            bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (!fittingMenus) {
                    fittingMenus = true
                    bar.post {
                        fitBarMenus(bar)
                        fittingMenus = false
                    }
                }
            }
        }
        if (titleOnly) {
            listOf(R.id.top_menu_btn, R.id.top_menus, R.id.date_btn, R.id.status_area)
                .forEach { bar.findViewById<View>(it).isVisible = false }
        }
        if (!titleOnly) startNetworkIndicators(bar)
        bar.isVisible = !titleOnly && !keyguardManager.isKeyguardLocked
        topBarWindowManager().addView(bar, params)
        watchLockState()
        return bar
    }

    /** Keep the bar off the lock screen: an accessibility overlay would otherwise cover it. */
    private fun watchLockState() {
        if (lockStateReceiver != null) return
        // The dock's place depends on the navigation mode, so rebuild when that changes.
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (serviceStopped) return
                dockHandler.postDelayed({ if (!serviceStopped) restartUI() }, WINDOW_ANIMATION_MS)
            }
        }
        navModeObserver = observer
        contentResolver.registerContentObserver(Settings.Secure.getUriFor("navigation_mode"), false, observer)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val unlocked = intent.action == Intent.ACTION_USER_PRESENT
                topBar?.isVisible = unlocked
                if (!unlocked) {
                    titleBar?.isVisible = false
                    hideFloatingBar()
                } else scheduleFrontAppRefresh()
                // In its reserved strip the dock is drawn above everything, the lock
                // screen included, so it has to step aside as well.
                if (dockInReservedStrip) dock?.isVisible = unlocked
            }
        }
        lockStateReceiver = receiver
        ContextCompat.registerReceiver(
            this, receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    /**
     * Called for every window change. The change itself says little (system panels,
     * keyboards and launchers all report themselves), so wait for it to settle and then
     * read which app is actually on screen.
     */
    private fun scheduleFrontAppRefresh() {
        if (windowControls.isEmpty()) return
        // Follow the window for as long as it may be moving: a tick every few frames keeps
        // the title bar glued to it through the animation instead of arriving after it.
        trackFrontAppUntil = SystemClock.uptimeMillis() + FRONT_TRACK_MS
        quietFrontTicks = 0
        frontAppHandler.removeCallbacks(frontAppTick)
        frontAppHandler.post(frontAppTick)
    }

    private var lastFrontState = ""
    private var quietFrontTicks = 0
    private var lastDocked = false
    private var trackFrontAppUntil = 0L
    private val frontAppTick = object : Runnable {
        override fun run() {
            if (serviceStopped) return
            val before = lastFrontState
            refreshFrontApp()
            // The burst is there to follow a window while it moves. Once nothing has changed for
            // a while the window has settled, and the rest of the burst would only repeat itself.
            quietFrontTicks = if (lastFrontState == before) quietFrontTicks + 1 else 0
            if (quietFrontTicks >= FRONT_QUIET_TICKS) return
            if (SystemClock.uptimeMillis() < trackFrontAppUntil)
                frontAppHandler.postDelayed(this, FRONT_TICK_MS)
        }
    }

    private fun createHotCorners() {
        topRightCorner = Button(context)
        topRightCorner!!.setBackgroundResource(R.drawable.corner_background)
        bottomRightCorner = Button(context)
        bottomRightCorner!!.setBackgroundResource(R.drawable.corner_background)
        topRightCorner!!.setOnHoverListener(HotCornersHoverListener("enable_corner_top_right"))
        bottomRightCorner!!.setOnHoverListener(HotCornersHoverListener("enable_corner_bottom_right"))
        updateCorners()
        // A small square in the very corner, where a pointer pushed into the corner always ends
        // up. It is the same kind of window as the bars and is added after them, so it lies on top
        // of them: as an ordinary overlay it sat underneath a full-width taskbar and was never
        // reached. Being only a few pixels, it does not get in the way of the bar's own buttons.
        val size = Utils.dpToPx(context, 2)
        fun cornerParams(gravity: Int) = Utils.makeWindowParams(size, size, context, preferSecondaryDisplay, true).also {
            it.gravity = gravity
            it.flags = it.flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        topRightCorner!!.minimumHeight = 0; topRightCorner!!.minHeight = 0
        bottomRightCorner!!.minimumHeight = 0; bottomRightCorner!!.minHeight = 0
        dockWindowManager().addView(topRightCorner, cornerParams(Gravity.TOP or Gravity.END))
        dockWindowManager().addView(bottomRightCorner, cornerParams(Gravity.BOTTOM or Gravity.END))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createAppMenu() {
        appMenu = LayoutInflater.from(ContextThemeWrapper(context, R.style.AppTheme_Dock))
            .inflate(R.layout.apps_menu, null) as LinearLayout
        searchEntry = appMenu!!.findViewById(R.id.search_entry)
        searchEt = appMenu!!.findViewById(R.id.menu_et)
        powerBtn = appMenu!!.findViewById(R.id.power_btn)
        appsGv = appMenu!!.findViewById(R.id.menu_applist_lv)
        pageDots = appMenu!!.findViewById(R.id.page_dots)
        appsGv.setHasFixedSize(true)
        appsGv.layoutManager = GridLayoutManager(context, 5)
        favoritesGv = appMenu!!.findViewById(R.id.fav_applist_lv)
        favoritesGv.layoutManager = GridLayoutManager(context, 5)
        searchLayout = appMenu!!.findViewById(R.id.search_layout)
        searchTv = appMenu!!.findViewById(R.id.search_tv)
        appsSeparator = appMenu!!.findViewById(R.id.apps_separator)
        folderHeader = appMenu!!.findViewById(R.id.folder_header)
        folderTitleTv = appMenu!!.findViewById(R.id.folder_title_tv)
        folderHeader.setOnClickListener {
            openFolder = null
            renderDrawer()
        }
        val avatarIv = appMenu!!.findViewById<ImageView>(R.id.avatar_iv)
        powerBtn.setOnClickListener {
            if (sharedPreferences.getBoolean("enable_power_menu", false)) {
                if (powerMenuVisible) hidePowerMenu() else showPowerMenu()
            } else performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            hideAppMenu()
        }
        searchTv.setOnClickListener {
            try {
                launchApp(
                    null, null,
                    Intent(
                        Intent.ACTION_VIEW,
                        ("https://www.google.com/search?q="
                                + URLEncoder.encode(searchEt.text.toString(), "UTF-8")).toUri()
                    )
                )
            } catch (e: UnsupportedEncodingException) {
                throw RuntimeException(e)
            }
        }

        searchEt.addTextChangedListener { text ->
            if (text != null) {
                renderDrawer()
                if (text.length > 1) {
                    searchLayout.visibility = View.VISIBLE
                    searchTv.text =
                        getString(R.string.search_for) + " \"" + text + "\" " + getString(R.string.on_google)
                    toggleFavorites(false)
                } else {
                    searchLayout.visibility = View.GONE
                    toggleFavorites(
                        AppUtils.getPinnedApps(
                            context,
                            AppUtils.PINNED_LIST
                        ).isNotEmpty()
                    )
                }
            }
        }

        searchEt.setOnKeyListener { _, code, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                val firstResult = (appsGv.adapter as? AppAdapter)?.firstApp()
                if (code == KeyEvent.KEYCODE_ENTER && searchEt.text.toString().length > 1
                    && firstResult != null
                ) {
                    // Enter opens the top result; with no result it searches the web.
                    onAppClicked(firstResult, appsGv)
                    return@setOnKeyListener true
                } else if (code == KeyEvent.KEYCODE_ESCAPE && openFolder != null
                    && searchEt.text.isEmpty()
                ) {
                    openFolder = null
                    renderDrawer()
                    return@setOnKeyListener true
                } else if (code == KeyEvent.KEYCODE_ENTER && searchEt.text.toString().length > 1) {
                    try {
                        launchApp(
                            null, null,
                            Intent(
                                Intent.ACTION_VIEW,
                                ("https://www.google.com/search?q="
                                        + URLEncoder.encode(
                                    searchEt.text.toString(),
                                    "UTF-8"
                                )).toUri()
                            )
                        )
                    } catch (e: UnsupportedEncodingException) {
                        throw RuntimeException(e)
                    }
                    true
                } else if (code == KeyEvent.KEYCODE_DPAD_DOWN)
                    appsGv.requestFocus()
            }
            false
        }

        avatarIv.setOnClickListener {
            if (AppUtils.isSystemApp(context, packageName))
                launchApp(null, null, Intent("android.settings.USER_SETTINGS"))
            else
                launchApp(null, null, Intent(this, MainActivity::class.java))
        }

        updateAppMenu()

        //TODO: Filter app button menu click only
        appMenu!!.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE
                && (event.y < appMenu!!.measuredHeight || event.x > appMenu!!.measuredWidth)
            ) {
                hideAppMenu()
            }
            false
        }
    }

    /**
     * Puts the window buttons where the app in front is. A maximised app has them in the
     * bar across the top of the screen. A floating window carries its own title bar, and
     * the top bar then shows only the app's name. A bare desktop has neither.
     */
    private fun refreshFrontApp() {
        if (serviceStopped || draggingFloatingBar) return
        val front = frontWindow()
        val floating = front != null && isFloatingBounds(front.second)
        val docked = front != null && !floating
        val label = front?.let { appLabel(it.first) } ?: ""
        // Like a desktop's menu bar, the top bar always names what is in front.
        topBarTitle?.text =
            if (front == null && barDockLayout) getString(R.string.desktop_title) else label
        val state = "front=${front?.first} bounds=${front?.second?.toShortString()} " +
                "floating=$floating docked=$docked $windowListNote"
        if (state != lastFrontState) {
            lastFrontState = state
            Log.d("MackDex/Front", state)
        }
        // An app in front, full screen or in a window, gets its buttons in the top bar. A bar
        // wrapped around a floating window always trails it a little, so there is none.
        val hasApp = front != null
        // With buttons on each window, a floating window carries its own and the bar's step aside.
        val barButtons = hasApp && !(floating && floatingWrapper)
        if (barButtons != lastDocked) {
            // The buttons take room the menus may need, or give it back.
            lastDocked = barButtons
            fittedBarWidth = -1
        }
        windowControls.forEach { it.isVisible = barButtons }
        if (!(barDockLayout && sharedPreferences.getBoolean("mac_window_buttons", true)))
            topBar?.findViewById<ImageView>(R.id.top_maximize_btn)?.apply {
                val icon = if (floating) R.drawable.ic_win_maximize else R.drawable.ic_win_restore
                if (tag != icon) { tag = icon; setImageResource(icon) }
            }
        titleBar?.isVisible = barButtons && !keyguardManager.isKeyguardLocked
        if (floatingWrapper && floating && !keyguardManager.isKeyguardLocked) showFloatingBar(front!!.second, label)
        else hideFloatingBar()

    }

    private fun appLabel(target: String): CharSequence =
        if (barDockLayout && target == finderPackage) getString(R.string.desktop_title)
        // MackDex's own apps go by their window's name (Terminal, Account), not the package's.
        else if (target == packageName && frontWindowTitle.isNotBlank()) frontWindowTitle
        else realAppLabel(target)

    private fun realAppLabel(target: String): CharSequence = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(target, 0))
    } catch (_: PackageManager.NameNotFoundException) {
        ""
    }

    /**
     * A window with free screen above or below it is floating. One that runs the full height
     * is docked even when it is narrower than the screen: that is a split-screen half or
     * one pane of an app that lays itself out in two, such as Settings.
     */
    private fun isFloatingBounds(bounds: Rect): Boolean {
        val screen = screenBounds()
        return bounds.height() < screen.height() * 0.9 ||
                bounds.top > Utils.dpToPx(context, FLOATING_MIN_TOP_DP)
    }

    private fun frontAppPackage(): String? = frontWindow()?.first

    /**
     * The app the user is looking at and where its window is: the topmost app window on
     * screen that is not a desktop. This covers both a full-screen app and a floating
     * window over the desktop, and needs no Shizuku. Null on a bare desktop.
     */
    private fun frontWindow(): Pair<String, Rect>? {
        val front = windowListFront() ?: taskListFront() ?: return null
        // Which app is in front comes from the windows on screen, but where its window is
        // comes from its task: a task has its final bounds the moment a change starts, while
        // a window's reported bounds keep changing for a while after it looks settled.
        val task = taskBoundsOf(front.first) ?: return front
        // Xiaomi draws a floating app a little smaller than its task (about 89%), anchored at
        // the top left. The window is what the user sees, so once the two agree on where the
        // top left is, the window's size is the one to wrap the bar and frame around.
        // Standard Android draws the window at its task's size, so the task bounds are used as they are.
        val window = front.second
        if (io.github.mackdex.utils.DeviceProfile.isXiaomi && kotlin.math.abs(window.left - task.left) <= 4 && kotlin.math.abs(window.top - task.top) <= 4 &&
            window.width() in 1..task.width() && window.height() in 1..task.height()
        ) return front.first to Rect(task.left, task.top, task.left + window.width(), task.top + window.height())
        return front.first to task
    }

    private fun taskBoundsOf(target: String): Rect? = try {
        activityManagerWrapper?.getRunningTasks(10).orEmpty().firstOrNull { task ->
            task.baseActivity?.packageName == target && isShowing(task) &&
                    !(target == packageName && task.topActivity?.className.orEmpty().endsWith("LauncherActivity"))
        }?.let { taskWindowBounds(it) }
    } catch (e: Exception) {
        null
    }

    /**
     * The same answer from the system's task list, for when the window list cannot say: an
     * app's window is not readable until it has drawn, and some apps never make it readable.
     * Needs Shizuku.
     */
    private fun taskListFront(): Pair<String, Rect>? = try {
        if (activityManagerWrapper == null) initWrappers()
        val screen = screenBounds()
        activityManagerWrapper?.getRunningTasks(10).orEmpty().firstNotNullOfOrNull { task ->
            val owner = task.baseActivity?.packageName ?: return@firstNotNullOfOrNull null
            val top = task.topActivity?.className.orEmpty()
            val desktop = isLauncher(owner) && !(owner == packageName && !top.endsWith("LauncherActivity"))
            if (desktop || owner.contains("systemui") || owner in SYSTEM_DIALOG_PACKAGES ||
                !isShowing(task)
            ) return@firstNotNullOfOrNull null
            val bounds = taskWindowBounds(task) ?: return@firstNotNullOfOrNull null
            if (!Rect.intersects(bounds, screen)) null else owner to bounds
        }
    } catch (e: Exception) {
        Log.w("MackDex/Window", "Could not read the task list", e)
        null
    }

    private fun taskWindowBounds(task: ActivityManager.RunningTaskInfo): Rect? = try {
        val configuration = ActivityManager.RunningTaskInfo::class.java.getField("configuration").get(task)
        val windowConfiguration = configuration.javaClass.getField("windowConfiguration").get(configuration)
        (windowConfiguration.javaClass.getMethod("getBounds").invoke(windowConfiguration) as Rect)
            .takeIf { !it.isEmpty }
    } catch (e: Exception) {
        null
    }

    /** The title of the window found in front, for MackDex's own apps (Terminal, Account, Settings). */
    private var frontWindowTitle = ""
    private var windowListNote = ""

    private fun windowListFront(): Pair<String, Rect>? = try {
        val screen = screenBounds()
        val appWindows = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        var unreadable = 0
        val onScreen = appWindows
            .mapNotNull { window ->
                val bounds = Rect().also { window.getBoundsInScreen(it) }
                val owner = window.root?.packageName?.toString()
                if (owner == null) unreadable++
                // A minimised floating window is parked off screen; it is not in front.
                if (owner == null || !Rect.intersects(bounds, screen)) null
                else Triple(owner, bounds, window.title?.toString().orEmpty())
            }
        windowListNote = "windows=${appWindows.size} unreadable=$unreadable"
        // System UI also owns app-type windows (the navigation bar among them). Of
        // MackDex's own windows only the desktop is not an app: Terminal, Account and
        // Settings are, whether they fill the screen or float over the desktop. The desktop
        // names its window, so it can be told apart at any size.
        fun isApp(entry: Triple<String, Rect, String>): Boolean = when {
            entry.first == packageName -> entry.third != LauncherActivity.DESKTOP_WINDOW_TITLE
            else -> !isLauncher(entry.first) && !entry.first.contains("systemui") &&
                    entry.first !in SYSTEM_DIALOG_PACKAGES
        }
        val first = onScreen.firstOrNull { isApp(it) }
        val front = first?.first
        // An app can have dialogs and popups on top of its main window; the main window
        // is the biggest one.
        val main = onScreen.filter { it.first == front && isApp(it) }
            .maxByOrNull { it.second.width().toLong() * it.second.height() }
        frontWindowTitle = if (front == packageName) main?.third.orEmpty() else ""
        main?.let { it.first to it.second }
    } catch (e: Exception) {
        Log.w("MackDex/Window", "Could not read the windows on screen", e)
        null
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun showFloatingBar(bounds: Rect, label: CharSequence) {
        val height = Utils.dpToPx(context, FLOATING_TITLE_HEIGHT_DP)
        val traffic = barDockLayout && sharedPreferences.getBoolean("mac_window_buttons", true)
        val bar = floatingBar ?: LayoutInflater.from(ContextThemeWrapper(this, R.style.AppTheme_Dock))
            .inflate(if (traffic) R.layout.floating_title_bar_mac else R.layout.floating_title_bar, null)
            .also { created ->
                if (traffic) bindTrafficLights(created)
                created.findViewById<View>(R.id.float_back_btn)
                    .setOnClickListener { performGlobalAction(GLOBAL_ACTION_BACK) }
                created.findViewById<View>(R.id.float_forward_btn).setOnClickListener { goForward() }
                created.findViewById<View>(R.id.float_minimize_btn)
                    .setOnClickListener { minimizeFrontApp() }
                created.findViewById<View>(R.id.float_maximize_btn).apply {
                    setOnClickListener { toggleMaximize() }
                    // Windows 11: the snap layouts open on long press or after hovering the button.
                    setOnLongClickListener { showBarMenu(it, windowTileEntries()); true }
                    if (shellLayout.hasPanels) {
                        val open = Runnable { showBarMenu(this, windowTileEntries()) }
                        setOnHoverListener { v, event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_HOVER_ENTER -> v.postDelayed(open, 600)
                                MotionEvent.ACTION_HOVER_EXIT -> v.removeCallbacks(open)
                            }
                            false
                        }
                    }
                }
                created.findViewById<View>(R.id.float_close_btn).setOnClickListener { closeFrontApp() }
                created.findViewById<View>(R.id.float_title).setOnTouchListener(FloatingBarDrag())
                val params = Utils.makeWindowParams(bounds.width(), height, context)
                params.gravity = Gravity.TOP or Gravity.START
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                params.fitInsetsTypes = 0
                floatingBarParams = params
                windowManager.addView(created, params)
                floatingBar = created
            }
        val params = floatingBarParams ?: return
        val title = bar.findViewById<TextView>(R.id.float_title)
        if (title.text != label) title.text = label
        // While the window is still moving (opening, shrinking, being dragged by the system)
        // its reported position runs behind what is on screen, so the bar would sit in the
        // wrong place. Keep it out of sight until the window has held still for two ticks.
        if (bounds != lastFloatBounds) {
            lastFloatBounds = Rect(bounds)
            floatStableTicks = 0
            bar.visibility = View.INVISIBLE
            floatingFrame?.visibility = View.INVISIBLE
            return
        }
        if (floatStableTicks < FLOAT_STABLE_TICKS) {
            floatStableTicks++
            if (floatStableTicks < FLOAT_STABLE_TICKS) return
        }
        // Fade in, so a window that has only just settled does not meet a bar that pops.
        if (bar.visibility != View.VISIBLE) {
            bar.alpha = 0f
            bar.visibility = View.VISIBLE
            bar.animate().alpha(1f).setDuration(FLOAT_FADE_MS).start()
        }
        floatingFrame?.let {
            if (it.visibility != View.VISIBLE) {
                it.alpha = 0f
                it.visibility = View.VISIBLE
                it.animate().alpha(1f).setDuration(FLOAT_FADE_MS).start()
            }
        }
        // The bar sits on the window's top edge, but never slides under the top of the screen.
        val highest = if (barDockLayout) topBarHeight else DeviceUtils.getStatusBarHeight(context)
        // The bar overlaps the top of the window by a little, covering the window's own
        // rounded corners and handle, so that bar and window read as one piece.
        val overlap = Utils.dpToPx(context, FLOATING_TITLE_OVERLAP_DP)
        val edge = Utils.dpToPx(context, FLOATING_FRAME_EDGE_DP)
        val newX = bounds.left - edge
        val newY = maxOf(bounds.top - height + overlap, highest)
        val newWidth = bounds.width() + 2 * edge
        // Nothing moved since the last tick: leave the windows alone.
        if (params.x == newX && params.y == newY && params.width == newWidth &&
            floatingFrameBottom == bounds.bottom
        ) return
        floatingFrameBottom = bounds.bottom
        params.x = newX
        params.y = newY
        params.width = newWidth
        windowManager.updateViewLayout(bar, params)

        // The frame wraps window and bar together. It only draws an outline and lets
        // every touch through to the app.
        val frame = floatingFrame ?: View(context).also { created ->
            created.setBackgroundResource(R.drawable.floating_frame)
            val frameParams = Utils.makeWindowParams(1, 1, context)
            frameParams.gravity = Gravity.TOP or Gravity.START
            frameParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            frameParams.fitInsetsTypes = 0
            floatingFrameParams = frameParams
            windowManager.addView(created, frameParams)
            floatingFrame = created
        }
        val frameParams = floatingFrameParams ?: return
        frameParams.x = params.x
        frameParams.y = params.y
        frameParams.width = params.width
        frameParams.height = bounds.bottom + edge - params.y
        windowManager.updateViewLayout(frame, frameParams)
    }

    /** The glyphs inside the three lights only appear while the pointer is over them. */
    @SuppressLint("ClickableViewAccessibility")
    private fun bindTrafficLights(bar: View) = bindTrafficLights(
        listOf(
            bar.findViewById<ImageView>(R.id.float_close_btn),
            bar.findViewById<ImageView>(R.id.float_minimize_btn),
            bar.findViewById<ImageView>(R.id.float_maximize_btn)
        )
    )

    /** [views] are close, minimise and zoom, in that order; hovering shows their symbols. */
    private fun bindTrafficLights(views: List<ImageView>) {
        val lights = views.zip(
            listOf(R.drawable.ic_tl_close, R.drawable.ic_tl_min, R.drawable.ic_tl_zoom)
        )
        val hover = View.OnHoverListener { _, event ->
            val over = event.action == MotionEvent.ACTION_HOVER_ENTER ||
                    event.action == MotionEvent.ACTION_HOVER_MOVE
            lights.forEach { (view, glyph) ->
                if (over) view.setImageResource(glyph) else view.setImageDrawable(null)
            }
            false
        }
        lights.forEach { (view, _) -> view.setOnHoverListener(hover) }
    }

    private fun hideFloatingBar() {
        floatingFrame?.let {
            try {
                windowManager.removeViewImmediate(it)
            } catch (e: IllegalArgumentException) {
                Log.w("MackDex/Window", "Floating frame was already gone", e)
            }
        }
        floatingFrame = null
        floatingFrameParams = null
        lastFloatBounds = null
        floatStableTicks = 0
        val bar = floatingBar ?: return
        floatingBar = null
        floatingBarParams = null
        draggingFloatingBar = false
        try {
            windowManager.removeViewImmediate(bar)
        } catch (e: IllegalArgumentException) {
            Log.w("MackDex/Window", "Floating title bar was already gone", e)
        }
    }

    private val floatingWrapper: Boolean
        get() = sharedPreferences.getString("floating_buttons", "top_bar") == "window"
    private val MOVE_GAP_MS: Long = 25L
    private val APP_LAG_MS = 330L
    private var moveThreadStarted = false
    private val moveThread by lazy { android.os.HandlerThread("MackDex-move").also { it.start(); moveThreadStarted = true } }
    private val moveHandler by lazy { Handler(moveThread.looper) }
    /** The newest place to move the dragged window to; taken and cleared in one step by the move thread. */
    private val pendingMove = java.util.concurrent.atomic.AtomicReference<Pair<Int, Rect>?>(null)
    private val moveRunner: Runnable = Runnable {
        val (id, rect) = pendingMove.getAndSet(null) ?: return@Runnable
        val t0 = SystemClock.uptimeMillis()
        try {
            activityManagerWrapper?.resizeTask(id, rect, 3)
        } catch (e: Exception) {
            Log.w("MackDex/Window", "Could not move task $id", e)
        }
        // Give the system time to put this one on screen before the next.
        moveHandler.postDelayed({ if (pendingMove.get() != null) moveRunner2() }, MOVE_GAP_MS)
    }
    private fun moveRunner2() { moveRunner.run() }

    /** Asks for the task to be moved; if a move is still running only the newest one is kept. */
    private fun moveTaskLive(id: Int, rect: Rect) {
        val idle = pendingMove.getAndSet(id to Rect(rect)) == null
        if (idle && !moveHandler.hasCallbacks(moveRunner)) moveHandler.post(moveRunner)
    }

    /** Dragging a floating window's title moves the bar and the window together. */
    private inner class FloatingBarDrag : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var targetX = 0
        private var targetY = 0
        private var released = false
        private var taskId = -1
        private var taskStart: Rect? = null

        /**
         * The system glides a window to where it was told to go, so the app trails the
         * finger a little. The bar glides the same way, so the two stay together instead of
         * the bar racing ahead.
         */
        private val history = ArrayDeque<Triple<Long, Int, Int>>()

        private val follow = object : Runnable {
            override fun run() {
                val params = floatingBarParams
                if (params == null) { draggingFloatingBar = false; return }
                val now = SystemClock.uptimeMillis()
                // Where the finger was a moment ago is where the app is now.
                val at = now - APP_LAG_MS
                while (history.size > 2 && history[1].first <= at) history.removeFirst()
                val a = history.first()
                val b = history.getOrNull(1)
                var x = a.second.toFloat()
                var y = a.third.toFloat()
                if (b != null && b.first > a.first && at > a.first) {
                    val f = ((at - a.first).toFloat() / (b.first - a.first)).coerceIn(0f, 1f)
                    x += (b.second - a.second) * f
                    y += (b.third - a.third) * f
                }
                params.x = x.toInt()
                params.y = y.toInt()
                floatingBar?.let { windowManager.updateViewLayout(it, params) }
                floatingFrameParams?.let { frameParams ->
                    frameParams.x = params.x
                    frameParams.y = params.y
                    floatingFrame?.let { windowManager.updateViewLayout(it, frameParams) }
                }
                val arrived = history.size <= 1 || at >= history.last().first
                if (released && arrived) {
                    draggingFloatingBar = false
                    scheduleFrontAppRefresh()
                    // The window has landed: bring the buttons back.
                    dockHandler.postDelayed({
                        floatingBar?.animate()?.alpha(1f)?.setDuration(FLOAT_FADE_MS)?.start()
                        floatingFrame?.animate()?.alpha(1f)?.setDuration(FLOAT_FADE_MS)?.start()
                    }, 350)
                } else {
                    Choreographer.getInstance().postFrameCallback { run() }
                }
            }
        }

        private fun pushTask() {
            val from = taskStart ?: return
            val moved = Rect(from)
            moved.offset(targetX - startX, targetY - startY)
            moveTaskLive(taskId, moved)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val params = floatingBarParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    taskStart = null
                    taskId = frontTask()?.taskId ?: -1
                    if (taskId != -1) serviceScope.launch {
                        taskStart = taskBounds(taskId)
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    targetX = startX + (event.rawX - downX).toInt()
                    targetY = startY + (event.rawY - downY).toInt()
                    val moment = SystemClock.uptimeMillis()
                    if (!draggingFloatingBar) {
                        draggingFloatingBar = true
                        released = false
                        // No buttons while the window is on the move: they could only trail it.
                        floatingBar?.animate()?.cancel()
                        floatingFrame?.animate()?.cancel()
                        floatingBar?.alpha = 0f
                        floatingFrame?.alpha = 0f
                        history.clear()
                        history.addLast(Triple(moment, params.x, params.y))
                        Choreographer.getInstance().postFrameCallback { follow.run() }
                    }
                    history.addLast(Triple(moment, targetX, targetY))
                    pushTask()
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (draggingFloatingBar) {
                        pushTask()
                        released = true
                    } else scheduleFrontAppRefresh()
                }
            }
            return true
        }
    }

    private val launcherPackages: Set<String> by lazy {
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
        ).map { it.activityInfo }
            // Settings registers a fallback home screen for first boot; it is not a desktop.
            // A launcher the user installed is an app like any other as far as its windows go:
            // MackDex's desktop and the device's own launcher are the ones that stand for it.
            .filter { it.packageName != "com.android.settings" }
            .filter { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .map { it.packageName }.toSet() + packageName
    }

    private fun isLauncher(candidate: String) = candidate in launcherPackages

    /** The task of the app in front, which the window buttons act on. Needs Shizuku. */
    private fun frontTask(): ActivityManager.RunningTaskInfo? {
        val front = frontAppPackage() ?: return null
        if (activityManagerWrapper == null) initWrappers()
        return try {
            activityManagerWrapper?.getRunningTasks(12).orEmpty().firstOrNull {
                (it.baseActivity?.packageName == front || it.topActivity?.packageName == front) && !isDesktopTask(it)
            }
        } catch (e: Exception) {
            Log.w("MackDex/Window", "Could not read running tasks", e)
            null
        }
    }

    private fun isShowing(task: ActivityManager.RunningTaskInfo): Boolean = try {
        ActivityManager.RunningTaskInfo::class.java.getField("isVisible").getBoolean(task)
    } catch (e: Exception) {
        try {
            ActivityManager.RunningTaskInfo::class.java.getMethod("isVisible").invoke(task) as Boolean
        } catch (e: Exception) {
            true
        }
    }

    private fun isFloating(task: ActivityManager.RunningTaskInfo): Boolean = try {
        ActivityManager.RunningTaskInfo::class.java.getMethod("getWindowingMode")
            .invoke(task) as Int == WINDOWING_MODE_FREEFORM
    } catch (e: Exception) {
        false
    }

    private fun needsShizukuToast() =
        Toast.makeText(context, R.string.win_needs_shizuku, Toast.LENGTH_LONG).show()

    private fun goForward() {
        serviceScope.launch {
            val result = ShizukuManager.exec("input keyevent KEYCODE_FORWARD")
            if (result.exitCode != 0) needsShizukuToast()
        }
    }

    /**
     * Minimises only the window in front and leaves its app running in the dock. A
     * full-screen app is covered by the desktop. A floating window is parked below the
     * screen edge, because Android has no call to hide one window: going home would
     * instead shrink every floating window into a corner on some devices.
     */
    private fun minimizeFrontApp() = minimizeTask(frontTask())

    private fun minimizeTask(task: ActivityManager.RunningTaskInfo?) {
        if (task == null || !isFloating(task)) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            return
        }
        serviceScope.launch {
            val bounds = taskBounds(task.taskId)
            if (bounds == null) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                return@launch
            }
            val below = screenBounds().height() + Utils.dpToPx(context, 100)
            try {
                activityManagerWrapper?.resizeTask(
                    task.taskId, Rect(bounds.left, below, bounds.right, below + bounds.height())
                )
                minimizedWindows[task.taskId] = bounds
                scheduleFrontAppRefresh()
            } catch (e: Exception) {
                Log.w("MackDex/Window", "Could not park task ${task.taskId}", e)
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }
    }

    private fun screenBounds() = DeviceUtils.getDisplayBounds(context, Display.DEFAULT_DISPLAY)

    /**
     * The exact bounds of a task. The window list cannot be used for this: some devices
     * draw floating windows scaled, so what is on screen is not the task's own size.
     */
    private suspend fun taskBounds(taskId: Int): Rect? {
        val result = ShizukuManager.exec("am stack list")
        if (result.exitCode != 0) return null
        val match = Regex("taskId=$taskId: .*? bounds=\\[(-?\\d+),(-?\\d+)]\\[(-?\\d+),(-?\\d+)]")
            .find(result.stdout) ?: return null
        val (left, top, right, bottom) = match.destructured
        return Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
    }

    /** Puts the minimised windows of [target] back where they were. */
    private fun restoreMinimized(target: String) {
        if (minimizedWindows.isEmpty()) return
        try {
            val running = activityManagerWrapper?.getRunningTasks(30).orEmpty()
            // No answer from the helper is not "nothing is running": forgetting the saved places
            // now would leave every minimised window parked off screen for good.
            if (running.isEmpty()) return
            // Forget windows whose app was closed while minimised or maximised.
            val alive = running.map { it.taskId }.toSet()
            minimizedWindows.keys.retainAll(alive)
            floatingBounds.keys.retainAll(alive)
            for (task in running) {
                if (task.baseActivity?.packageName != target) continue
                val bounds = minimizedWindows.remove(task.taskId) ?: continue
                activityManagerWrapper?.resizeTask(task.taskId, bounds)
            }
        } catch (e: Exception) {
            Log.w("MackDex/Window", "Could not restore minimised windows of $target", e)
        }
    }

    /** Switches the app in front between full screen and a floating window. */
    private fun toggleMaximize() {
        val task = frontTask() ?: return needsShizukuToast()
        val target = task.baseActivity?.packageName ?: return
        // MackDex's own screens (Terminal, Account) are not what its launcher entry opens, so
        // they are moved by their own activity; every other app by its launcher entry.
        val launcher = if (target == packageName) task.baseActivity ?: task.topActivity
        else packageManager.getLaunchIntentForPackage(target)?.component
        if (launcher == null) {
            Toast.makeText(context, R.string.win_cannot_float, Toast.LENGTH_LONG).show()
            return
        }
        val wasFloating = isFloating(task)
        val mode = if (wasFloating) WINDOWING_MODE_FULLSCREEN else WINDOWING_MODE_FREEFORM
        serviceScope.launch {
            // Remember where the window floated, so restoring it puts it back there instead
            // of at the system's default size.
            if (wasFloating) taskBounds(task.taskId)?.let { floatingBounds[task.taskId] = it }
            // Starting the launcher entry of a running app brings its task forward as it
            // is, and the windowing mode option moves that task into the new mode.
            val result = ShizukuManager.exec(
                "am start --windowingMode $mode -a android.intent.action.MAIN " +
                        "-c android.intent.category.LAUNCHER -n ${launcher.flattenToShortString()}"
            )
            if (result.exitCode != 0) needsShizukuToast()
            if (!wasFloating) floatingBounds.remove(task.taskId)?.let { bounds ->
                delay(350)
                try { activityManagerWrapper?.resizeTask(task.taskId, bounds) } catch (e: Exception) {
                    Log.w("MackDex/Window", "Could not restore the size of task ${task.taskId}", e)
                }
            }
            scheduleFrontAppRefresh()
        }
    }

    /** Where each maximised window floated before, by task. */
    private val floatingBounds = HashMap<Int, Rect>()

    private fun closeFrontApp() {
        val task = frontTask() ?: return needsShizukuToast()
        if (isDesktopTask(task)) return
        try {
            activityManagerWrapper?.removeTask(task.taskId)
        } catch (e: Exception) {
            Log.w("MackDex/Window", "Could not close task ${task.taskId}", e)
            needsShizukuToast()
        }
    }

    private var fittingMenus = false
    private var fittedBarWidth = -1

    /**
     * On a narrow screen the menus would run into the centred clock. Menus drop out from the
     * right (Help first) until what is left fits; a new screen width starts over.
     */
    private fun fitBarMenus(bar: View) {
        val host = bar.findViewById<LinearLayout>(R.id.top_menus)
        val clock = bar.findViewById<View>(R.id.date_btn)
        val cluster = host.parent as? View ?: return
        val labels = (0 until host.childCount).map { host.getChildAt(it) }
        if (bar.width != fittedBarWidth) {
            fittedBarWidth = bar.width
            labels.forEach { it.visibility = View.VISIBLE }
            return
        }
        // The clock sits in a group (clock + notification dot) that is centred in the bar.
        val limit = ((clock.parent as? View) ?: clock).left - Utils.dpToPx(context, 8)
        if (cluster.right > limit) labels.lastOrNull { it.isVisible }?.visibility = View.GONE
    }

    /** The file manager stands in for Finder: the one chosen in Default apps, or the device's own. */
    private val finderPackage: String? by lazy {
        val chosen = sharedPreferences.getString("app_files", "").orEmpty()
        listOf(
            chosen, "com.mi.android.globalFileexplorer", "com.sec.android.app.myfiles",
            "com.motorola.files", "com.oplus.filemanager", "com.coloros.filemanager",
            "com.oneplus.filemanager", "com.google.android.documentsui",
            "com.android.documentsui", "com.google.android.apps.nbu.files"
        ).firstOrNull { it.isNotEmpty() && packageManager.getLaunchIntentForPackage(it) != null }
    }

    private fun openFiles() {
        val target = finderPackage
        if (target != null) launchApp(null, target)
        else Toast.makeText(context, R.string.something_wrong, Toast.LENGTH_SHORT).show()
    }

    private fun item(label: Int, shortcut: String? = null, action: () -> Unit) =
        MenuEntry(getString(label), shortcut, action = action)

    private fun separator() = MenuEntry(null)

    private fun sendKeys(command: String): () -> Unit = {
        serviceScope.launch {
            if (ShizukuManager.exec("input $command").exitCode != 0) needsShizukuToast()
        }
    }

    /** The menu of the green button: tile the window to a side of the screen, or fill it. */
    private fun windowTileEntries(): List<MenuEntry> = if (shellLayout == ShellLayout.SHELF) listOf(
        item(R.string.chrome_snap_left, "Alt+[") { tileFrontApp("tiled-left") },
        item(R.string.chrome_snap_right, "Alt+]") { tileFrontApp("tiled-right") },
        item(R.string.chrome_maximize, "Alt+=") { tileFrontApp("maximized") },
        separator(),
        item(R.string.chrome_float) { toggleMaximize() }
    ) else listOf(
        item(R.string.win_tile_left) { tileFrontApp("tiled-left") },
        item(R.string.win_tile_right) { tileFrontApp("tiled-right") },
        item(R.string.win_fill) { tileFrontApp("maximized") },
        separator(),
        item(R.string.win_float) { toggleMaximize() }
    )

    /** The menu behind the logo, the counterpart of a desktop's system menu. */
    private fun systemMenuEntries(): List<MenuEntry> = listOf(
        item(R.string.gm_about_mackdex) { openAccount(1) },
        item(R.string.gm_account) { openAccount(0) },
        separator(),
        item(R.string.gm_system_settings) { launchApp(null, null, Intent(Settings.ACTION_SETTINGS)) },
        item(R.string.gm_app_store) {
            launchApp(null, "com.android.vending")
        },
        separator(),
        item(R.string.gm_force_quit) { forceQuitFrontApp() },
        separator(),
        item(R.string.gm_sleep) { lockScreen() },
        item(R.string.gm_restart) { showPowerMenu() },
        item(R.string.gm_shut_down) { showPowerMenu() },
        separator(),
        item(R.string.menu_lock) { lockScreen() },
        separator(),
        MenuEntry((if (networkPinned()) "✓ " else "    ") + getString(R.string.net_menu_entry)) { setNetworkPinned(!networkPinned()) },
        item(R.string.gm_mackdex_settings) { launchApp(null, packageName) },
        MenuEntry(getString(R.string.shell_layout_title), enabled = false)
    ) + listOf(
        ShellLayout.BAR_DOCK to R.string.layout_name_bar_dock,
        ShellLayout.CENTERED to R.string.layout_name_centered,
        ShellLayout.CLASSIC to R.string.layout_name_classic,
        ShellLayout.SHELF to R.string.layout_name_shelf
    ).map { (layout, name) ->
        // The shell rebuilds itself when this setting changes.
        item(name) { sharedPreferences.edit { putString(ShellLayout.PREFERENCE, layout.id) } }
    } + listOf(
        separator(),
        item(R.string.menu_tablet_mode) { switchToTabletMode() },
        item(R.string.menu_screenshot) {
            // Wait for the menu to leave the screen so it is not in the picture.
            dockHandler.postDelayed({ takeScreenshot() }, 350)
        }
    )

    /** Force Quit: stops the app in front. Needs Shizuku; Home and MackDex are left alone. */
    private fun forceQuitFrontApp() {
        val target = frontAppPackage()
        if (target == null || target == packageName) return
        serviceScope.launch {
            if (ShizukuManager.exec("am force-stop $target").exitCode != 0) needsShizukuToast()
        }
    }

    /**
     * Fills the top bar with the menus a desktop's menu bar has. Android apps do not hand
     * their own menus to the system, so these hold the actions that work for any app.
     * With no app in front the menus belong to the desktop itself, which is Finder.
     */
    private fun buildGlobalMenus(bar: View) {
        val host = bar.findViewById<LinearLayout>(R.id.top_menus)
        val title = bar.findViewById<TextView>(R.id.top_app_title)
        fun front() = frontAppPackage()
        val allWindows: () -> Unit = { toggleMissionControl() }
        val home: () -> Unit = { performGlobalAction(GLOBAL_ACTION_HOME) }
        val settings: () -> Unit = { launchApp(null, packageName) }

        title.setOnClickListener { anchor ->
            val target = front()
            val name = target?.let { appLabel(it) } ?: getString(R.string.desktop_title)
            showBarMenu(anchor, if (target == null) listOf(
                MenuEntry(getString(R.string.gm_about_app, name), action = settings),
                separator(),
                item(R.string.gm_settings, "Ctrl+,", settings),
                separator(),
                item(R.string.gm_all_windows, action = allWindows),
                separator(),
                item(R.string.menu_lock) { lockScreen() }
            ) else listOf(
                MenuEntry(getString(R.string.gm_about_app, name)) {
                    launchApp(
                        null, null, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData("package:$target".toUri())
                    )
                },
                separator(),
                MenuEntry(getString(R.string.gm_hide_app, name), "Ctrl+H") { minimizeFrontApp() },
                item(R.string.gm_all_windows, action = allWindows),
                separator(),
                MenuEntry(getString(R.string.gm_quit_app, name), "Ctrl+Q") { closeFrontApp() }
            ))
        }
        val menus: List<Pair<Int, () -> List<MenuEntry>>> = listOf(
            R.string.gm_file to {
                val target = front()
                if (target == null) listOf(
                    item(R.string.gm_new_finder_window, "Ctrl+N") { openFiles() },
                    separator(),
                    item(R.string.gm_all_apps) { showAppMenu() }
                ) else listOf(
                    item(R.string.gm_new_window, "Ctrl+N") { launchApp(null, target, newInstance = true) },
                    separator(),
                    item(R.string.gm_close_window, "Ctrl+W") { closeFrontApp() }
                )
            },
            R.string.gm_edit to {
                listOf(
                    item(R.string.gm_undo, "Ctrl+Z", sendKeys("keycombination 113 54")),
                    item(R.string.gm_redo, "Ctrl+Shift+Z", sendKeys("keycombination 113 59 54")),
                    separator(),
                    item(R.string.gm_cut, "Ctrl+X", sendKeys("keyevent KEYCODE_CUT")),
                    item(R.string.gm_copy, "Ctrl+C", sendKeys("keyevent KEYCODE_COPY")),
                    item(R.string.gm_paste, "Ctrl+V", sendKeys("keyevent KEYCODE_PASTE")),
                    separator(),
                    item(R.string.gm_select_all, "Ctrl+A", sendKeys("keycombination 113 29"))
                )
            },
            R.string.gm_view to {
                listOfNotNull(
                    item(R.string.gm_toggle_full_screen) { toggleMaximize() }.takeIf { front() != null },
                    separator().takeIf { front() != null },
                    item(R.string.gm_show_desktop, action = home),
                    item(R.string.gm_all_windows, action = allWindows)
                )
            },
            R.string.gm_go to {
                listOf(
                    item(R.string.win_back, "Alt+Left") { performGlobalAction(GLOBAL_ACTION_BACK) },
                    item(R.string.win_forward, "Alt+Right") { goForward() },
                    separator(),
                    item(R.string.gm_home, action = home),
                    item(R.string.win_recents, action = allWindows)
                )
            },
            R.string.gm_window to {
                listOf(
                    item(R.string.gm_minimize, "Ctrl+M") { minimizeFrontApp() },
                    item(R.string.gm_zoom) { toggleMaximize() },
                    separator(),
                    item(R.string.gm_all_windows, action = allWindows),
                    item(R.string.gm_app_switcher, "Cmd+Tab") { showAppSwitcher() },
                    separator(),
                    item(R.string.gm_close_window, "Ctrl+W") { closeFrontApp() }
                )
            },
            R.string.gm_help to {
                listOf(
                    item(R.string.gm_help_online) {
                        launchApp(
                            null, null,
                            Intent(Intent.ACTION_VIEW, "https://github.com/mayank-sarathe/MackDex#setup".toUri())
                        )
                    },
                    separator(),
                    item(R.string.gm_about_mackdex, action = settings)
                )
            }
        )
        val side = Utils.dpToPx(context, 9)
        for ((name, entries) in menus) {
            val label = TextView(host.context).apply {
                setText(name)
                setTextColor(0xD9FFFFFF.toInt())
                textSize = 13f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(side, 0, side, 0)
                setBackgroundResource(R.drawable.win_btn_bg)
                setOnClickListener { showBarMenu(it, entries()) }
            }
            host.addView(
                label,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
            )
        }
    }

    /**
     * Drops a menu from the top bar, under the item that was tapped: rows of text with an
     * optional shortcut hint at the right, thin separators, and greyed section headers.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun showBarMenu(anchor: View, entries: List<MenuEntry>) {
        // The tap that closes an open menu as an outside touch must not reopen the same
        // menu, but it may open a different one.
        val reopening = menuAnchor === anchor &&
                SystemClock.uptimeMillis() - systemMenuHiddenAt < QS_REOPEN_GUARD_MS
        hideSystemMenu()
        if (reopening) return
        menuAnchor = anchor
        fun dp(value: Int) = Utils.dpToPx(context, value)
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.menu_glass)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            minimumWidth = dp(230)
            elevation = dp(8).toFloat()
        }
        for (entry in entries) {
            if (entry.label == null) {
                menu.addView(View(context).apply { setBackgroundColor(0x26FFFFFF) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                        setMargins(dp(9), dp(4), dp(9), dp(4))
                    })
                continue
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), 0, dp(11), 0)
                if (entry.enabled) {
                    setBackgroundResource(R.drawable.menu_item_bg)
                    isClickable = true
                    setOnClickListener {
                        hideSystemMenu()
                        entry.action?.invoke()
                    }
                }
            }
            row.addView(TextView(context).apply {
                text = entry.label
                textSize = if (entry.enabled) 13.5f else 11.5f
                setTextColor(if (entry.enabled) 0xF2FFFFFF.toInt() else 0x80FFFFFF.toInt())
                isSingleLine = true
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (entry.shortcut != null) row.addView(TextView(context).apply {
                text = entry.shortcut
                textSize = 12.5f
                setTextColor(0x80FFFFFF.toInt())
                setPadding(dp(24), 0, 0, 0)
            })
            menu.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(if (entry.enabled) 30 else 22)
            ))
        }
        // A fixed width: the rows stretch their label, so the menu cannot size itself.
        val layoutParams = Utils.makeWindowParams(dp(BAR_MENU_WIDTH_DP), -2, context, preferSecondaryDisplay)
        layoutParams.gravity = Gravity.TOP or Gravity.START
        layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        layoutParams.x = location[0]
        layoutParams.y = topBarHeight + dp(3)
        menu.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) hideSystemMenu()
            false
        }
        windowManager.addView(menu, layoutParams)
        systemMenu = menu
    }

    /** What a taskbar popup is filled with: rows, rules and headings, drawn in the layout's style. */
    private inner class TaskbarMenu(val menu: LinearLayout, val rowHeight: Int) {
        private fun dp(v: Int) = Utils.dpToPx(context, v)
        fun heading(text: String) = menu.addView(TextView(context).apply {
            this.text = text; textSize = 11.5f; setTextColor(0x99FFFFFF.toInt()); setPadding(dp(12), dp(8), dp(12), dp(4))
        })
        fun rule() = menu.addView(View(context).apply { setBackgroundColor(0x22FFFFFF) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) })
        fun entry(label: String, mark: Boolean = false, action: () -> Unit) {
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(12), 0)
                setBackgroundResource(R.drawable.menu_item_bg); isClickable = true
                setOnClickListener { hideSystemMenu(); action() }
            }
            row.addView(TextView(context).apply { text = label; textSize = 14f; setTextColor(0xF2FFFFFF.toInt()); isSingleLine = true },
                LinearLayout.LayoutParams(0, -2, 1f))
            if (mark) row.addView(TextView(context).apply { text = "✓"; textSize = 14f; setTextColor(0xFF4CC2FF.toInt()) })
            menu.addView(row, LinearLayout.LayoutParams(-1, dp(rowHeight)))
        }
    }

    /** The layout switcher and system shortcuts for the Windows and ChromeOS layouts, drawn in their style. */
    private fun showTaskbarMenu(anchor: View) = showTaskbarPopup(anchor, 250) {
        val layout = shellLayout
        entry(getString(R.string.menu_about_mackdex)) { openAccount(1) }
        entry(getString(R.string.menu_account)) { openAccount(0) }
        if (layout == ShellLayout.SHELF) entry(getString(R.string.menu_overview)) { toggleMissionControl() }
        rule()
        heading(getString(R.string.menu_switch_layout))
        listOf(ShellLayout.BAR_DOCK to R.string.layout_name_bar_dock, ShellLayout.CENTERED to R.string.layout_name_centered,
            ShellLayout.CLASSIC to R.string.layout_name_classic, ShellLayout.SHELF to R.string.layout_name_shelf
        ).forEach { (l, name) ->
            entry(getString(name), l == layout) { sharedPreferences.edit { putString(ShellLayout.PREFERENCE, l.id) } }
        }
        rule()
        entry(getString(R.string.net_menu_entry), networkPinned()) { setNetworkPinned(!networkPinned()) }
        entry(getString(R.string.gm_system_settings)) { launchApp(null, null, Intent(Settings.ACTION_SETTINGS)) }
        entry(getString(R.string.gm_mackdex_settings)) { launchApp(null, packageName) }
        entry(getString(R.string.menu_tablet_mode)) { switchToTabletMode() }
        entry(getString(R.string.menu_screenshot)) { dockHandler.postDelayed({ takeScreenshot() }, 350) }
        rule()
        entry(getString(R.string.menu_lock)) { lockScreen() }
        entry(getString(R.string.menu_power)) { showPowerMenu() }
    }

    private fun showTaskbarPopup(anchor: View, widthDp: Int, content: TaskbarMenu.() -> Unit) {
        val reopening = menuAnchor === anchor && SystemClock.uptimeMillis() - systemMenuHiddenAt < QS_REOPEN_GUARD_MS
        hideSystemMenu()
        if (reopening) return
        menuAnchor = anchor
        fun dp(v: Int) = Utils.dpToPx(context, v)
        val layout = shellLayout
        val chrome = layout == ShellLayout.SHELF
        val win10 = layout == ShellLayout.CLASSIC
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (chrome) 0xF2303134.toInt() else if (win10) 0xF21F1F1F.toInt() else 0xF22C2C2C.toInt())
                cornerRadius = dp(if (chrome) 20 else if (win10) 0 else 8).toFloat()
                if (!chrome && !win10) setStroke(dp(1), 0x33FFFFFF)
            }
            setPadding(dp(6), dp(6), dp(6), dp(6)); elevation = dp(10).toFloat()
        }
        TaskbarMenu(menu, if (chrome) 44 else if (win10) 38 else 40).content()
        val lp = Utils.makeWindowParams(dp(widthDp), -2, context, preferSecondaryDisplay)
        lp.gravity = Gravity.BOTTOM or Gravity.START
        lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val at = IntArray(2); anchor.getLocationOnScreen(at)
        // Kept on screen: the readout it opens from sits at the right-hand end of the bar.
        lp.x = at[0].coerceAtMost(screenBounds().width() - dp(widthDp) - dp(8)).coerceAtLeast(0); lp.y = dockHeight + dp(8)
        menu.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hideSystemMenu(); false }
        windowManager.addView(menu, lp)
        systemMenu = menu
    }

    private fun hideSystemMenu() {
        val menu = systemMenu ?: return
        systemMenu = null
        systemMenuHiddenAt = SystemClock.uptimeMillis()
        try {
            windowManager.removeViewImmediate(menu)
        } catch (e: IllegalArgumentException) {
            Log.w("MackDex/Menu", "System menu window was already gone", e)
        }
    }

    private fun switchToTabletMode() {
        serviceScope.launch {
            when (val result = DesktopMode.disable(applicationContext)) {
                DesktopMode.Result.Success -> Unit
                DesktopMode.Result.NeedsShizuku -> Toast.makeText(
                    context, R.string.desktop_mode_needs_shizuku, Toast.LENGTH_LONG
                ).show()

                is DesktopMode.Result.Failure ->
                    Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun restartUI() {
        removeAllViews()
        createViews()
        updateBatteryBtn()
        if (dockInReservedStrip || sharedPreferences.getBoolean("pin_dock", true))
            pinDock()
        else
            Toast.makeText(context, R.string.start_message, Toast.LENGTH_LONG).show()
    }

    fun showFirstDockHideDialog(activationMethod: String) {
        val dialog = DockDialog(context, true)
        dialog.setTitle(R.string.dock_hidden)
        val message =
            if (activationMethod == "swipe") R.string.dock_hidden_message_swipe else R.string.dock_hidden_message_handle
        dialog.setMessage(message)
        dialog.setPositiveButton(R.string.close, null)
        dialog.setCancelable(false)
        dialog.show()
        sharedPreferences.edit { putBoolean("first_hide", false) }
    }

    private fun updateWiFiStatus() {
        val wifiIcon = AppCompatResources.getDrawable(this, R.drawable.ic_wifi_on)!!
        val enabled = wifiManager.isWifiEnabled
        if (quickSettingsPanelVisible) {
            if (enabled) {
                wifiIcon.setColorFilter(
                    getMainColors(sharedPreferences, context)[0],
                    PorterDuff.Mode.SRC_ATOP
                )
                ColorUtils.applyColor(wifiButton!!, getColor(R.color.action))
            } else {
                ColorUtils.applyMainColor(context, sharedPreferences, wifiButton!!)
            }
            wifiButton?.setImageDrawable(wifiIcon)
            val wifiSsidTv = quickSettingsPanel!!.findViewById<TextView>(R.id.wifi_ssid_tv)
            wifiManagerWrapper?.getConnectionInfo()?.let {
                if (it.ssid.startsWith("<") && it.ssid.endsWith(">"))
                    wifiSsidTv.isVisible = false
                else {
                    wifiSsidTv.isVisible = true
                    wifiSsidTv.text = it.ssid.replace("\"", "")
                }
            }
        }
        wifiBtn.setImageResource(if (enabled) R.drawable.ic_wifi_on else R.drawable.ic_wifi_off)
    }

    private fun updateBluetoothStatus() {
        val bluetoothIcon = AppCompatResources.getDrawable(this, R.drawable.ic_bluetooth)!!
        val enabled = bluetoothManager.adapter?.isEnabled ?: false
        if (quickSettingsPanelVisible) {
            if (enabled) {
                bluetoothIcon.setColorFilter(
                    getMainColors(sharedPreferences, context)[0],
                    PorterDuff.Mode.SRC_ATOP
                )
                ColorUtils.applyColor(bluetoothButton!!, getColor(R.color.action))
            } else {
                ColorUtils.applyMainColor(context, sharedPreferences, bluetoothButton!!)
            }
            bluetoothButton?.setImageDrawable(bluetoothIcon)
        }
        bluetoothBtn.setImageResource(R.drawable.ic_bluetooth)
        if (!barDockLayout) bluetoothBtn.isVisible =
            enabled && sharedPreferences.getBoolean("enable_qs_bluetooth$orientationValue", true)
    }

    private fun bluetoothIsOn() = Settings.Global.getInt(contentResolver, Settings.Global.BLUETOOTH_ON, 0) == 1

    private fun removeAllViews() {
        // Each window is taken down on its own: a view that is not attached (the app menu while
        // it is closed, for one) throws, and that must not stop the others from being removed.
        fun safely(step: () -> Unit) { try { step() } catch (_: Exception) {} }
        fun detach(manager: WindowManager, view: View?) {
            if (view != null && view.isAttachedToWindow) safely { manager.removeViewImmediate(view) }
        }
        safely { controlPanel?.hide() }
        safely { notificationCenter?.hide() }
        safely { hideSystemMenu() }
        safely { hideDockLabel() }
        safely { hideFloatingBar() }
        safely { hideFolderPopup() }
        safely { hideNotificationBanner(false) }
        safely { if (powerMenuVisible) hidePowerMenu() }
        panelClosers.forEach { safely(it) }
        safely { startMenu?.hide() }
        safely { chromeLauncher?.hide() }
        safely { win10Menu?.hide() }
        detach(windowManager, dragGhost); dragGhost = null
        detach(topBarWindowManager(), titleBar); titleBar = null
        detach(dockWindowManager(), dock)
        detach(topBarWindowManager(), topBar)
        detach(windowManager, dockHandle)
        detach(windowManager, appMenu); appMenuVisible = false
        detach(windowManager, topRightCorner)
        detach(windowManager, bottomRightCorner)
        detach(windowManager, notificationLayout?.notificationLayout)

        dock = null
        topBar = null
        topBarTitle = null
        controlPanel = null
        notificationCenter = null
        dockHandle = null
        appMenu = null
        topRightCorner = null
        bottomRightCorner = null
        notificationLayout = null
    }

    inner class HotCornersHoverListener(val key: String) : View.OnHoverListener {
        override fun onHover(
            v: View?,
            event: MotionEvent
        ): Boolean {
            if (event.action == MotionEvent.ACTION_HOVER_ENTER) {
                // The corner that was entered, not always the top one; and posted on the view, so
                // the check goes away with it when the corners are rebuilt.
                v?.postDelayed({
                    if (v.isHovered && !serviceStopped) performNavAction(key)
                }, sharedPreferences.getString("hot_corners_delay", "300")?.toLongOrNull() ?: 300L)
            }
            return false
        }
    }

    private fun bindNotificationService() {
        if (notificationBridge != null)
            return
        bindService(
            Intent(
                this,
                NotificationService::class.java
            ).setAction(ACTION_BIND_NOTIFICATION_SERVICE), notificationServiceConnection,
            BIND_AUTO_CREATE
        )
    }

    private val notificationServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(
            p0: ComponentName?,
            p1: IBinder?
        ) {
            notificationBridge = INotificationServiceBridge.Stub.asInterface(p1)
            notificationBridge?.registerCallback(object : INotificationCallback.Stub() {
                override fun onNotificationPosted(sbn: StatusBarNotification?) {
                    sbn?.let { showNotificationBanner(it) }
                    notificationCenter?.refreshNotifications()
                    if (quickSettingsPanelVisible)
                        updateNotificationArea()
                    updateNotificationCount()
                    notificationLayout?.let {
                        it.updateNotificationLayout(sbn!!)
                        windowManager.updateViewLayout(
                            it.notificationLayout,
                            it.notificationLayoutParams
                        )
                    }
                }

                override fun onNotificationRemoved(sbn: StatusBarNotification?) {
                    notificationCenter?.refreshNotifications()
                    if (quickSettingsPanelVisible)
                        updateNotificationArea()
                    updateNotificationCount()
                }

            })
        }

        override fun onServiceDisconnected(p0: ComponentName?) {
            notificationBridge = null
        }

    }

    override fun onNotificationClicked(sbn: StatusBarNotification, item: View) {
        val notification = sbn.notification
        if (notification.contentIntent != null) {
            try {
                notification.contentIntent.send()
                if (sbn.isClearable)
                    notificationBridge?.mCancelNotification(sbn.key)
            } catch (_: CanceledException) {
            }
        }
    }

    override fun onNotificationLongClicked(notification: StatusBarNotification, item: View) {
        item.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val dialog = DockDialog(context, true)
        dialog.setTitle(R.string.hide_notifications)
        dialog.setMessage(R.string.hide_notification_panel)
        dialog.setNegativeButton(R.string.cancel, null)
        dialog.setPositiveButton(
            R.string.hide
        ) { dialog, which ->
            val savedApps = sharedPreferences.getStringSet(
                "ignored_notifications_panel",
                setOf()
            )!!
            val ignoredApps = mutableSetOf<String>()
            ignoredApps.addAll(savedApps)
            ignoredApps.add(notification.packageName)
            Toast.makeText(this, ignoredApps.toString(), Toast.LENGTH_LONG).show()
            sharedPreferences.edit { putStringSet("ignored_notifications_panel", ignoredApps) }
            Toast.makeText(
                this@DockService,
                R.string.silenced_notifications,
                Toast.LENGTH_LONG
            )
                .show()
        }
        dialog.show()
    }

    override fun onNotificationCancelClicked(notification: StatusBarNotification, item: View) {
        notificationBridge?.mCancelNotification(notification.key)
    }

    private fun updateNotificationCount() {
        val count = notificationBridge?.notificationCount ?: 0
        if (barDockLayout) {
            // macOS style: no counter, just a red dot beside the clock while something is waiting.
            notificationBtn.visibility = View.GONE
            topBar?.findViewById<View>(R.id.notification_dot)?.isVisible = count > 0
            return
        }
        if (shellLayout == ShellLayout.CLASSIC) {
            // Windows 10: the Action Center icon at the end of the tray, with the count in a blue bubble.
            notificationBtn.visibility = View.VISIBLE
            notificationBtn.setTextColor(android.graphics.Color.WHITE)
            if (count > 0) {
                notificationBtn.setBackgroundResource(R.drawable.circle)
                notificationBtn.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF0078D7.toInt())
                notificationBtn.text = count.toString()
            } else {
                notificationBtn.setBackgroundResource(R.drawable.ic_notifications)
                notificationBtn.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
                notificationBtn.text = ""
            }
            dock?.findViewById<View>(R.id.notification_dot)?.isVisible = false
            return
        }
        if (shellLayout.isWindows) {
            // Windows 11: no counter in the tray; the notification panel lists what is waiting.
            notificationBtn.visibility = View.GONE
            dock?.findViewById<View>(R.id.notification_dot)?.isVisible = count > 0
            return
        }
        if (count > 0) {
            notificationBtn.setBackgroundResource(R.drawable.circle)
            notificationBtn.text = count.toString()
        } else {
            notificationBtn.setBackgroundResource(R.drawable.ic_expand_up_circle)
            notificationBtn.text = ""
        }
    }

    private fun showSettingsPermissionDialog() {
        val dialog = DockDialog(context, true)
        dialog.setTitle(R.string.missing_permission)
        dialog.setMessage(R.string.write_settings_desc)
        dialog.setNegativeButton(R.string.cancel, null)
        dialog.setPositiveButton(
            R.string.manage
        ) { dialog, which ->
            launchApp(
                null, null, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData("package:${packageName}".toUri())
            )
        }
        dialog.show()
    }

    private val wifiNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            serviceScope.launch {
                if (quickSettingsPanelVisible)
                    updateWiFiStatus()
            }
        }

        override fun onLost(network: Network) {
            serviceScope.launch {
                if (quickSettingsPanelVisible)
                    updateWiFiStatus()
            }
        }

    }
}

/** One row of a top bar menu. A null [label] is a separator; a disabled entry is a section header. */
private class MenuEntry(
    val label: String?,
    val shortcut: String? = null,
    val enabled: Boolean = true,
    val action: (() -> Unit)? = null
)
