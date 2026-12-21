package io.github.mackdex.engine

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import io.github.mackdex.privileged.AdbShell
import io.github.mackdex.wrappers.ActivityManagerWrapper
import io.github.mackdex.wrappers.BluetoothManagerWrapper
import io.github.mackdex.wrappers.WifiManagerWrapper

/** Runs every privileged feature once and reports what works. Blocks; run off the main thread. */
object SelfCheck {
    data class Item(val name: String, val ok: Boolean, val detail: String)

    fun run(context: Context): List<Item> {
        val items = ArrayList<Item>()
        fun check(name: String, block: () -> String) {
            items.add(try { Item(name, true, block()) } catch (e: Throwable) { Item(name, false, "${e.javaClass.simpleName}: ${e.message}") })
        }
        check("Shell access") {
            val o = AdbShell.run("id")
            if (!o.text.contains("uid=2000") && !o.text.contains("uid=0")) error(o.text.trim())
            o.text.trim().substringBefore(" gid")
        }
        check("Helper process") { if (!Engine.isRunning()) error("not running"); "running" }
        var firstTask = -1
        check("Window list") {
            val tasks = ActivityManagerWrapper().getRunningTasks(20)
            if (tasks.isEmpty()) error("empty")
            firstTask = tasks.first().taskId
            "${tasks.size} windows"
        }
        check("Window pictures") {
            val w = ActivityManagerWrapper()
            val shot = w.getRunningTasks(20).firstNotNullOfOrNull { w.getTaskSnapshot(it.taskId) }
            // Some systems keep no saved pictures for apps in the background (the Android 17 release of One UI does not
            // give them out): Task View then draws what is on screen and shows icons for the rest. Not a failure.
            if (shot == null) "no saved window pictures on this system; Task View uses live pictures and icons"
            else "${shot.width}x${shot.height}"
        }
        check("Window resize") {
            val tasks = ActivityManagerWrapper().getRunningTasks(20).filter { it.baseActivity?.packageName != context.packageName }
            val t = tasks.firstOrNull() ?: error("no other app open to try")
            "found window ${t.taskId}; resize is tested by tiling"
        }
        check("Wi-Fi") {
            val info = WifiManagerWrapper().getConnectionInfo() ?: error("no connection info")
            "connected to ${info.ssid}"
        }
        check("Wi-Fi saved network join") {
            val id = Regex("""^\s*(\d+)\s""", RegexOption.MULTILINE).find(AdbShell.run("cmd wifi list-networks").text)?.groupValues?.get(1)?.toInt()
                ?: error("no saved network")
            if (!Engine.wifiEnable(id)) error("system refused")
            "network $id re-enabled"
        }
        check("Wi-Fi scan") {
            AdbShell.run("cmd wifi start-scan"); Thread.sleep(2_000)
            val n = AdbShell.run("cmd wifi list-scan-results").text.lines().count { it.contains("[") }
            if (n == 0) error("no results"); "$n access points"
        }
        check("Bluetooth") {
            val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            val wasOn = adapter.isEnabled
            val wrapper = BluetoothManagerWrapper()
            wrapper.setBluetoothEnabled(!wasOn)
            repeat(20) { if (adapter.isEnabled != wasOn) return@repeat; Thread.sleep(250) }
            val changed = adapter.isEnabled != wasOn
            wrapper.setBluetoothEnabled(wasOn)
            repeat(20) { if (adapter.isEnabled == wasOn) return@repeat; Thread.sleep(250) }
            if (!changed) error("state did not change")
            "toggled and restored"
        }
        fun perm(name: String, p: String) = check(name) { if (context.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) error("not granted"); "granted" }
        check("Secure settings") {
            if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED)
                error("not granted. Realme, OPPO and OnePlus phones refuse this until \"Disable permission monitoring\" (or \"USB debugging (Security settings)\") is on in Developer options. Switch it on, then run the first two commands from the Helper page again")
            "granted"
        }
        check("Write settings") { if (!Settings.System.canWrite(context)) error("not granted"); "granted" }
        check("Notification access") {
            val l = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            if (!l.contains(context.packageName + "/")) error("not enabled"); "enabled"
        }
        check("Freeform windows") { if (Settings.Global.getInt(context.contentResolver, "enable_freeform_support", 0) != 1) error("off"); "on" }
        return items
    }
}
