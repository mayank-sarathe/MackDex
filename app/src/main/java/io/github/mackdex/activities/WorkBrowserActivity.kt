package io.github.mackdex.activities

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import io.github.mackdex.R
import io.github.mackdex.desktop.PageKit
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.privileged.AdbShell
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Work Mode Browser: a tabbed desktop-style browser on Android's own System WebView (nothing bundled), and the one place
 * Work Mode Meetings lives now. Tabs, an address bar that is also the search box, back / forward / reload, a Meetings
 * home as the New Tab page, bookmarks, history, downloads, find in page, zoom, a Desktop site switch the user controls,
 * an optional ad and tracker blocker and the user's own userscripts. Every surface is drawn through [PageKit], so it
 * follows the layout in use (macOS, Windows 11, Windows 10, ChromeOS).
 *
 * Camera and microphone are asked for in the app first. Screen sharing is an opt-in extra: WebView has no
 * getDisplayMedia, so when a page asks and the user agrees, the MackDex helper streams the screen (H.264 through
 * `screenrecord`) into the page, which decodes it and offers it as the shared screen. Never silent: it asks each time and
 * a banner with Stop stays on screen. Chrome extensions (.crx) cannot run here: WebView has no extension engine.
 */
class WorkBrowserActivity : AppCompatActivity() {
    private lateinit var kit: PageKit
    lateinit var store: BrowserStore
    private val ui = Handler(Looper.getMainLooper())

    private class Tab(val id: Int, var home: Boolean) {
        var web: WebView? = null
        var title = ""; var url = ""; var secure = false; var loading = false; var failed = false
    }
    private val tabs = ArrayList<Tab>()
    private var current: Tab? = null
    private var nextId = 1

