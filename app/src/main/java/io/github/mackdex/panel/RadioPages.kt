package io.github.mackdex.panel

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.github.mackdex.R
import io.github.mackdex.desktop.WinStyle
import io.github.mackdex.engine.Engine
import io.github.mackdex.privileged.AdbShell
import io.github.mackdex.privileged.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Wi-Fi and Bluetooth pages of the control panel: switch the radio, look for networks or devices,
 * connect, pair and forget, without leaving the panel. The page follows the radio's state: with the
 * radio off it only offers the switch.
 */
class RadioPages(
    private val context: Context,
    panelScope: CoroutineScope,
    private val windows: Boolean,
    private val style: WinStyle,
    private val host: Host
) {
    /**
     * The page's own scope, a child of the panel's: closing the page (Back) ends its refresh
     * loops, where before they ran on until the whole panel was closed, one more set per visit.
     */
    private val scope = CoroutineScope(panelScope.coroutineContext + kotlinx.coroutines.SupervisorJob(panelScope.coroutineContext[kotlinx.coroutines.Job]))

    interface Host {
        fun back()
        fun openSystemSettings(action: String)
        /** The panel window is normally not focusable; typing a password needs it to be. */
        fun setTyping(on: Boolean)
    }

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    // ---- shared building blocks -------------------------------------------------------------

    private class Page(val root: LinearLayout, val list: LinearLayout, val status: TextView, val switch: Switch, val scan: ProgressBar)

    private fun text(size: Float, bold: Boolean = false, color: Int = Color.WHITE) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun page(title: String, settingsAction: String): Page {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(4))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(6))
        }
        val back = ImageView(context).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(Color.WHITE)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setBackgroundResource(if (windows) style.card else R.drawable.cc_round)
            setOnClickListener { host.back() }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(32), dp(32)))
        header.addView(text(16f, true).apply { this.text = title; setPadding(dp(10), 0, 0, 0) },
            LinearLayout.LayoutParams(0, -2, 1f))
        val scan = ProgressBar(context).apply { isIndeterminate = true; visibility = View.INVISIBLE }
        header.addView(scan, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
        val switch = Switch(context)
        header.addView(switch)
        root.addView(header)

        val status = text(12f, color = 0xB3FFFFFF.toInt()).apply { setPadding(dp(8), 0, dp(8), dp(6)); visibility = View.GONE }
        root.addView(status)
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val maxHeight = dp(300)
        val scroll = object : ScrollView(context) {
            // As tall as the list, up to a limit.
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
        }.apply { addView(list); isVerticalScrollBarEnabled = false }
        root.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        val more = text(12.5f, true, if (windows) style.accent else 0xFF4DA3FF.toInt()).apply {
            this.text = context.getString(R.string.radio_more_settings)
            setPadding(dp(10), dp(10), dp(10), dp(8))
            setOnClickListener { host.openSystemSettings(settingsAction) }
        }
        root.addView(more)
        return Page(root, list, status, switch, scan)
    }

    private fun row(icon: Int, name: String, sub: String?, alpha: Float = 1f, trailing: View? = null, onClick: (() -> Unit)? = null,
                    onLong: (() -> Unit)? = null): View {
        val r = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(if (windows) style.card else R.drawable.cc_tile)
            setPadding(dp(12), dp(8), dp(10), dp(8))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.setMargins(dp(2), dp(2), dp(2), dp(2))
            layoutParams = lp
            if (onClick != null) setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }
        r.addView(ImageView(context).apply { setImageResource(icon); setColorFilter(Color.WHITE); this.alpha = alpha },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(13.5f, true).apply { text = name; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (sub != null) col.addView(text(11.5f, color = 0xB3FFFFFF.toInt()).apply { text = sub; isSingleLine = true })
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) r.addView(trailing)
        return r
    }

    private fun label(s: String) = text(11.5f, true, 0x99FFFFFF.toInt()).apply {
        text = s.uppercase(); setPadding(dp(8), dp(8), dp(8), dp(2))
    }

    private fun chip(s: String) = text(11.5f, true, if (windows) style.accent else 0xFF4DA3FF.toInt()).apply { text = s }

    // ---- Bluetooth --------------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    fun bluetooth(): View {
        val p = page(context.getString(R.string.toggle_bluetooth), Settings.ACTION_BLUETOOTH_SETTINGS)
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val found = LinkedHashMap<String, Pair<BluetoothDevice, Int>>()
        val busy = HashSet<String>()           // devices being paired or connected
        var scanning = false
        var failure: String? = null
        var redraw: () -> Unit = {}

        fun on() = Settings.Global.getInt(context.contentResolver, Settings.Global.BLUETOOTH_ON, 0) == 1
        fun permitted() = context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        fun connected(d: BluetoothDevice) = try { d.javaClass.getMethod("isConnected").invoke(d) as Boolean } catch (e: Throwable) { false }
        fun nameOf(d: BluetoothDevice) = try { d.alias ?: d.name ?: d.address } catch (e: SecurityException) { d.address }

        fun startScan() {
            if (adapter == null || !on() || !permitted()) return
            try { if (!adapter.isDiscovering) adapter.startDiscovery() } catch (e: SecurityException) { Log.w(TAG, "Scan not allowed", e) }
        }

        fun deviceIcon(d: BluetoothDevice): Int = R.drawable.ic_bluetooth

        redraw = redraw@{
            p.list.removeAllViews()
            p.scan.visibility = if (scanning) View.VISIBLE else View.INVISIBLE
            val isOn = on()
            p.switch.setOnCheckedChangeListener(null)
            p.switch.isChecked = isOn
            p.switch.setOnCheckedChangeListener { _, wanted -> scope.launch { setBluetooth(wanted) } }
            if (!isOn) {
                p.status.visibility = View.VISIBLE
                p.status.text = context.getString(R.string.radio_bluetooth_off)
                return@redraw
            }
            if (!permitted()) {
                p.status.visibility = View.VISIBLE
                p.status.text = context.getString(R.string.radio_bluetooth_permission)
                return@redraw
            }
            p.status.visibility = if (failure != null) View.VISIBLE else View.GONE
            p.status.text = failure.orEmpty()
            val bonded = adapter?.bondedDevices.orEmpty().sortedByDescending { connected(it) }
            if (bonded.isNotEmpty()) p.list.addView(label(context.getString(R.string.radio_my_devices)))
            for (d in bonded) {
                val isConnected = connected(d)
                val working = d.address in busy
                p.list.addView(row(deviceIcon(d), nameOf(d),
                    when { working -> context.getString(R.string.radio_working); isConnected -> context.getString(R.string.radio_connected); else -> context.getString(R.string.radio_paired) },
                    trailing = if (working) ProgressBar(context).apply { isIndeterminate = true; layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)) }
                    else chip(context.getString(if (isConnected) R.string.radio_disconnect else R.string.radio_connect)),
                    onClick = {
                        if (d.address !in busy) {
                            busy += d.address; failure = null; redraw()
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { Engine.bluetoothConnect(d.address, !isConnected) }
                                if (!ok) failure = context.getString(R.string.radio_connect_failed, nameOf(d))
                                delay(1_200)
                                busy -= d.address; redraw()
                            }
                        }
                    },
                    onLong = {
                        try { d.javaClass.getMethod("removeBond").invoke(d) } catch (e: Throwable) { Log.w(TAG, "Could not forget", e) }
                        redraw()
                    }))
            }
            val nearby = found.values.map { it.first }.filter { it.bondState != BluetoothDevice.BOND_BONDED }
                .sortedByDescending { found[it.address]?.second ?: -200 }
            p.list.addView(label(context.getString(R.string.radio_nearby)))
            if (nearby.isEmpty()) p.list.addView(text(12f, color = 0x99FFFFFF.toInt()).apply {
                text = context.getString(if (scanning) R.string.radio_searching else R.string.radio_nothing_found); setPadding(dp(10), dp(6), dp(10), dp(6))
            })
            for (d in nearby) {
                val working = d.bondState == BluetoothDevice.BOND_BONDING
                p.list.addView(row(deviceIcon(d), nameOf(d), if (working) context.getString(R.string.radio_pairing) else null,
                    trailing = if (working) ProgressBar(context).apply { isIndeterminate = true; layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)) }
                    else chip(context.getString(R.string.radio_pair)),
                    onClick = {
                        failure = null
                        try { adapter?.cancelDiscovery(); d.createBond() } catch (e: SecurityException) { Log.w(TAG, "Pairing not allowed", e) }
                        redraw()
                    }))
            }
            p.list.addView(text(12.5f, true, if (windows) style.accent else 0xFF4DA3FF.toInt()).apply {
                text = context.getString(R.string.radio_search_again); setPadding(dp(10), dp(10), dp(10), dp(6))
                setOnClickListener { found.clear(); startScan(); redraw() }
            })
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                        val rssi = i.getShortExtra(BluetoothDevice.EXTRA_RSSI, -100).toInt()
                        // Skip unnamed devices: they are mostly beacons and cannot be told apart.
                        val named = try { d.alias ?: d.name } catch (e: SecurityException) { null }
                        if (named != null) found[d.address] = d to rssi
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_STARTED -> scanning = true
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> scanning = false
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        if (on()) startScan() else { found.clear(); scanning = false }
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        val st = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
                        if (st == BluetoothDevice.BOND_NONE && i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1) == BluetoothDevice.BOND_BONDING)
                            failure = context.getString(R.string.radio_pair_failed)
                        if (st == BluetoothDevice.BOND_BONDED) failure = null
                    }
                }
                redraw()
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND); addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED); addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED); addAction("android.bluetooth.device.action.ACL_CONNECTED")
            addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        closers += { try { context.unregisterReceiver(receiver); adapter?.cancelDiscovery() } catch (e: Exception) { } }
        scope.launch {
            // Connection state changes without a broadcast we listen for (for example a headset
            // going out of range), so look again now and then.
            while (isActive) { redraw(); delay(3_000) }
        }
        startScan()
        redraw()
        return p.root
    }

    private suspend fun setBluetooth(on: Boolean) {
        withContext(Dispatchers.IO) { Engine.setBluetooth(on) }
    }

    // ---- Wi-Fi ------------------------------------------------------------------------------

    private class Network(val ssid: String, val rssi: Int, val flags: String) {
        val secured get() = flags.contains("WPA") || flags.contains("WEP") || flags.contains("SAE") || flags.contains("PSK")
        val security: String get() = when {
            flags.contains("SAE") && !flags.contains("PSK") -> "wpa3"
            flags.contains("WPA") || flags.contains("PSK") || flags.contains("SAE") -> "wpa2"
            flags.contains("WEP") -> "wep"
            flags.contains("OWE") -> "owe"
            else -> "open"
        }
        val level get() = when { rssi >= -55 -> 3; rssi >= -67 -> 2; rssi >= -80 -> 1; else -> 0 }
    }

    private val scanLine = Regex("""^\s*([0-9a-fA-F:]{17})\s+(\d+)\s+(-?\d+)\S*\s+\S+\s+(.*?)\s+((?:\[[^\]]*\])*)\s*$""")
    private val savedLine = Regex("""^\s*(\d+)\s+(.+?)\s+(\S+)\s*$""")

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private suspend fun shell(cmd: String, timeout: Int = 8_000): String? = withContext(Dispatchers.IO) {
        // Only the command's name goes to the log: its arguments can hold a Wi-Fi password.
        try { AdbShell.run(cmd, timeout).text } catch (e: Exception) { Log.w(TAG, "Shell failed: ${cmd.split(' ').take(3).joinToString(" ")}", e); null }
    }

    fun wifi(): View {
        val p = page(context.getString(R.string.toggle_wifi), Settings.ACTION_WIFI_SETTINGS)
        var networks = emptyList<Network>()
        var saved = emptyMap<String, Int>()      // ssid -> network id
        var current: String? = null
        var scanning = false
        var failure: String? = null
        var typingFor: String? = null
        var connecting: String? = null
        var redraw: () -> Unit = {}

        fun on() = context.getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled

        suspend fun refresh(scan: Boolean) {
            if (!on()) { networks = emptyList(); current = null; redraw(); return }
            if (scan) { scanning = true; redraw(); shell("cmd wifi start-scan"); delay(2_500) }
            val out = shell("cmd wifi list-scan-results")
            if (out != null) {
                networks = out.lineSequence().mapNotNull { l ->
                    scanLine.find(l)?.let { Network(it.groupValues[4].trim(), it.groupValues[3].toInt(), it.groupValues[5]) }
                }.filter { it.ssid.isNotEmpty() }.groupBy { it.ssid }.map { (_, v) -> v.maxBy { it.rssi } }.sortedByDescending { it.rssi }
            }
            shell("cmd wifi list-networks")?.let { o ->
                saved = o.lineSequence().mapNotNull { savedLine.find(it)?.let { m -> m.groupValues[2].trim() to m.groupValues[1].toInt() } }.toMap()
            }
            current = ConnectionNames.wifi(context)
            scanning = false
            redraw()
        }

        fun connect(n: Network, password: String?) {
            connecting = n.ssid; failure = null; typingFor = null; host.setTyping(false); redraw()
            scope.launch {
                val savedId = saved[n.ssid]
                val ok = if (password == null && savedId != null) {
                    withContext(Dispatchers.IO) { io.github.mackdex.engine.Engine.wifiEnable(savedId) }
                } else {
                    val cmd = "cmd wifi connect-network ${quote(n.ssid)} ${n.security}" + if (password != null) " ${quote(password)}" else ""
                    val out = shell(cmd, 15_000)
                    out != null && !out.contains("Error", true) && !out.contains("fail", true)
                }
                // Joining takes a few seconds; look for the result.
                var joined = false
                repeat(10) { if (!joined) { delay(1_000); current = ConnectionNames.wifi(context); joined = current == n.ssid } }
                if (!joined) failure = context.getString(R.string.radio_wifi_failed, n.ssid)
                connecting = null
                refresh(false)
            }
        }

        redraw = redraw@{
            p.list.removeAllViews()
            p.scan.visibility = if (scanning) View.VISIBLE else View.INVISIBLE
            val isOn = on()
            p.switch.setOnCheckedChangeListener(null)
            p.switch.isChecked = isOn
            p.switch.setOnCheckedChangeListener { _, wanted ->
                scope.launch {
                    withContext(Dispatchers.IO) { Engine.setWifi(wanted) }
                    delay(1_500); refresh(wanted)
                }
            }
            if (!isOn) {
                p.status.visibility = View.VISIBLE; p.status.text = context.getString(R.string.radio_wifi_off); return@redraw
            }
            p.status.visibility = if (failure != null) View.VISIBLE else View.GONE
            p.status.text = failure.orEmpty()
            val cur = current
            if (cur != null) {
                val n = networks.firstOrNull { it.ssid == cur }
                p.list.addView(label(context.getString(R.string.radio_connected)))
                p.list.addView(row(R.drawable.ic_wifi_on, cur, context.getString(R.string.radio_connected), 1f,
                    trailing = saved[cur]?.let { id -> chip(context.getString(R.string.radio_forget)).apply {
                        setOnClickListener { scope.launch { shell("cmd wifi forget-network $id"); delay(1_500); refresh(false) } } } }))
            }
            p.list.addView(label(context.getString(R.string.radio_networks)))
            val others = networks.filter { it.ssid != cur }
            if (others.isEmpty()) p.list.addView(text(12f, color = 0x99FFFFFF.toInt()).apply {
                text = context.getString(if (scanning) R.string.radio_searching else R.string.radio_nothing_found); setPadding(dp(10), dp(6), dp(10), dp(6))
            })
            for (n in others) {
                val isSaved = saved.containsKey(n.ssid)
                val sub = when {
                    connecting == n.ssid -> context.getString(R.string.radio_working)
                    isSaved -> context.getString(R.string.radio_saved)
                    n.secured -> context.getString(R.string.radio_secured)
                    else -> context.getString(R.string.radio_open)
                }
                p.list.addView(row(R.drawable.ic_wifi_on, n.ssid, sub, 0.4f + n.level * 0.2f,
                    trailing = if (connecting == n.ssid) ProgressBar(context).apply { isIndeterminate = true; layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)) }
                    else if (n.secured && !isSaved) ImageView(context).apply { setImageResource(R.drawable.ic_lock); setColorFilter(0xB3FFFFFF.toInt()); layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)) } else null,
                    onClick = {
                        if (connecting != null) return@row
                        if (n.secured && !isSaved) { typingFor = n.ssid; host.setTyping(true); redraw() } else connect(n, null)
                    },
                    onLong = { saved[n.ssid]?.let { id -> scope.launch { shell("cmd wifi forget-network $id"); refresh(false) } } }))
                if (typingFor == n.ssid) {
                    val input = EditText(context).apply {
                        hint = context.getString(R.string.radio_password)
                        setHintTextColor(0x80FFFFFF.toInt()); setTextColor(Color.WHITE)
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                        imeOptions = EditorInfo.IME_ACTION_DONE
                        isSingleLine = true
                        setOnEditorActionListener { v, _, _ -> if (v.text.length >= 8 || n.security == "wep") connect(n, v.text.toString()); true }
                    }
                    val go = chip(context.getString(R.string.radio_join)).apply {
                        setPadding(dp(12), dp(8), dp(4), dp(8))
                        setOnClickListener { connect(n, input.text.toString()) }
                    }
                    p.list.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(10), 0, dp(6), dp(4))
                        addView(input, LinearLayout.LayoutParams(0, -2, 1f)); addView(go)
                        post {
                            input.requestFocus()
                            context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                                .showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        }
                    })
                }
            }
            p.list.addView(text(12.5f, true, if (windows) style.accent else 0xFF4DA3FF.toInt()).apply {
                text = context.getString(R.string.radio_search_again); setPadding(dp(10), dp(10), dp(10), dp(6))
                setOnClickListener { scope.launch { refresh(true) } }
            })
        }
        closers += { host.setTyping(false) }
        scope.launch { refresh(true); while (isActive) { delay(6_000); if (typingFor == null && connecting == null) refresh(false) } }
        redraw()
        return p.root
    }

    // ---- lifetime ---------------------------------------------------------------------------

    private val closers = ArrayList<() -> Unit>()

    /** Stops scanning and listening; call when the page is closed. */
    fun close() { scope.coroutineContext[kotlinx.coroutines.Job]?.cancel(); closers.forEach { try { it() } catch (e: Exception) { Log.w(TAG, "close", e) } }; closers.clear() }

    private companion object { const val TAG = "MackDex/RadioPages" }
}
