package io.github.mackdex.activities

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import io.github.mackdex.R
import io.github.mackdex.desktop.PageKit
import io.github.mackdex.privileged.AdbShell
import java.io.ByteArrayOutputStream

/**
 * Work Mode Browser: a small browser on Android's own System WebView, for meetings. Address bar, back, forward, reload,
 * a Desktop site switch the user controls, camera and microphone only after the user says yes, and a way to open the page
 * in another browser. Nothing is bundled: the engine is the WebView the system already has.
 *
 * Screen sharing is an opt-in extra: WebView has no getDisplayMedia, so when a page asks for it and the user agrees,
 * the MackDex helper streams the screen (H.264, through `screenrecord`) into the page, where it is decoded and offered to
 * the page as the shared screen. Never silent: the user is asked each time and a banner with Stop stays on screen.
 */
class WorkBrowserActivity : AppCompatActivity() {
    private lateinit var kit: PageKit
    private lateinit var web: WebView
    private lateinit var address: EditText
    private lateinit var progress: ProgressBar
    private lateinit var desktopBtn: TextView
    private lateinit var shareBanner: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private var pendingPermission: PermissionRequest? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        title = getString(R.string.wb_name)
        supportActionBar?.hide()
        kit = PageKit(this)
        try { web = WebView(this) } catch (e: Exception) {
            Toast.makeText(this, R.string.wb_no_webview, Toast.LENGTH_LONG).show(); finish(); return
        }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(kit.look.bg); setPadding(0, kit.dp(34), 0, 0) }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(kit.dp(8), kit.dp(6), kit.dp(8), kit.dp(6))
            setBackgroundColor(kit.look.surface)
        }
        fun tool(glyph: String, desc: String, on: () -> Unit) = TextView(this).apply {
            text = glyph; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            contentDescription = desc; minWidth = kit.dp(40); minHeight = kit.dp(40)
            background = kit.shape(0x00000000, kit.look.control.coerceAtLeast(6)); isClickable = true
            foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), null, android.graphics.drawable.ColorDrawable(Color.WHITE))
            setOnClickListener { on() }
        }
        bar.addView(tool("‹", getString(R.string.wb_back)) { if (web.canGoBack()) web.goBack() })
        bar.addView(tool("›", getString(R.string.wb_forward)) { if (web.canGoForward()) web.goForward() })
        bar.addView(tool("⟳", getString(R.string.wb_reload)) { web.reload() })
        address = kit.input(getString(R.string.wb_address_hint)).apply {
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI or android.text.InputType.TYPE_CLASS_TEXT
            setOnEditorActionListener { _, _, _ -> go(text.toString()); true }
        }
        bar.addView(address, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = kit.dp(6); marginEnd = kit.dp(6) })
        desktopBtn = TextView(this).apply {
            textSize = 12.5f; gravity = Gravity.CENTER; setPadding(kit.dp(10), kit.dp(8), kit.dp(10), kit.dp(8))
            isClickable = true; setOnClickListener { setDesktop(!desktopOn(this@WorkBrowserActivity)) }
        }
        bar.addView(desktopBtn)
        bar.addView(tool("⇱", getString(R.string.wb_external)) { openExternally() })
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(kit.accent)
        }
        root.addView(progress, LinearLayout.LayoutParams(-1, kit.dp(3)))

        shareBanner = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
            setBackgroundColor(0xFFB3261E.toInt()); setPadding(kit.dp(12), kit.dp(6), kit.dp(12), kit.dp(6))
            addView(TextView(this@WorkBrowserActivity).apply { text = getString(R.string.wb_sharing); setTextColor(Color.WHITE); textSize = 13.5f },
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@WorkBrowserActivity).apply {
                text = getString(R.string.wb_share_stop); setTextColor(Color.WHITE); textSize = 13.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(kit.dp(10), kit.dp(6), kit.dp(10), kit.dp(6))
                isClickable = true; setOnClickListener { stopShare(tellPage = true) }
            })
        }
        root.addView(shareBanner, LinearLayout.LayoutParams(-1, -2))

        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        configure()
        updateDesktopLabel()
        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else go(intent?.data?.toString() ?: "https://meet.google.com")
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure() {
        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            builtInZoomControls = true; displayZoomControls = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false; allowContentAccess = false
        }
        applyUserAgent()
        web.addJavascriptInterface(ShareBridge(), "MdxShare")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val s = r.url.scheme
                if (s == "http" || s == "https" || s == "about") return false
                // Other schemes (an app's own link, intent:, mailto:) are not followed from inside a meeting page.
                return true
            }
            override fun onPageStarted(v: WebView, url: String, f: android.graphics.Bitmap?) {
                if (!address.hasFocus()) address.setText(url)
                v.evaluateJavascript(SHIM, null)
            }
            override fun onPageFinished(v: WebView, url: String) { v.evaluateJavascript(SHIM, null) }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) {
                progress.progress = p; progress.visibility = if (p in 1..99) View.VISIBLE else View.GONE
            }
            override fun onReceivedTitle(v: WebView, t: String?) { if (!t.isNullOrBlank()) title = t }
            override fun onPermissionRequest(request: PermissionRequest) { runOnUiThread { askMedia(request) } }
            override fun onPermissionRequestCanceled(request: PermissionRequest) { if (pendingPermission === request) pendingPermission = null }
        }
    }

    // ---- address and navigation

    private fun go(raw: String) {
        val t = raw.trim()
        if (t.isEmpty()) return
        val url = when {
            t.contains("://") -> t
            !t.contains(' ') && t.contains('.') -> "https://$t"
            else -> "https://duckduckgo.com/?q=" + Uri.encode(t)
        }
        val u = Uri.parse(url)
        if (u.scheme != "http" && u.scheme != "https") { Toast.makeText(this, R.string.meet_bad_link, Toast.LENGTH_SHORT).show(); return }
        address.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(address.windowToken, 0)
        web.loadUrl(url)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.toString()?.let { go(it) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (web.canGoBack()) web.goBack() else super.onBackPressed() }

    private fun openExternally() {
        val url = web.url ?: return
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE), getString(R.string.wb_external))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { Toast.makeText(this, R.string.meet_no_browser_card, Toast.LENGTH_LONG).show() }
    }

    // ---- desktop site: the user's switch, labelled; the page sees an ordinary desktop browser string when it is on

    private fun applyUserAgent() {
        val phone = WebSettings.getDefaultUserAgent(this)
        if (desktopOn(this)) {
            val chrome = Regex("Chrome/[\\d.]+").find(phone)?.value ?: "Chrome/120.0.0.0"
            web.settings.userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
            web.settings.useWideViewPort = true; web.settings.loadWithOverviewMode = true
        } else {
            web.settings.userAgentString = phone
        }
    }

    private fun setDesktop(on: Boolean) {
        getSharedPreferences("wb", MODE_PRIVATE).edit().putBoolean("desktop", on).apply()
        applyUserAgent(); updateDesktopLabel(); web.reload()
    }

    private fun updateDesktopLabel() {
        val on = desktopOn(this)
        desktopBtn.text = getString(if (on) R.string.wb_desktop_on else R.string.wb_desktop_off)
        desktopBtn.setTextColor(if (on) kit.look.onAccent else kit.accent)
        desktopBtn.background = kit.shape(if (on) kit.accent else 0x00000000, kit.look.control.coerceAtLeast(6), if (on) 0 else kit.accent)
    }

    // ---- camera and microphone: ask the user first, then Android if it has not been allowed yet

    private fun askMedia(request: PermissionRequest) {
        val wantsCam = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
        val wantsMic = PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources
        if (!wantsCam && !wantsMic) { request.deny(); return }
        val what = listOfNotNull(if (wantsCam) getString(R.string.wb_perm_camera) else null, if (wantsMic) getString(R.string.wb_perm_mic) else null)
            .joinToString(getString(R.string.wb_perm_and))
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.wb_perm_title, request.origin.host ?: "", what))
            .setPositiveButton(R.string.wb_allow) { _, _ ->
                val need = ArrayList<String>()
                if (wantsCam && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.CAMERA
                if (wantsMic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.RECORD_AUDIO
                if (need.isEmpty()) grantMedia(request, wantsCam, wantsMic)
                else { pendingPermission = request; requestPermissions(need.toTypedArray(), 77) }
            }
            .setNegativeButton(R.string.wb_deny) { _, _ -> request.deny() }
            .setOnCancelListener { request.deny() }
            .show()
    }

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
    }

    // ---- screen sharing (opt-in): the helper streams the screen, the page decodes it

    @Volatile private var sharing = false
    private var shareHandle: AdbShell.StreamHandle? = null
    private val pending = ByteArrayOutputStream()
    private val flush = object : Runnable {
        override fun run() {
            val bytes = synchronized(pending) { pending.toByteArray().also { pending.reset() } }
            if (bytes.isNotEmpty() && sharing) web.evaluateJavascript("window.__mdxPush&&window.__mdxPush('" + Base64.encodeToString(bytes, Base64.NO_WRAP) + "')", null)
            if (sharing) ui.postDelayed(this, 40)
        }
    }

    private inner class ShareBridge {
        @JavascriptInterface fun request(host: String) {
            runOnUiThread {
                if (sharing) { answer(true); return@runOnUiThread }
                if (!AdbShell.isAvailable()) {
                    Toast.makeText(this@WorkBrowserActivity, R.string.wb_share_needs_helper, Toast.LENGTH_LONG).show(); answer(false); return@runOnUiThread
                }
                AlertDialog.Builder(this@WorkBrowserActivity)
                    .setTitle(R.string.wb_share_title)
                    .setMessage(getString(R.string.wb_share_text, host))
                    .setPositiveButton(R.string.wb_share_start) { _, _ -> answer(true) }
                    .setNegativeButton(R.string.wb_deny) { _, _ -> answer(false) }
                    .setOnCancelListener { answer(false) }
                    .show()
            }
        }
        @JavascriptInterface fun begin() { runOnUiThread { startShare() } }
        @JavascriptInterface fun stop() { runOnUiThread { stopShare(tellPage = false) } }
        @JavascriptInterface fun stats(frames: Int) { Log.d("MackDex/Share", "frames decoded in the page: $frames") }
    }

    private fun answer(ok: Boolean) { web.evaluateJavascript("window.__mdxAnswer&&window.__mdxAnswer($ok)", null) }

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
        if (tellPage && ::web.isInitialized) web.evaluateJavascript("window.__mdxStop&&window.__mdxStop()", null)
    }

    override fun onDestroy() {
        stopShare(tellPage = false)
        if (::web.isInitialized) {
            web.stopLoading(); web.webChromeClient = null; web.removeJavascriptInterface("MdxShare")
            (web.parent as? android.view.ViewGroup)?.removeView(web); web.destroy()
        }
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); if (::web.isInitialized) web.saveState(outState) }

    companion object {
        fun desktopOn(c: Context) = c.getSharedPreferences("wb", Context.MODE_PRIVATE).getBoolean("desktop", true)

        /** Fills in navigator.mediaDevices.getDisplayMedia, which WebView lacks. Asks the app (and so the user) first. */
        private const val SHIM = """(function(){
if(window.__mdxShim)return;window.__mdxShim=1;
var md=navigator.mediaDevices;if(!md||md.getDisplayMedia||!window.VideoDecoder)return;
var last=0,pend=null,dec=null,cv=null,cx=null,buf=new Uint8Array(0),sps=null,pps=null,ts=0,frames=0,cfg=false,seenKey=false,active=false,timer=0,track=null;
function cat(a,b){var c=new Uint8Array(a.length+b.length);c.set(a);c.set(b,a.length);return c}
function hex(n){return ('0'+n.toString(16)).slice(-2)}
function stopAll(){if(!active)return;active=false;clearInterval(timer);try{MdxShare.stop()}catch(e){}
 try{dec&&dec.close()}catch(e){}dec=null;cfg=false;seenKey=false;buf=new Uint8Array(0);sps=pps=null;window.__mdxPush=function(){};
 try{track&&track.dispatchEvent(new Event('ended'))}catch(e){}}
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
 var st=cv.captureStream();track=st.getVideoTracks()[0];var os=track.stop.bind(track);track.stop=function(){os();stopAll()};p.res(st)}
md.getDisplayMedia=function(){return new Promise(function(res,rej){pend={res:res,rej:rej};MdxShare.request(location.host)})};
window.__mdxAnswer=function(ok){var p=pend;pend=null;if(!p)return;if(!ok){p.rej(new DOMException('Permission denied','NotAllowedError'));return}begin(p)};
})();"""
    }
}