    private lateinit var tabRow: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var content: FrameLayout
    private lateinit var address: EditText
    private lateinit var lockView: TextView
    private lateinit var starBtn: TextView
    private lateinit var backBtn: TextView
    private lateinit var fwdBtn: TextView
    private lateinit var reloadBtn: TextView
    private lateinit var desktopBtn: TextView
    private lateinit var menuBtn: TextView
    private lateinit var homeBtn: TextView
    private lateinit var sidebarBtn: TextView
    private var compact = false
    private lateinit var progress: ProgressBar
    private lateinit var shareBanner: LinearLayout
    private lateinit var sidebar: LinearLayout
    private lateinit var sideBody: LinearLayout
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView
    private lateinit var home: BrowserHome
    private var panel = 0
    private var menu: PopupWindow? = null
    private var blocked = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        title = getString(R.string.wb_name)
        supportActionBar?.hide()
        kit = PageKit(this)
        store = BrowserStore(this)
        try { WebView(this).destroy() } catch (e: Exception) {
            Toast.makeText(this, R.string.wb_no_webview, Toast.LENGTH_LONG).show(); finish(); return
        }
        home = BrowserHome(this, kit) { openFromHome(it) }
        buildChrome()
        val first = intent?.data?.toString()
        if (first != null) newTab(first) else newTab(null, home = true)
    }

    // ------------------------------------------------------------------ chrome (everything around the page)

    private val shell get() = kit.shell
    private fun radiusControl() = when (shell) { ShellLayout.CLASSIC -> 0; ShellLayout.SHELF -> 100; ShellLayout.BAR_DOCK -> 7; else -> 5 }
    private fun ripple(r: Int) = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { cornerRadius = kit.dp(r).toFloat(); setColor(Color.WHITE) })

    private fun glyphButton(glyph: String, desc: String, on: () -> Unit) = TextView(this).apply {
        text = glyph; setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f); gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        contentDescription = desc; minWidth = kit.dp(38); minHeight = kit.dp(38)
        background = null; foreground = ripple(radiusControl()); isClickable = true
        setOnClickListener { on() }
    }

    private fun buildChrome() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(kit.look.bg); setPadding(0, kit.dp(34), 0, 0) }

        // Tab strip: tabs, then "+" ; scrolls sideways when there are many.
        tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabRow, FrameLayout.LayoutParams(-2, -1)) }
        val strip = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(8), kit.dp(4), kit.dp(8), 0); setBackgroundColor(kit.look.bg) }
        strip.addView(tabScroll, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(strip, LinearLayout.LayoutParams(-1, kit.dp(42)))

        // Navigation strip + omnibox.
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(8), kit.dp(5), kit.dp(8), kit.dp(5)); setBackgroundColor(kit.look.surface)
        }
        backBtn = glyphButton("‹", getString(R.string.wb_back)) { current?.web?.takeIf { it.canGoBack() }?.goBack() }
        fwdBtn = glyphButton("›", getString(R.string.wb_forward)) { current?.web?.takeIf { it.canGoForward() }?.goForward() }
        reloadBtn = glyphButton("⟳", getString(R.string.wb_reload)) { current?.let { t -> if (t.loading) t.web?.stopLoading() else if (t.failed && t.url.isNotBlank()) loadIn(t, t.url) else t.web?.reload() } }
        bar.addView(backBtn); bar.addView(fwdBtn); bar.addView(reloadBtn)
        homeBtn = glyphButton("⌂", getString(R.string.wbm_home)) { openHomeTab() }
        bar.addView(homeBtn)

        val omni = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(10), 0, kit.dp(4), 0)
            background = kit.shape(kit.look.bg, if (shell == ShellLayout.SHELF) 100 else radiusControl().coerceAtLeast(5), if (kit.look.flat) 0xFF555555.toInt() else 0x33FFFFFF)
        }
        lockView = TextView(this).apply { textSize = 13f; setPadding(0, 0, kit.dp(6), 0); setTextColor(0xFF9A9AA0.toInt()); setOnClickListener { explainLock() } }
        omni.addView(lockView)
        address = EditText(this).apply {
            hint = getString(R.string.wb_address_hint); setHintTextColor(0xFF6E6E73.toInt()); setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f); setSingleLine(); background = null; setPadding(0, kit.dp(9), 0, kit.dp(9))
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI or android.text.InputType.TYPE_CLASS_TEXT
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, _, _ -> go(text.toString()); true }
            setOnKeyListener { _, code, ev -> if (code == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_UP) { go(text.toString()); true } else false }
        }
        omni.addView(address, LinearLayout.LayoutParams(0, -2, 1f))
        desktopBtn = TextView(this).apply {
            textSize = 11.5f; gravity = Gravity.CENTER; setPadding(kit.dp(9), kit.dp(5), kit.dp(9), kit.dp(5)); isClickable = true
            setOnClickListener { setDesktop(!store.desktop) }
        }
        omni.addView(desktopBtn, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = kit.dp(2) })
        starBtn = glyphButton("☆", getString(R.string.wbm_bookmark)) { toggleBookmark() }.apply { minWidth = kit.dp(34); minHeight = kit.dp(34) }
        omni.addView(starBtn)
        bar.addView(omni, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = kit.dp(6); marginEnd = kit.dp(6) })
        sidebarBtn = glyphButton("▤", getString(R.string.wbm_sidebar)) { toggleSidebar() }
        bar.addView(sidebarBtn)
        menuBtn = glyphButton("⋮", getString(R.string.wbm_menu)) { showMenu(menuBtn) }
        bar.addView(menuBtn)
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        if (kit.look.stroke != 0 || kit.look.flat) root.addView(View(this).apply { setBackgroundColor(if (kit.look.flat) 0xFF3C3C3C.toInt() else 0x1AFFFFFF) }, LinearLayout.LayoutParams(-1, 1))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE; progressTintList = ColorStateList.valueOf(kit.accent)
        }
        root.addView(progress, LinearLayout.LayoutParams(-1, kit.dp(3)))

        // Find in page.
        findBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; setBackgroundColor(kit.look.surface); setPadding(kit.dp(10), kit.dp(4), kit.dp(10), kit.dp(4))
        }
        findInput = EditText(this).apply {
            hint = getString(R.string.wbm_find_hint); setHintTextColor(0xFF6E6E73.toInt()); setTextColor(Color.WHITE); setSingleLine(); textSize = 14f
            imeOptions = EditorInfo.IME_ACTION_SEARCH; background = kit.shape(kit.look.bg, radiusControl().coerceAtLeast(4), 0x33FFFFFF); setPadding(kit.dp(10), kit.dp(7), kit.dp(10), kit.dp(7))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { runFind(s?.toString().orEmpty()) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
            setOnEditorActionListener { _, _, _ -> current?.web?.findNext(true); true }
        }
        findCount = TextView(this).apply { setTextColor(0xFF9A9AA0.toInt()); textSize = 12.5f; setPadding(kit.dp(10), 0, kit.dp(6), 0) }
        findBar.addView(findInput, LinearLayout.LayoutParams(kit.dp(280), -2))
        findBar.addView(findCount)
        findBar.addView(glyphButton("▲", getString(R.string.wbm_find_prev)) { current?.web?.findNext(false) })
        findBar.addView(glyphButton("▼", getString(R.string.wbm_find_next)) { current?.web?.findNext(true) })
        findBar.addView(glyphButton("✕", getString(R.string.wbm_find_close)) { closeFind() })
        root.addView(findBar, LinearLayout.LayoutParams(-1, -2))

        shareBanner = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
            setBackgroundColor(0xFFB3261E.toInt()); setPadding(kit.dp(12), kit.dp(6), kit.dp(12), kit.dp(6))
            addView(TextView(this@WorkBrowserActivity).apply { text = getString(R.string.wb_sharing); setTextColor(Color.WHITE); textSize = 13.5f }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@WorkBrowserActivity).apply {
                text = getString(R.string.wb_share_stop); setTextColor(Color.WHITE); textSize = 13.5f
                setTypeface(typeface, Typeface.BOLD); setPadding(kit.dp(10), kit.dp(6), kit.dp(10), kit.dp(6))
                isClickable = true; setOnClickListener { stopShare(tellPage = true) }
            })
        }
        root.addView(shareBanner, LinearLayout.LayoutParams(-1, -2))

        // Body: collapsible sidebar on the left, the page on the right.
        val body = LinearLayout(this)
        sidebar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(kit.look.surface); visibility = if (store.sidebar) View.VISIBLE else View.GONE }
        buildSidebar()
        body.addView(sidebar, LinearLayout.LayoutParams(kit.dp(290), -1))
        body.addView(View(this).apply { setBackgroundColor(if (kit.look.flat) 0xFF3C3C3C.toInt() else 0x1AFFFFFF) }, LinearLayout.LayoutParams(1, -1))
        content = FrameLayout(this).apply { setBackgroundColor(kit.look.bg) }
        body.addView(content, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        updateDesktopLabel()
        // Responsive: in a narrow window the less-used buttons move into the menu and the sidebar gets out of the way.
        compact = false
        root.addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ -> adaptToWidth(((r - l) / resources.displayMetrics.density).toInt()) }
    }

    private fun adaptToWidth(wDp: Int) {
        if (wDp <= 0) return
        val narrow = wDp < 640
        if (narrow != compact) {
            compact = narrow
            val v = if (narrow) View.GONE else View.VISIBLE
            fwdBtn.visibility = v; homeBtn.visibility = v; desktopBtn.visibility = v
        }
        val tiny = wDp < 480   // phone-width window: the address bar gets everything it can
        val tv = if (tiny) View.GONE else View.VISIBLE
        sidebarBtn.visibility = tv; starBtn.visibility = tv; lockView.visibility = tv
        val showSide = store.sidebar && wDp >= 760
        val want = if (showSide) View.VISIBLE else View.GONE
        if (sidebar.visibility != want) { sidebar.visibility = want; if (showSide) showPanel(panel) }
    }

    // ------------------------------------------------------------------ tabs

    private fun tabLook(active: Boolean): GradientDrawable = when (shell) {
        ShellLayout.BAR_DOCK -> kit.shape(if (active) 0xFF48484A.toInt() else 0x00000000, 8, if (active) 0x40FFFFFF else 0)
        ShellLayout.SHELF -> kit.shape(if (active) 0xFF3C4043.toInt() else 0x00000000, 16)
        ShellLayout.CLASSIC -> kit.shape(if (active) kit.look.surface else 0x00000000, 0)
        else -> kit.shape(if (active) kit.look.surface else 0x00000000, 8)
    }

    private fun tabTitle(t: Tab) = when {
        t.home -> getString(R.string.wbm_home)
        t.title.isNotBlank() -> t.title
        t.url.isNotBlank() -> Uri.parse(t.url).host ?: t.url
        else -> getString(R.string.wbm_new_tab)
    }

    private fun rebuildTabs() {
        tabRow.removeAllViews()
        tabs.forEachIndexed { i, t ->
            val active = t === current
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            if (shell == ShellLayout.CLASSIC) cell.addView(View(this).apply { setBackgroundColor(if (active) kit.accent else 0x00000000) }, LinearLayout.LayoutParams(-1, kit.dp(2)))
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; background = tabLook(active); foreground = ripple(if (shell == ShellLayout.CLASSIC) 0 else 8)
                setPadding(kit.dp(12), 0, kit.dp(4), 0); isClickable = true
                setOnClickListener { selectTab(t) }
                setOnLongClickListener { closeTab(t); true }
            }
            row.addView(TextView(this).apply { text = if (t.home) "⌂ " else if (t.loading) "◌ " else ""; setTextColor(kit.accent); textSize = 13f })
            row.addView(TextView(this).apply {
                text = tabTitle(t); setTextColor(if (active) Color.WHITE else 0xFFB4B4B9.toInt()); textSize = 13f; setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = kit.dp(150)
                if (active) setTypeface(typeface, Typeface.BOLD)
            })
            row.addView(TextView(this).apply {
                text = "×"; setTextColor(0xFF9A9AA0.toInt()); textSize = 17f; gravity = Gravity.CENTER; contentDescription = getString(R.string.wbm_close_tab)
                setPadding(kit.dp(8), 0, kit.dp(8), 0); isClickable = true; setOnClickListener { closeTab(t) }
            })
            cell.addView(row, LinearLayout.LayoutParams(-2, kit.dp(34)))
            if (shell == ShellLayout.CENTERED && active) cell.addView(View(this).apply { background = kit.shape(kit.accent, 2) }, LinearLayout.LayoutParams(kit.dp(22), kit.dp(3)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = -kit.dp(3) })
            tabRow.addView(cell, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = kit.dp(if (shell == ShellLayout.CLASSIC) 1 else 3) })
            if (shell == ShellLayout.CLASSIC && i < tabs.size - 1 && !active && tabs[i + 1] !== current) tabRow.addView(View(this).apply { setBackgroundColor(0xFF444444.toInt()) }, LinearLayout.LayoutParams(1, kit.dp(18)))
        }
        tabRow.addView(glyphButton("+", getString(R.string.wbm_new_tab)) { newTab(null, home = true) }.apply { textSize = 22f })
        current?.let { c -> tabRow.post { val i = tabs.indexOf(c); tabRow.getChildAt(i.coerceAtLeast(0))?.let { v -> tabScroll.smoothScrollTo((v.left - kit.dp(40)).coerceAtLeast(0), 0) } } }
    }

    private fun newTab(url: String?, home: Boolean = false, select: Boolean = true, transport: WebView.WebViewTransport? = null): Tab? {
        if (tabs.size >= MAX_TABS) { Toast.makeText(this, getString(R.string.wbm_too_many, MAX_TABS), Toast.LENGTH_SHORT).show(); return null }
        val t = Tab(nextId++, home && url == null && transport == null)
        if (!t.home) t.web = createWebView(t)
        tabs.add(t)
        if (transport != null) transport.webView = t.web
        if (select) selectTab(t) else rebuildTabs()
        if (url != null) loadIn(t, url)
        return t
    }

    private fun selectTab(t: Tab) {
        if (!tabs.contains(t)) return
        closeFind()
        current = t
        content.removeAllViews()
        if (t.home) { home.refresh(); (home.view.parent as? ViewGroup)?.removeView(home.view); content.addView(home.view, FrameLayout.LayoutParams(-1, -1)) }
        else t.web?.let { w -> (w.parent as? ViewGroup)?.removeView(w); content.addView(w, FrameLayout.LayoutParams(-1, -1)) }
        rebuildTabs(); refreshChrome()
        title = tabTitle(t)
    }

    private fun closeTab(t: Tab) {
        val i = tabs.indexOf(t); if (i < 0) return
        if (shareWeb != null && shareWeb === t.web) stopShare(tellPage = false)
        tabs.removeAt(i)
        t.web?.let { destroyWeb(it) }; t.web = null
        if (tabs.isEmpty()) { current = null; newTab(null, home = true); return }
        if (current === t) selectTab(tabs[(i - 1).coerceAtLeast(0).coerceAtMost(tabs.size - 1)]) else rebuildTabs()
    }

    private fun destroyWeb(w: WebView) {
        w.stopLoading(); w.webChromeClient = null; w.webViewClient = WebViewClient(); w.removeJavascriptInterface("MdxShare")
        (w.parent as? ViewGroup)?.removeView(w); w.destroy()
    }

    private fun openHomeTab() {
        tabs.firstOrNull { it.home }?.let { selectTab(it); return }
        newTab(null, home = true)
    }

    /** Opens [url] from the Meetings home in a tab of its own, so the home stays one tap away. */
    private fun openFromHome(raw: String) { val u = resolve(raw) ?: run { Toast.makeText(this, R.string.meet_bad_link, Toast.LENGTH_SHORT).show(); return }; newTab(u) }

    // ------------------------------------------------------------------ address and navigation

    /** Turns what was typed into an https address or a search; null when it can be neither (refused, never opened). */
    private fun resolve(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        if (t.contains("://")) {
            val u = try { Uri.parse(t) } catch (_: Exception) { return null }
            val host = u.host ?: return null
            return when (u.scheme?.lowercase()) {
                "https" -> t
                "http" -> if (isLocal(host)) t else "https://" + t.substring(t.indexOf("://") + 3)   // plain http is never loaded
                else -> null
            }
        }
        if (t.startsWith("javascript:", true) || t.startsWith("data:", true) || t.startsWith("file:", true) || t.startsWith("intent:", true) || t.startsWith("content:", true)) return null
        val hostLike = !t.contains(' ') && (Regex("^[\\w-]+(\\.[\\w-]+)+(:\\d+)?([/?#].*)?$").matches(t) || Regex("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?$", RegexOption.IGNORE_CASE).matches(t))
        if (hostLike) return (if (isLocal(t.substringBefore('/').substringBefore(':'))) "http://" else "https://") + t
        return "https://duckduckgo.com/?q=" + Uri.encode(t)
    }

    private fun isLocal(host: String) = host == "localhost" || host == "127.0.0.1"

    private fun go(raw: String) {
        val t = current ?: return
        val url = resolve(raw)
        if (url == null) { Toast.makeText(this, R.string.meet_bad_link, Toast.LENGTH_SHORT).show(); return }
        if (raw.trim().startsWith("http://", true) && url.startsWith("https://")) Toast.makeText(this, R.string.wbm_upgraded, Toast.LENGTH_SHORT).show()
        address.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(address.windowToken, 0)
        if (t.home) { // the home tab becomes a page tab
            t.home = false; t.web = createWebView(t); selectTab(t)
        }
        loadIn(t, url)
    }

    private fun loadIn(t: Tab, url: String) {
        val u = resolve(url) ?: return
        t.url = u; t.failed = false; t.title = ""
        t.web?.loadUrl(u)
        if (t === current) refreshChrome()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val d = intent.data?.toString()
        if (d != null) { val u = resolve(d); if (u != null) newTab(u) } else if (intent.getBooleanExtra("home", false)) openHomeTab()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            menu?.isShowing == true -> menu?.dismiss()
            findBar.visibility == View.VISIBLE -> closeFind()
            current?.web?.canGoBack() == true -> current?.web?.goBack()
            else -> super.onBackPressed()
        }
    }

    private fun refreshChrome() {
        val t = current ?: return
        val w = t.web
        if (!address.hasFocus()) address.setText(if (t.home) "" else t.url)
        lockView.text = when { t.home -> "⌂"; t.failed -> "⚠"; t.secure -> "🔒"; t.url.startsWith("http://") -> "⚠" else -> "" }
        lockView.setTextColor(if (t.secure && !t.failed) 0xFF30D158.toInt() else if (t.failed || t.url.startsWith("http://")) kit.warn else 0xFF9A9AA0.toInt())
        backBtn.alpha = if (w?.canGoBack() == true) 1f else 0.35f
        fwdBtn.alpha = if (w?.canGoForward() == true) 1f else 0.35f
        reloadBtn.text = if (t.loading) "✕" else "⟳"
        reloadBtn.contentDescription = getString(if (t.loading) R.string.wbm_stop else R.string.wb_reload)
        starBtn.text = if (!t.home && store.isBookmarked(t.url)) "★" else "☆"
        starBtn.setTextColor(if (starBtn.text == "★") kit.accent else Color.WHITE)
        starBtn.alpha = if (t.home) 0.35f else 1f
        if (!t.loading) progress.visibility = View.GONE
        updateDesktopLabel()
    }

    private fun explainLock() {
        val t = current ?: return
        val msg = when { t.home -> R.string.wbm_lock_home; t.failed -> R.string.wbm_lock_failed; t.secure -> R.string.wbm_lock_secure; else -> R.string.wbm_lock_insecure }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------------ web views

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(tab: Tab): WebView {
        val web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; safeBrowsingEnabled = true
            mediaPlaybackRequiresUserGesture = false
            builtInZoomControls = true; displayZoomControls = false
            setSupportMultipleWindows(true); javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false; allowContentAccess = false
            textZoom = store.zoom
        }
        applyUserAgent(web)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.addJavascriptInterface(ShareBridge(web), "MdxShare")
        web.setDownloadListener { url, ua, cd, mime, _ -> offerDownload(url, ua, cd, mime) }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val s = r.url.scheme
                if (s == "http" || s == "https" || s == "about") return false
                return true // another app's link, intent:, mailto: and the like are not followed from a page
            }
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                if (!store.blockAds || r.isForMainFrame) return null
                val host = r.url.host
                if (!BrowserStore.isBlocked(host)) return null
                val page = try { Uri.parse(v.url).host } catch (_: Exception) { null }
                if (page != null && host != null && (page == host || page.endsWith(".$host") || host.endsWith(".$page"))) return null
                blocked++
                return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
            override fun onPageStarted(v: WebView, url: String, f: android.graphics.Bitmap?) {
                if (!url.startsWith("data:")) tab.url = url
                if (url.startsWith("data:")) return
                 tab.loading = true; tab.failed = false; tab.secure = url.startsWith("https://")
                v.evaluateJavascript(SHIM, null)
                runOnUiThread { rebuildTabsIfShown(); if (tab === current) refreshChrome() }
            }
            override fun onPageCommitVisible(v: WebView, url: String) { v.evaluateJavascript(SHIM, null) }
            override fun onPageFinished(v: WebView, url: String) {
                tab.loading = false; if (!url.startsWith("data:")) tab.url = url
                if (!tab.failed) { v.evaluateJavascript(SHIM, null); store.addHistory(v.title.orEmpty(), url); runUserscripts(v, url) }
                rebuildTabsIfShown(); if (tab === current) { refreshChrome(); if (panel == 1 && sidebar.visibility == View.VISIBLE) showPanel(1) }
            }
            override fun doUpdateVisitedHistory(v: WebView, url: String, isReload: Boolean) {
                if (url.startsWith("data:")) return
                tab.url = url; tab.secure = url.startsWith("https://") && !tab.failed
                if (tab === current) refreshChrome()
            }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceError) {
                if (!r.isForMainFrame) return
                val clear = e.description?.contains("CLEARTEXT", true) == true
                showError(tab, v, r.url.toString(), if (clear) getString(R.string.wbm_err_http) else (e.description?.toString() ?: ""), clear)
            }
            override fun onReceivedSslError(v: WebView, h: android.webkit.SslErrorHandler, e: android.net.http.SslError) {
                h.cancel(); showError(tab, v, e.url ?: tab.url, getString(R.string.wbm_err_cert), false)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) {
                if (tab !== current) return
                progress.progress = p; progress.visibility = if (p in 1..99) View.VISIBLE else View.GONE
            }
            override fun onReceivedTitle(v: WebView, t: String?) {
                if (!t.isNullOrBlank() && !tab.failed) { tab.title = t; rebuildTabsIfShown(); if (tab === current) title = t }
            }
            override fun onPermissionRequest(request: PermissionRequest) { runOnUiThread { askMedia(request) } }
            override fun onPermissionRequestCanceled(request: PermissionRequest) { if (pendingPermission === request) pendingPermission = null }
            override fun onCreateWindow(v: WebView, dialog: Boolean, userGesture: Boolean, msg: android.os.Message): Boolean {
                val child = newTab(null, home = false, transport = msg.obj as WebView.WebViewTransport) ?: return false
                msg.sendToTarget(); return child.web != null
            }
            override fun onCloseWindow(window: WebView) { tabs.firstOrNull { it.web === window }?.let { closeTab(it) } }
        }
        return web
    }

    private fun rebuildTabsIfShown() { if (::tabRow.isInitialized) rebuildTabs() }

    private fun showError(tab: Tab, v: WebView, url: String, detail: String, offerHttps: Boolean) {
        tab.failed = true; tab.loading = false
        val https = if (offerHttps && url.startsWith("http://")) "https://" + url.removePrefix("http://") else null
        val esc = { s: String -> android.text.Html.escapeHtml(s) }
        val html = "<html><head><title>${esc(getString(R.string.wbm_err_title))}</title><meta name=viewport content='width=device-width,initial-scale=1'></head><body style='background:#1e1e1e;color:#eee;font-family:sans-serif;padding:8vw;max-width:640px;margin:auto'>" +
            "<h2>${esc(getString(R.string.wbm_err_title))}</h2><p style='color:#9a9aa0'>${esc(url)}</p><p>${esc(detail)}</p>" +
            (if (https != null) "<p><a style='color:#6ea8ff' href='${esc(https)}'>${esc(getString(R.string.wbm_err_try_https))}</a></p>" else "") + "</body></html>"
        v.loadDataWithBaseURL(url, html, "text/html", "utf-8", url)
        if (tab === current) refreshChrome()
    }

    private fun runUserscripts(v: WebView, url: String) {
        for (s in store.scripts()) if (s.on && BrowserStore.matches(s.match, url) && s.code.isNotBlank())
            v.evaluateJavascript("(function(){try{" + s.code + "\n}catch(e){console.error('[MackDex userscript " + s.name.replace("'", "") + "]',e)}})()", null)
    }

    // ------------------------------------------------------------------ desktop site

    private fun applyUserAgent(w: WebView) {
        val phone = WebSettings.getDefaultUserAgent(this)
        if (store.desktop) {
            val chrome = Regex("Chrome/[\\d.]+").find(phone)?.value ?: "Chrome/120.0.0.0"
            w.settings.userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
            w.settings.useWideViewPort = true; w.settings.loadWithOverviewMode = true
        } else {
            w.settings.userAgentString = phone
        }
    }

    private fun setDesktop(on: Boolean) {
        store.desktop = on
        tabs.forEach { t -> t.web?.let { applyUserAgent(it) } }
        updateDesktopLabel(); current?.web?.reload()
        if (current?.home == true) home.refresh()
    }

    private fun updateDesktopLabel() {
        val on = store.desktop
        desktopBtn.text = getString(if (on) R.string.wb_desktop_on else R.string.wb_desktop_off)
        desktopBtn.setTextColor(if (on) kit.look.onAccent else kit.accent)
        desktopBtn.background = kit.shape(if (on) kit.accent else 0x00000000, if (shell == ShellLayout.SHELF) 100 else radiusControl().coerceAtLeast(4), if (on) 0 else kit.accent)
    }

    // ------------------------------------------------------------------ bookmarks, find, zoom, downloads, clear data

    private fun toggleBookmark() {
        val t = current ?: return
        if (t.home || t.url.isBlank()) return
        val now = store.toggleBookmark(t.title.ifBlank { t.url }, t.url)
        Toast.makeText(this, if (now) R.string.wbm_bookmarked else R.string.wbm_unbookmarked, Toast.LENGTH_SHORT).show()
        refreshChrome(); if (panel == 0 && sidebar.visibility == View.VISIBLE) showPanel(0)
    }

    private fun openFind() {
        if (current?.web == null) return
        findBar.visibility = View.VISIBLE; findInput.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(findInput, 0)
        current?.web?.setFindListener { active, total, _ -> findCount.text = if (findInput.text.isNullOrEmpty()) "" else "${if (total == 0) 0 else active + 1}/$total" }
    }
    private fun runFind(q: String) { val w = current?.web ?: return; if (q.isEmpty()) { w.clearMatches(); findCount.text = "" } else w.findAllAsync(q) }
    private fun closeFind() {
        if (!::findBar.isInitialized || findBar.visibility != View.VISIBLE) return
        findBar.visibility = View.GONE; current?.web?.clearMatches(); findInput.setText("")
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(findInput.windowToken, 0)
    }

    private fun setZoom(pct: Int) { store.zoom = pct; tabs.forEach { it.web?.settings?.textZoom = store.zoom } }

    private fun offerDownload(url: String, ua: String?, cd: String?, mime: String?) {
        if (!url.startsWith("http")) { Toast.makeText(this, R.string.wbm_dl_unsupported, Toast.LENGTH_LONG).show(); return }
        val name = URLUtil.guessFileName(url, cd, mime)
        AlertDialog.Builder(this).setTitle(getString(R.string.wbm_dl_title, name))
            .setMessage(getString(R.string.wbm_dl_text, Uri.parse(url).host ?: ""))
            .setPositiveButton(R.string.wbm_dl_ok) { _, _ ->
                try {
                    val r = DownloadManager.Request(Uri.parse(url)).setMimeType(mime).setTitle(name)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    ua?.let { r.addRequestHeader("User-Agent", it) }
                    CookieManager.getInstance().getCookie(url)?.let { r.addRequestHeader("Cookie", it) }
                    (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
                    store.addDownload(name, url)
                    Toast.makeText(this, getString(R.string.wbm_dl_started, name), Toast.LENGTH_SHORT).show()
                    if (panel == 2 && sidebar.visibility == View.VISIBLE) showPanel(2)
                } catch (e: Exception) { Toast.makeText(this, R.string.wbm_dl_failed, Toast.LENGTH_LONG).show() }
            }.setNegativeButton(R.string.wb_deny, null).show()
    }

    private fun clearData() {
        val labels = arrayOf(getString(R.string.wbm_clr_history), getString(R.string.wbm_clr_cookies), getString(R.string.wbm_clr_cache), getString(R.string.wbm_clr_downloads))
        val on = booleanArrayOf(true, true, true, false)
        AlertDialog.Builder(this).setTitle(R.string.wbm_clear)
            .setMultiChoiceItems(labels, on) { _, i, v -> on[i] = v }
            .setPositiveButton(R.string.wbm_clr_go) { _, _ ->
                if (on[0]) { store.clearHistory(); tabs.forEach { it.web?.clearHistory() } }
                if (on[1]) { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); WebStorage.getInstance().deleteAllData() }
                if (on[2]) tabs.forEach { it.web?.clearCache(true) }
                if (on[3]) store.clearDownloads()
                Toast.makeText(this, R.string.wbm_cleared, Toast.LENGTH_SHORT).show()
                if (sidebar.visibility == View.VISIBLE) showPanel(panel); refreshChrome()
            }.setNegativeButton(R.string.meet_cancel, null).show()
    }

    private fun openExternally() {
        val url = current?.takeIf { !it.home }?.url?.takeIf { it.isNotBlank() } ?: run { Toast.makeText(this, R.string.wbm_ext_none, Toast.LENGTH_SHORT).show(); return }
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE), getString(R.string.wb_external)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { Toast.makeText(this, R.string.meet_no_browser_card, Toast.LENGTH_LONG).show() }
    }

    // ------------------------------------------------------------------ overflow menu

    private fun showMenu(anchor: View) {
        menu?.dismiss()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(kit.dp(6), kit.dp(6), kit.dp(6), kit.dp(6))
            background = kit.shape(kit.look.surface, if (shell == ShellLayout.SHELF) 18 else kit.look.radius.coerceAtLeast(0), if (kit.look.stroke != 0) kit.look.stroke else 0x33FFFFFF)
        }
        val pw = PopupWindow(ScrollView(this).apply { addView(box) }, kit.dp(290), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(0)); elevation = kit.dp(10).toFloat(); isOutsideTouchable = true
            height = (window.decorView.height * 0.85).toInt().coerceAtMost(kit.dp(640))
        }
        menu = pw
        fun row(label: String, hint: String? = null, keepOpen: Boolean = false, act: () -> Unit) {
            val r = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10)); isClickable = true
                foreground = ripple(if (shell == ShellLayout.CLASSIC) 0 else 6)
                setOnClickListener { if (!keepOpen) pw.dismiss(); act() }
            }
            r.addView(TextView(this).apply { text = label; setTextColor(Color.WHITE); textSize = 14.5f }, LinearLayout.LayoutParams(0, -2, 1f))
            if (hint != null) r.addView(TextView(this).apply { text = hint; setTextColor(0xFF9A9AA0.toInt()); textSize = 12.5f })
            box.addView(r)
        }
        fun divider() = box.addView(View(this).apply { setBackgroundColor(0x22FFFFFF) }, LinearLayout.LayoutParams(-1, 1).apply { topMargin = kit.dp(4); bottomMargin = kit.dp(4) })
        row(getString(R.string.wbm_new_tab)) { newTab(null, home = true) }
        row(getString(R.string.wbm_home)) { openHomeTab() }
        row(getString(R.string.wbm_bookmark_page), if (current?.let { !it.home && store.isBookmarked(it.url) } == true) "★" else "☆") { toggleBookmark() }
        divider()
        row(getString(R.string.wbm_find)) { openFind() }
        val zoomRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(12), kit.dp(4), kit.dp(6), kit.dp(4)) }
        zoomRow.addView(TextView(this).apply { text = getString(R.string.wbm_zoom); setTextColor(Color.WHITE); textSize = 14.5f }, LinearLayout.LayoutParams(0, -2, 1f))
        val pct = TextView(this).apply { text = "${store.zoom}%"; setTextColor(0xFFB4B4B9.toInt()); textSize = 13.5f; gravity = Gravity.CENTER; minWidth = kit.dp(48) }
        zoomRow.addView(glyphButton("−", getString(R.string.wbm_zoom_out)) { setZoom(store.zoom - 10); pct.text = "${store.zoom}%" })
        zoomRow.addView(pct)
        zoomRow.addView(glyphButton("+", getString(R.string.wbm_zoom_in)) { setZoom(store.zoom + 10); pct.text = "${store.zoom}%" })
        zoomRow.addView(glyphButton("↺", getString(R.string.wbm_zoom_reset)) { setZoom(100); pct.text = "100%" })
        box.addView(zoomRow)
        row(getString(R.string.wbm_desktop), getString(if (store.desktop) R.string.wbm_on else R.string.wbm_off)) { setDesktop(!store.desktop) }
        row(getString(R.string.wbm_adblock), getString(if (store.blockAds) R.string.wbm_on else R.string.wbm_off)) { store.blockAds = !store.blockAds; if (panel == 3 && sidebar.visibility == View.VISIBLE) showPanel(3) }
        divider()
        row(getString(R.string.wbm_sidebar)) { toggleSidebar() }
        row(getString(R.string.wbm_clear)) { clearData() }
        divider()
        row(getString(R.string.wbm_external_item), getString(R.string.wbm_fallback)) { openExternally() }
        pw.showAsDropDown(anchor, 0, kit.dp(4), Gravity.END)
    }

    // ------------------------------------------------------------------ sidebar

    private fun toggleSidebar() {
        store.sidebar = !store.sidebar
        sidebar.visibility = if (store.sidebar) View.VISIBLE else View.GONE
        if (store.sidebar) showPanel(panel)
    }

    private fun buildSidebar() {
        val icons = listOf("★" to R.string.wbm_p_bookmarks, "⟲" to R.string.wbm_p_history, "⤓" to R.string.wbm_p_downloads, "🧩" to R.string.wbm_p_extensions, "📹" to R.string.wbm_p_meetings)
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(kit.dp(4), kit.dp(6), kit.dp(4), kit.dp(6)) }
        icons.forEachIndexed { i, (g, d) -> head.addView(glyphButton(g, getString(d)) { showPanel(i) }, LinearLayout.LayoutParams(0, -2, 1f)) }
        sidebar.addView(head)
        sidebar.addView(View(this).apply { setBackgroundColor(0x1AFFFFFF) }, LinearLayout.LayoutParams(-1, 1))
        sideBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(kit.dp(6), kit.dp(6), kit.dp(6), kit.dp(6)) }
        sidebar.addView(ScrollView(this).apply { addView(sideBody) }, LinearLayout.LayoutParams(-1, 0, 1f))
        if (store.sidebar) showPanel(0)
    }

    private fun sideTitle(s: String) = TextView(this).apply { text = s.uppercase(); setTextColor(0xFF9A9AA0.toInt()); textSize = 11.5f; setTypeface(typeface, Typeface.BOLD); setPadding(kit.dp(8), kit.dp(8), kit.dp(8), kit.dp(6)) }
    private fun sideEmpty(s: String) = TextView(this).apply { text = s; setTextColor(0xFF77777C.toInt()); textSize = 13f; setPadding(kit.dp(8), kit.dp(8), kit.dp(8), kit.dp(8)) }

    private fun sideRow(title: String, sub: String?, onClick: () -> Unit, onRemove: (() -> Unit)? = null): View {
        val r = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(8), kit.dp(8), kit.dp(4), kit.dp(8)); isClickable = true
            foreground = ripple(if (shell == ShellLayout.CLASSIC) 0 else 6); setOnClickListener { onClick() }
        }
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(TextView(this).apply { text = title; setTextColor(Color.WHITE); textSize = 13.5f; setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END })
        if (!sub.isNullOrEmpty()) words.addView(TextView(this).apply { text = sub; setTextColor(0xFF9A9AA0.toInt()); textSize = 11.5f; setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END })
        r.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        if (onRemove != null) r.addView(TextView(this).apply {
            text = "×"; setTextColor(0xFF9A9AA0.toInt()); textSize = 18f; setPadding(kit.dp(10), 0, kit.dp(10), 0); isClickable = true; setOnClickListener { onRemove() }
            contentDescription = getString(R.string.wbm_remove)
        })
        return r
    }

    private fun showPanel(p: Int) {
        panel = p; sideBody.removeAllViews()
        when (p) {
            0 -> {
                sideBody.addView(sideTitle(getString(R.string.wbm_p_bookmarks)))
                val l = store.bookmarks()
                if (l.isEmpty()) sideBody.addView(sideEmpty(getString(R.string.wbm_none_bookmarks)))
                l.forEach { e -> sideBody.addView(sideRow(e.title, e.url, { openHere(e.url) }, { store.removeBookmark(e.url); refreshChrome(); showPanel(0) })) }
            }
            1 -> {
                sideBody.addView(sideTitle(getString(R.string.wbm_p_history)))
                val l = store.history()
                if (l.isEmpty()) sideBody.addView(sideEmpty(getString(R.string.wbm_none_history)))
                l.forEach { e -> sideBody.addView(sideRow(e.title, e.url, { openHere(e.url) })) }
            }
            2 -> {
                sideBody.addView(sideTitle(getString(R.string.wbm_p_downloads)))
                val l = store.downloads()
                if (l.isEmpty()) sideBody.addView(sideEmpty(getString(R.string.wbm_none_downloads)))
                l.forEach { e -> sideBody.addView(sideRow(e.title, Uri.parse(e.url).host, { Toast.makeText(this, getString(R.string.wbm_dl_where), Toast.LENGTH_SHORT).show() })) }
            }
            3 -> {
                sideBody.addView(sideTitle(getString(R.string.wbm_p_extensions)))
                sideBody.addView(sideRow(getString(R.string.wbm_adblock), getString(if (store.blockAds) R.string.wbm_adblock_on else R.string.wbm_adblock_off, blocked),
                    { store.blockAds = !store.blockAds; showPanel(3) }))
                sideBody.addView(sideTitle(getString(R.string.wbm_userscripts)))
                val sc = store.scripts()
                if (sc.isEmpty()) sideBody.addView(sideEmpty(getString(R.string.wbm_none_scripts)))
                sc.forEachIndexed { i, s ->
                    sideBody.addView(sideRow((if (s.on) "● " else "○ ") + s.name, s.match, { store.setScript(i, !s.on); showPanel(3) }, { store.removeScript(i); showPanel(3) }))
                }
                sideBody.addView(kit.button(getString(R.string.wbm_add_script)) { addScriptDialog() })
                sideBody.addView(sideEmpty(getString(R.string.wbm_ext_note)))
            }
            else -> {
                sideBody.addView(sideTitle(getString(R.string.wbm_p_meetings)))
                sideBody.addView(sideRow(getString(R.string.wbm_open_home), getString(R.string.wbm_open_home_sub), { openHomeTab() }))
                listOf("Google Meet" to "https://meet.google.com/new", "Microsoft Teams" to "https://teams.microsoft.com", "Zoom" to "https://app.zoom.us/wc",
                    "Discord" to "https://discord.com/app", "Webex" to "https://web.webex.com", "Zoho Meeting" to "https://meeting.zoho.in", "Jitsi Meet" to "https://meet.jit.si")
                    .forEach { (n, u) -> sideBody.addView(sideRow(n, Uri.parse(u).host, { newTab(u) })) }
            }
        }
    }

    private fun openHere(url: String) { val t = current; if (t == null || t.home) newTab(url) else loadIn(t, url) }

    private fun addScriptDialog() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(kit.dp(20), kit.dp(8), kit.dp(20), 0) }
        val name = kit.input(getString(R.string.wbm_script_name)).apply { inputType = android.text.InputType.TYPE_CLASS_TEXT }
        val match = kit.input(getString(R.string.wbm_script_match)).apply { setText("*") }
        val code = kit.input(getString(R.string.wbm_script_code)).apply { setSingleLine(false); minLines = 5; gravity = Gravity.TOP; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
        col.addView(name); col.addView(match, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(8) }); col.addView(code, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.dp(8) })
        AlertDialog.Builder(this).setTitle(R.string.wbm_add_script).setView(col)
            .setPositiveButton(R.string.wbm_save) { _, _ -> if (code.text.isNotBlank()) { store.addScript(name.text.toString(), match.text.toString(), code.text.toString()); showPanel(3) } }
            .setNegativeButton(R.string.meet_cancel, null).show()
    }

    // ------------------------------------------------------------------ camera and microphone: ask first, then Android if needed

    private var pendingPermission: PermissionRequest? = null
    private val mediaGranted = HashMap<String, Int>()
    private val mediaDeniedAt = HashMap<String, Long>()

    private fun askMedia(request: PermissionRequest) {
        val wantsCam = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
        val wantsMic = PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources
        if (!wantsCam && !wantsMic) { request.deny(); return }
        val origin = request.origin.toString()
        val mask = (if (wantsCam) 1 else 0) or (if (wantsMic) 2 else 0)
        // Meeting pages ask for camera+mic, then microphone, then camera. One answer covers the lot, for this visit.
        if ((mediaGranted[origin] ?: 0) and mask == mask && haveAndroidAv(wantsCam, wantsMic)) { grantMedia(request, wantsCam, wantsMic); return }
        if (System.currentTimeMillis() - (mediaDeniedAt[origin] ?: 0L) < 20_000) { request.deny(); return }
        val what = listOfNotNull(if (wantsCam) getString(R.string.wb_perm_camera) else null, if (wantsMic) getString(R.string.wb_perm_mic) else null)
            .joinToString(getString(R.string.wb_perm_and))
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.wb_perm_title, request.origin.host ?: "", what))
            .setPositiveButton(R.string.wb_allow) { _, _ ->
                mediaGranted[origin] = (mediaGranted[origin] ?: 0) or mask
                val need = ArrayList<String>()
                if (wantsCam && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.CAMERA
                if (wantsMic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.RECORD_AUDIO
                if (need.isEmpty()) grantMedia(request, wantsCam, wantsMic)
                else { pendingPermission = request; requestPermissions(need.toTypedArray(), 77) }
            }
            .setNegativeButton(R.string.wb_deny) { _, _ -> mediaDeniedAt[origin] = System.currentTimeMillis(); request.deny() }
            .setOnCancelListener { mediaDeniedAt[origin] = System.currentTimeMillis(); request.deny() }
            .show()
    }

    private fun haveAndroidAv(cam: Boolean, mic: Boolean) =
        (!cam || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) &&
            (!mic || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)

    private fun grantMedia(r: PermissionRequest, cam: Boolean, mic: Boolean) {
        val list = ArrayList<String>()
        if (cam) list += PermissionRequest.RESOURCE_VIDEO_CAPTURE
        if (mic) list += PermissionRequest.RESOURCE_AUDIO_CAPTURE
        try { r.grant(list.toTypedArray()) } catch (_: Exception) {}
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code != 77) return
        val r = pendingPermission ?: return
        pendingPermission = null
        val cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val wantsCam = PermissionRequest.RESOURCE_VIDEO_CAPTURE in r.resources
        val wantsMic = PermissionRequest.RESOURCE_AUDIO_CAPTURE in r.resources
        if ((wantsCam && !cam) && (wantsMic && !mic) || (!wantsMic && wantsCam && !cam) || (!wantsCam && wantsMic && !mic)) r.deny()
        else grantMedia(r, wantsCam && cam, wantsMic && mic)
        if (current?.home == true) home.refresh()
    }

    override fun onResume() {
        super.onResume()
        // The layout (macOS, Windows 11, Windows 10, ChromeOS) can be changed in Settings while this is open: redraw in the new one.
        if (::kit.isInitialized && ShellLayout.from(androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)) != kit.shell) relayout()
        else if (current?.home == true) home.refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::kit.isInitialized && ShellLayout.from(androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)) != kit.shell) relayout()
    }

    /** Draws the chrome again for the layout now in use. The tabs and their pages are kept as they are. */
    private fun relayout() {
        val keep = current
        closeFind(); menu?.dismiss()
        content.removeAllViews()
        kit = PageKit(this)
        home.destroy(); home = BrowserHome(this, kit) { openFromHome(it) }
        buildChrome()
        current = null
        if (keep != null && tabs.contains(keep)) selectTab(keep) else tabs.firstOrNull()?.let { selectTab(it) }
        if (sharing) shareBanner.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------------ screen sharing (opt-in): the helper streams the screen, the page decodes it

    @Volatile private var sharing = false
    private var shareHandle: AdbShell.StreamHandle? = null
    private var shareWeb: WebView? = null
    private val pending = ByteArrayOutputStream()
    private val flush = object : Runnable {
        override fun run() {
            val bytes = synchronized(pending) { pending.toByteArray().also { pending.reset() } }
            val w = shareWeb
            if (bytes.isNotEmpty() && sharing && w != null) w.evaluateJavascript("window.__mdxPush&&window.__mdxPush('" + Base64.encodeToString(bytes, Base64.NO_WRAP) + "')", null)
            if (sharing) ui.postDelayed(this, 40)
        }
    }

    private inner class ShareBridge(private val owner: WebView) {
        @JavascriptInterface fun request(host: String) {
            Log.i("MackDex/Share", "page asked to share the screen (host $host)")
            runOnUiThread {
                if (sharing) { if (shareWeb === owner) answer(owner, true) else answer(owner, false); return@runOnUiThread }
                if (!AdbShell.isAvailable()) {
                    Toast.makeText(this@WorkBrowserActivity, R.string.wb_share_needs_helper, Toast.LENGTH_LONG).show(); answer(owner, false); return@runOnUiThread
                }
val shownAt = android.os.SystemClock.uptimeMillis()
                val d = AlertDialog.Builder(this@WorkBrowserActivity)
                    .setTitle(R.string.wb_share_title)
                    .setMessage(getString(R.string.wb_share_text, host))
                    .setPositiveButton(R.string.wb_share_start, null)   // wired below, so a stray tap or key cannot accept it
                    .setNegativeButton(R.string.wb_deny) { _, _ -> Log.i("MackDex/Share", "user declined"); answer(owner, false) }
                    .setOnCancelListener { Log.i("MackDex/Share", "dialog dismissed"); answer(owner, false) }
                    .create()
                d.setOnShowListener {
                    d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()   // Enter or a ghost key press means "Not now"
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        // A tap in the first moments after the dialog appears is not a decision.
                        if (android.os.SystemClock.uptimeMillis() - shownAt < 700) return@setOnClickListener
                        Log.i("MackDex/Share", "user agreed"); shareWeb = owner; d.dismiss(); answer(owner, true)
                    }
                }
                d.show()
            }
        }
        @JavascriptInterface fun begin() { Log.i("MackDex/Share", "page began capture; allowed=${shareWeb === owner}"); runOnUiThread { if (shareWeb === owner) startShare() } }
        @JavascriptInterface fun stop() { runOnUiThread { if (shareWeb === owner) stopShare(tellPage = false) } }
        @JavascriptInterface fun stats(frames: Int) { Log.d("MackDex/Share", "frames decoded in the page: $frames") }
    }

    private fun answer(w: WebView, ok: Boolean) { w.evaluateJavascript("window.__mdxAnswer&&window.__mdxAnswer($ok)", null) }

    private fun startShare() {
        if (sharing) return
        sharing = true; shareBanner.visibility = View.VISIBLE
        val handle = AdbShell.StreamHandle(); shareHandle = handle
        Thread {
            // screenrecord stops after its time limit; start it again until the user stops sharing.
            while (sharing && !handle.cancelled) {
                try {
                    AdbShell.runStream("screenrecord --output-format=h264 --size 1280x800 --bit-rate 3000000 --time-limit 170 -", handle) { buf, len ->
                        synchronized(pending) { pending.write(buf, 0, len) }
                    }
                } catch (e: Exception) { Log.w("MackDex/Share", "capture ended: $e"); break }
            }
        }.apply { isDaemon = true; name = "mdx-share" }.start()
        ui.postDelayed(flush, 40)
    }

    private fun stopShare(tellPage: Boolean) {
        if (!sharing) return
        sharing = false
        shareHandle?.cancel(); shareHandle = null
        ui.removeCallbacks(flush); synchronized(pending) { pending.reset() }
        shareBanner.visibility = View.GONE
        val w = shareWeb; shareWeb = null
        if (tellPage && w != null) w.evaluateJavascript("window.__mdxStop&&window.__mdxStop()", null)
    }

    override fun onDestroy() {
        stopShare(tellPage = false)
        menu?.dismiss()
        tabs.toList().forEach { t -> t.web?.let { destroyWeb(it) }; t.web = null }
        tabs.clear()
        if (::home.isInitialized) home.destroy()
        super.onDestroy()
    }

    companion object {
        private const val MAX_TABS = 12
        fun desktopOn(c: Context) = BrowserStore(c).desktop

        /** Fills in navigator.mediaDevices.getDisplayMedia, which WebView lacks. Asks the app (and so the user) first. */
                private const val SHIM = """(function(){
if(window.__mdxShim)return;window.__mdxShim=1;
var md=navigator.mediaDevices;if(!md||md.getDisplayMedia||!window.VideoDecoder)return;
var last=0,pend=null,dec=null,cv=null,cx=null,buf=new Uint8Array(0),sps=null,pps=null,ts=0,frames=0,cfg=false,seenKey=false,active=false,timer=0,track=null,osStop=null,strm=null;
function cat(a,b){var c=new Uint8Array(a.length+b.length);c.set(a);c.set(b,a.length);return c}
function hex(n){return ('0'+n.toString(16)).slice(-2)}
function stopAll(){if(!active)return;active=false;clearInterval(timer);try{MdxShare.stop()}catch(e){}
 try{dec&&dec.close()}catch(e){}dec=null;cfg=false;seenKey=false;buf=new Uint8Array(0);sps=pps=null;window.__mdxPush=function(){};
 try{osStop&&osStop()}catch(e){}try{track&&track.dispatchEvent(new Event('ended'))}catch(e){}try{strm&&strm.dispatchEvent(new Event('inactive'))}catch(e){}}
window.__mdxStop=stopAll;
function handle(n){var t=n[0]&31,sc=new Uint8Array([0,0,0,1]);
 if(t==7){sps=n;if(!cfg&&dec){dec.configure({codec:'avc1.'+hex(n[1])+hex(n[2])+hex(n[3]),optimizeForLatency:true});cfg=true}return}
 if(t==8){pps=n;return}
 if(!cfg||(t!=5&&t!=1))return;
 if(t==5)seenKey=true;if(!seenKey)return;
 var d=cat(sc,n);if(t==5&&sps&&pps)d=cat(cat(cat(sc,sps),cat(sc,pps)),d);
 try{dec.decode(new EncodedVideoChunk({type:t==5?'key':'delta',timestamp:ts,data:d}));ts+=33333}catch(e){}}
function split(){var n=buf.length,start=-1,i;
 for(i=0;i+3<n;i++){if(buf[i]==0&&buf[i+1]==0&&(buf[i+2]==1||(buf[i+2]==0&&buf[i+3]==1))){var sl=buf[i+2]==1?3:4;if(start>=0)handle(buf.subarray(start,i));start=i+sl;i+=sl-1}}
 buf=start>=0?cat(new Uint8Array([0,0,1]),buf.slice(start)):buf.slice(Math.max(0,n-3))}
function begin(p){cv=document.createElement('canvas');cv.width=1280;cv.height=800;cx=cv.getContext('2d');cx.fillStyle='#000';cx.fillRect(0,0,1280,800);
 dec=new VideoDecoder({output:function(f){var now=performance.now();if(now-last<66){f.close();return}last=now;if(cv.width!=f.displayWidth||cv.height!=f.displayHeight){cv.width=f.displayWidth;cv.height=f.displayHeight}cx.drawImage(f,0,0);f.close();frames++},error:function(){stopAll()}});
 window.__mdxPush=function(b64){var s=atob(b64),u=new Uint8Array(s.length);for(var i=0;i<s.length;i++)u[i]=s.charCodeAt(i);buf=cat(buf,u);split()};
 active=true;MdxShare.begin();timer=setInterval(function(){MdxShare.stats(frames)},5000);
 var st=cv.captureStream();strm=st;track=st.getVideoTracks()[0];osStop=track.stop.bind(track);track.stop=function(){stopAll()};p.res(st)}
md.getDisplayMedia=function(){return new Promise(function(res,rej){pend={res:res,rej:rej};MdxShare.request(location.host)})};
window.__mdxAnswer=function(ok){var p=pend;pend=null;if(!p)return;if(!ok){p.rej(new DOMException('Permission denied','NotAllowedError'));return}begin(p)};
})();"""
    }
}
