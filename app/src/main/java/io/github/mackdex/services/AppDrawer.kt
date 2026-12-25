package io.github.mackdex.services

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.Uri
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.mackdex.R
import io.github.mackdex.activities.MainActivity
import io.github.mackdex.adapters.AppAdapter
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.drawer.AppFolder
import io.github.mackdex.drawer.AppFolders
import io.github.mackdex.drawer.FolderAdapter
import io.github.mackdex.drawer.FolderGroup
import io.github.mackdex.models.App
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.ColorUtils
import io.github.mackdex.utils.ColorUtils.getMainColors
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.IconPackUtils
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.UnsupportedEncodingException
import java.net.URLEncoder

/**
 * The app drawer of the macOS layout (Launchpad's window), and of the Start-style menu in the
 * layouts that do not have their own: its search box, favourites, folders, and the grid of apps.
 * It owns the views and what they show; the shell decides when it opens and closes.
 */
class AppDrawer(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val host: Host
) {
    interface Host {
        val layout: ShellLayout
        val barDockLayout: Boolean
        val dockHeight: Int
        val preferSecondaryDisplay: Boolean
        val iconPackUtils: IconPackUtils?
        val appClicks: AppAdapter.OnAppClickListener
        val launchpad: Launchpad
        fun prefInt(key: String, default: Int): Int
        fun launchApp(mode: String?, packageName: String?, intent: Intent? = null)
        fun onAppClicked(app: App, view: View)
        fun hideAppMenu()
        fun togglePower()
        fun powerDialog()
    }

    var appMenu: LinearLayout? = null
        private set
    lateinit var searchLayout: LinearLayout; private set
    lateinit var searchEntry: LinearLayout; private set
    lateinit var searchEt: EditText; private set
    lateinit var appsGv: RecyclerView; private set
    lateinit var favoritesGv: RecyclerView; private set
    lateinit var pageDots: LinearLayout; private set
    lateinit var folderHeader: View; private set
    lateinit var powerBtn: ImageView; private set
    private lateinit var searchTv: TextView
    private lateinit var appsSeparator: View
    private lateinit var folderTitleTv: TextView

    /** Every app the drawer lists (hidden ones left out); Spotlight searches the same list. */
    val apps: List<App> get() = drawerApps

    private var drawerApps: List<App> = emptyList()
    private var drawerGroups: List<FolderGroup> = emptyList()
    private var openFolder: AppFolder? = null
    private var drawerShowing: Any? = null

    /** Makes the next render rebuild its adapter. */
    fun resetShowing() { drawerShowing = null }

    /** Drops the window and the views; the shell calls this when it rebuilds. */
    fun release() {
        appMenu?.takeIf { it.isAttachedToWindow }?.let { try { windowManager.removeView(it) } catch (_: IllegalArgumentException) {} }
        appMenu = null
    }

    fun show() {
        val layoutParams: WindowManager.LayoutParams?
        val displayId =
            if (host.preferSecondaryDisplay) DeviceUtils.getSecondaryDisplay(context).displayId else Display.DEFAULT_DISPLAY
        val deviceWidth = DeviceUtils.getDisplayBounds(context, displayId).width()
        val deviceHeight = DeviceUtils.getDisplayBounds(context, displayId).height()
        val margins = Utils.dpToPx(context, 2)
        val statusBarHeight = DeviceUtils.getStatusBarHeight(context)
        val usableHeight = deviceHeight - host.dockHeight - statusBarHeight - margins
        // In Bar + Dock the drawer is Launchpad: it fills the screen above the dock.
        val padded = host.barDockLayout
        val avatar = appMenu!!.findViewById<View>(R.id.avatar_iv)
        avatar.isVisible = !padded
        powerBtn.isVisible = !padded
        val searchParams = searchEntry.layoutParams as LinearLayout.LayoutParams
        val inset = if (padded) (deviceWidth * 0.28f).toInt() else 0
        searchParams.marginStart = inset
        searchParams.marginEnd = inset
        searchEntry.layoutParams = searchParams
        if (padded || prefs.getBoolean("app_menu_fullscreen", false)) {
            layoutParams =
                Utils.makeWindowParams(
                    -1,
                    usableHeight + margins,
                    context,
                    host.preferSecondaryDisplay
                )
            layoutParams.y = host.dockHeight
            if (prefs.getInt("dock_layout", -1) != 0) {
                val padding = Utils.dpToPx(context, 24)
                appMenu!!.setPadding(padding, padding, padding, padding)
                searchEntry.gravity = Gravity.CENTER
                searchLayout.gravity = Gravity.CENTER
                // Launchpad is seven wide, with room at the sides, like macOS's.
                val columns = if (padded) 7 else 10
                appsGv.layoutManager = GridLayoutManager(context, columns)
                favoritesGv.layoutManager = GridLayoutManager(context, columns)
                val side = if (padded) (deviceWidth * 0.12f).toInt() else 0
                for (grid in listOf(appsGv, favoritesGv)) grid.setPadding(side, 0, side, 0)
            } else {
                appsGv.layoutManager = GridLayoutManager(context, 5)
                favoritesGv.layoutManager = GridLayoutManager(context, 5)
            }
            appMenu!!.setBackgroundResource(R.drawable.rect)
        } else {
            val width = Utils.dpToPx(
                context,
                host.prefInt("app_menu_width", 650)
            )
            val height = Utils.dpToPx(
                context,
                host.prefInt("app_menu_height", 540)
            )
            layoutParams = Utils.makeWindowParams(
                width.coerceAtMost(deviceWidth - margins * 2), height.coerceAtMost(usableHeight),
                context, host.preferSecondaryDisplay
            )
            layoutParams.x = if (host.layout.centredDrawer) 0 else margins
            layoutParams.y = margins + host.dockHeight +
                    if (host.barDockLayout) Utils.dpToPx(context, FLOATING_DOCK_MARGIN_DP * 2) else 0
            appsGv.layoutManager = GridLayoutManager(
                context,
                host.prefInt("num_columns", 5)
            )
            favoritesGv.layoutManager = GridLayoutManager(
                context,
                host.prefInt("num_columns", 5)
            )
            val padding = Utils.dpToPx(context, 10)
            appMenu!!.setPadding(padding, padding, padding, padding)
            searchEntry.gravity = Gravity.START
            searchLayout.gravity = Gravity.START
            appMenu!!.setBackgroundResource(R.drawable.round_rect)
        }
        layoutParams.flags = (WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        val hAlign = if (host.layout.centredDrawer || prefs.getBoolean(
                "center_app_menu",
                false
            )
        ) Gravity.CENTER_HORIZONTAL else Gravity.START
        layoutParams.gravity = Gravity.BOTTOM or hAlign
        ColorUtils.applyMainColor(context, prefs, appMenu!!)
        if (padded) {
            appMenu!!.setBackgroundResource(R.drawable.launchpad_bg)
            appMenu!!.backgroundTintList = null
            appMenu!!.background.clearColorFilter()
        }
        ColorUtils.applyColor(appsSeparator, getMainColors(prefs, context)[4])

        //Load apps
        update()
        loadFavorites()

        //Load user info
        val avatarIv = appMenu!!.findViewById<ImageView>(R.id.avatar_iv)
        val userNameTv = appMenu!!.findViewById<TextView>(R.id.user_name_tv)

        if (AppUtils.isSystemApp(context, context.packageName)) {
            val name = DeviceUtils.getUserName(context)
            if (name != null) userNameTv.text = name
            val icon = DeviceUtils.getUserIcon(context)
            if (icon != null) avatarIv.setImageBitmap(icon)
        } else {
            val name = prefs.getString("user_name", "")
            if (name!!.isNotEmpty()) userNameTv.text = name
            val iconUri = prefs.getString("user_icon_uri", "default")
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
        val tabletMode = prefs.getInt("dock_layout", -1) == 1

        searchEt.showSoftInputOnFocus = softwareKeyboard || tabletMode
        searchEt.requestFocus()

        if (appMenu?.isAttachedToWindow != true) windowManager.addView(appMenu, layoutParams)
    }

    fun hide() {
        host.launchpad.hideFolderPopup()
        openFolder = null
        searchEt.setText("")
        // The flag can outlive the window (a rebuild while the menu was open), so ask the view.
        appMenu?.takeIf { it.isAttachedToWindow }?.let {
            try { windowManager.removeView(it) } catch (_: IllegalArgumentException) {}
        }
    }

    private suspend fun fetchInstalledApps(): ArrayList<App> = withContext(Dispatchers.Default) {
        return@withContext AppUtils.getInstalledApps(context)
    }

    fun update(recreateAdapter: Boolean = false) {
        scope.launch(Dispatchers.Default) {
            val hiddenApps = prefs.getStringSet(
                "hidden_apps_grid",
                setOf()
            )!!
            val apps = fetchInstalledApps().filterNot { hiddenApps.contains(it.packageName) }

            val groups = AppFolders.group(context, prefs, apps)

            withContext(Dispatchers.Main) {
                if (appMenu == null) return@withContext
                drawerApps = apps
                drawerGroups = groups
                drawerShowing = null
                host.launchpad.invalidate()
                render()
            }
        }
    }

    /**
     * Shows what the drawer should show right now: search results while a query is typed,
     * the apps of the open folder, the folders, or every app when folders are turned off.
     */
    fun render() {
        val query = searchEt.text?.toString().orEmpty()
        val large = (prefs.getBoolean("app_menu_fullscreen", false) || host.barDockLayout)
                && prefs.getInt("dock_layout", -1) != 0
        val group = drawerGroups.firstOrNull { it.folder == openFolder }
        // Launchpad lays every app out on pages that are swiped sideways, like macOS's.
        val paged = host.barDockLayout && query.length <= 1 && openFolder == null && large
        if (paged) {
            if (appsGv.width == 0 || appsGv.height == 0) {
                appsGv.post { render() }
                return
            }
            host.launchpad.showPages(drawerApps)
            return
        } else if (host.launchpad.pagedMode) host.launchpad.leavePages()
        if (query.length > 1 || !AppFolders.isEnabled(prefs)) {
            folderHeader.visibility = View.GONE
            var adapter = appsGv.adapter
            if (adapter !is AppAdapter || drawerShowing != "all") {
                adapter = AppAdapter(context, drawerApps, host.appClicks, large, host.iconPackUtils)
                appsGv.adapter = adapter
                drawerShowing = "all"
            }
            adapter.filter(query)
        } else if (group != null) {
            folderHeader.visibility = View.VISIBLE
            folderTitleTv.text = context.getString(group.folder.titleRes)
            if (drawerShowing != group.folder) {
                appsGv.adapter = AppAdapter(context, group.apps, host.appClicks, large, host.iconPackUtils)
                drawerShowing = group.folder
            }
        } else {
            openFolder = null
            folderHeader.visibility = View.GONE
            if (drawerShowing != "folders") {
                appsGv.adapter = FolderAdapter(context, drawerGroups, host.iconPackUtils) { folder ->
                    openFolder = folder
                    render()
                }
                drawerShowing = "folders"
            }
        }
    }
    private fun toggleFavorites(visible: Boolean) {
        favoritesGv.visibility = if (visible) View.VISIBLE else View.GONE
        appsSeparator.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun loadFavorites() {
        val apps = AppUtils.getPinnedApps(context, AppUtils.PINNED_LIST)
        toggleFavorites(apps.isNotEmpty())
        val menuFullscreen = prefs.getBoolean("app_menu_fullscreen", false)
        val phoneLayout = prefs.getInt("dock_layout", -1) == 0
        favoritesGv.adapter =
            AppAdapter(context, apps, host.appClicks, menuFullscreen && !phoneLayout, host.iconPackUtils)
    }

    fun create() {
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
            render()
        }
        val avatarIv = appMenu!!.findViewById<ImageView>(R.id.avatar_iv)
        powerBtn.setOnClickListener {
            if (prefs.getBoolean("enable_power_menu", false)) {
                host.togglePower()
            } else host.powerDialog()
            host.hideAppMenu()
        }
        searchTv.setOnClickListener {
            try {
                host.launchApp(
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
                render()
                if (text.length > 1) {
                    searchLayout.visibility = View.VISIBLE
                    searchTv.text =
                        context.getString(R.string.search_for) + " \"" + text + "\" " + context.getString(R.string.on_google)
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
                    host.onAppClicked(firstResult, appsGv)
                    return@setOnKeyListener true
                } else if (code == KeyEvent.KEYCODE_ESCAPE && openFolder != null
                    && searchEt.text.isEmpty()
                ) {
                    openFolder = null
                    render()
                    return@setOnKeyListener true
                } else if ((code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BACK) && host.barDockLayout) {
                    // Launchpad: Esc and Back step out one level at a time (folder, then search text), then close it.
                    if (openFolder != null && searchEt.text.isEmpty()) { openFolder = null; render() }
                    else if (searchEt.text.isNotEmpty()) searchEt.setText("")
                    else host.hideAppMenu()
                    return@setOnKeyListener true
                } else if (code == KeyEvent.KEYCODE_ENTER && searchEt.text.toString().length > 1) {
                    try {
                        host.launchApp(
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
            if (AppUtils.isSystemApp(context, context.packageName))
                host.launchApp(null, null, Intent("android.settings.USER_SETTINGS"))
            else
                host.launchApp(null, null, Intent(context, MainActivity::class.java))
        }

        update()

        //TODO: Filter app button menu click only
        // Launchpad fills the screen, so a tap on its empty backdrop closes it. Taps on an app, the search
        // field or a page swipe are consumed by those views first; only the empty space ends up here.
        appsGv.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            private val taps = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    if (host.barDockLayout && host.launchpad.pagedMode && !onApp(e)) host.hideAppMenu()
                    return false
                }
            })

            /** True when the finger is on an app or folder icon of the page in view. */
            private fun onApp(e: MotionEvent): Boolean {
                val page = appsGv.findChildViewUnder(e.x, e.y) as? RecyclerView ?: return false
                return page.findChildViewUnder(e.x - page.left, e.y - page.top) != null
            }

            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                taps.onTouchEvent(e)
                return false
            }
        })
        appMenu!!.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE
                && (event.y < appMenu!!.measuredHeight || event.x > appMenu!!.measuredWidth)
            ) {
                host.hideAppMenu()
            }
            if (host.barDockLayout) {
                // Empty space outside the grid (around the search field, beside the page dots).
                if (event.action == MotionEvent.ACTION_UP) host.hideAppMenu()
                return@setOnTouchListener event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_UP
            }
            false
        }
    }
}
