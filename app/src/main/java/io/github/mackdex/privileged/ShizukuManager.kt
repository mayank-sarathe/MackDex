package io.github.mackdex.privileged

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.provider.Settings
import android.util.Log
import io.github.mackdex.services.NotificationService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.lang.reflect.Method

/**
 * Runs shell commands through MackDex's own adb connection and performs the one-shot permission setup.
 *
 * Every command
 * reports its exit code and stderr instead of failing silently, the grant list is cut
 * down to what MackDex uses, and the notification listener is added with
 * `cmd notification allow_listener` so other apps' listeners are left in place.
 */
object ShizukuManager {
    private const val TAG = "MackDex/Setup"
    private const val COMMAND_TIMEOUT_MS = 8_000L

    data class CommandResult(
        val command: String,
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val error: String? = null
    ) {
        val ok: Boolean get() = error == null && exitCode == 0

        /** One line a person can read: what failed and why. */
        fun describeFailure(): String =
            "$command → " + (error ?: stderr.ifBlank { "exit code $exitCode" }).trim()
    }

    data class GrantReport(val results: List<CommandResult>, val freeformEnabled: Boolean) {
        val failed: List<CommandResult> get() = results.filterNot { it.ok }
        val allOk: Boolean get() = failed.isEmpty()
    }

    /** True when MackDex's own adb connection works, so no other app is needed. */
    val builtInAvailable: Boolean get() = try { AdbShell.isAvailable() } catch (_: Exception) { false }

    /**
     * A real answer to "is shell access on?". [hasPermission] called on the main thread answers from the last check, which
     * in a process that has only just started is an empty "no" (the tile was then telling people to pair again while the
     * helper was fine). This asks off the main thread, and with [reconnect] also looks for Wireless debugging.
     */
    suspend fun ready(context: Context, reconnect: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        try {
            AdbShell.init(context)
            AdbShell.isAvailable() || (reconnect && AdbShell.connectNow(context))
        } catch (_: Exception) { false }
    }

    val isRunning: Boolean get() = builtInAvailable
    val hasPermission: Boolean get() = builtInAvailable

    /** The commands run by [grantAll], in order. Accessibility is left for the user to enable. */
    fun grantCommands(pkg: String): List<String> = buildList {
        add("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS")
        add("appops set $pkg WRITE_SETTINGS allow")
        add("appops set $pkg SYSTEM_ALERT_WINDOW allow")
        add("appops set $pkg GET_USAGE_STATS allow")
        add("pm grant $pkg android.permission.READ_CALENDAR")
        add("pm grant $pkg android.permission.BLUETOOTH_CONNECT")
        add("pm grant $pkg android.permission.BLUETOOTH_SCAN")
        add("cmd notification allow_listener $pkg/${NotificationService::class.java.name}")
        add("settings put global enable_freeform_support 1")
        // Keep the shell alive in the background. Without these the system may not start MackDex
        // again after killing it, and the desktop is gone until the user opens the app.
        add("cmd deviceidle whitelist +$pkg")
        add("appops set $pkg RUN_ANY_IN_BACKGROUND allow")
        // Xiaomi's Autostart switch (its own app-op, 10008). While it is off, HyperOS refuses to
        // restart the dock service after the app is killed ("Reject RestartService").
        if (io.github.mackdex.utils.DeviceProfile.isXiaomi) add("appops set $pkg 10008 allow")
        // Standard Android only offers freeform windows to apps that allow resizing, so let them
        // all be resized. Left alone on Xiaomi, where the system already handles it.
        if (!io.github.mackdex.utils.DeviceProfile.isXiaomi) add("settings put global force_resizable_activities 1")
    }

    /** Grants MackDex its permissions and turns on freeform windows. Reports every failure. */
    suspend fun grantAll(context: Context): GrantReport {
        val results = grantCommands(context.packageName).map { exec(it) } + verify(context)
        results.filterNot { it.ok }.forEach { Log.w(TAG, "Setup step failed: ${it.describeFailure()}") }
        return GrantReport(results, isFreeformEnabled(context))
    }

    /**
     * Checks the outcome instead of trusting exit codes: on HyperOS `pm grant` exits 0
     * even when nothing was granted. Returns one failed result per missing permission.
     */
    private fun verify(context: Context): List<CommandResult> = buildList {
        if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
            != PackageManager.PERMISSION_GRANTED
        ) add(
            CommandResult(
                "verify WRITE_SECURE_SETTINGS", -1, "", "",
                if (io.github.mackdex.utils.DeviceProfile.isXiaomi)
                    "not granted. On Xiaomi devices turn on \"USB debugging (Security settings)\" in Developer options."
                else "not granted. Check that Wireless debugging is on and MackDex is paired."
            )
        )
        val listeners = Settings.Secure.getString(
            context.contentResolver, "enabled_notification_listeners"
        ).orEmpty()
        if (!listeners.contains(context.packageName + "/"))
            add(CommandResult("verify notification access", -1, "", "", "not enabled"))
    }

    fun isFreeformEnabled(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, "enable_freeform_support", 0) == 1

    /** Runs one shell command as the shell user. Never throws. */
    suspend fun exec(command: String, timeoutMs: Long = COMMAND_TIMEOUT_MS): CommandResult {
        if (builtInAvailable) return withContext(Dispatchers.IO) {
            try {
                val o = AdbShell.run(command, timeoutMs.toInt())
                CommandResult(command, if (o.exitOk) 0 else 1, o.text.trim(), "")
            } catch (e: Exception) {
                Log.w(TAG, "Built-in adb failed: $command", e)
                CommandResult(command, -1, "", "", "${e.javaClass.simpleName}: ${e.message}")
            }
        }
        return CommandResult(command, -1, "", "", "No shell access yet: pair MackDex with Wireless debugging first")
    }
}
