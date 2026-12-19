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
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.lang.reflect.Method

/**
 * Runs shell commands through Shizuku and performs the one-shot permission setup.
 *
 * reports its exit code and stderr instead of failing silently, the grant list is cut
 * down to what MackDex uses, and the notification listener is added with
 * `cmd notification allow_listener` so other apps' listeners are left in place.
 */
object ShizukuManager {
    const val REQUEST_CODE = 0x5317
    private const val TAG = "MackDex/Shizuku"
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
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

    val isRunning: Boolean
        get() = builtInAvailable || try {
            Shizuku.pingBinder()
        } catch (e: Exception) {
            Log.w(TAG, "pingBinder failed", e)
            false
        }

    val hasPermission: Boolean
        get() = builtInAvailable || try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) {
            Log.w(TAG, "checkSelfPermission failed", e)
            false
        }

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Opens the Shizuku app so the user can start it. Returns false if it could not be opened. */
    fun openShizukuApp(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            ?: return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not open Shizuku", e)
            false
        }
    }

    /** The commands run by [grantAll], in order. Accessibility is left for the user to enable. */
    fun grantCommands(pkg: String): List<String> = buildList {
        add("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS")
        add("appops set $pkg WRITE_SETTINGS allow")
        add("appops set $pkg SYSTEM_ALERT_WINDOW allow")
        add("appops set $pkg GET_USAGE_STATS allow")
        add("pm grant $pkg android.permission.READ_CALENDAR")
        add("pm grant $pkg android.permission.BLUETOOTH_CONNECT")
        add("cmd notification allow_listener $pkg/${NotificationService::class.java.name}")
        add("settings put global enable_freeform_support 1")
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
                "not granted. On Xiaomi devices turn on \"USB debugging (Security settings)\" in Developer options."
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

    /** Runs one shell command as the Shizuku user (shell or root). Never throws. */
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
        if (!hasPermission)
            return CommandResult(command, -1, "", "", "Shizuku permission not granted")
        return withContext(Dispatchers.IO) {
            var process: ShizukuRemoteProcess? = null
            try {
                process = newProcess(command)
                val p = process
                withTimeout(timeoutMs) {
                    coroutineScope {
                        val out = async { runInterruptible { p.inputStream.bufferedReader().readText() } }
                        val err = async { runInterruptible { p.errorStream.bufferedReader().readText() } }
                        val code = runInterruptible { p.waitFor() }
                        CommandResult(command, code, out.await().trim(), err.await().trim())
                    }
                }
            } catch (_: TimeoutCancellationException) {
                CommandResult(command, -1, "", "", "timed out after ${timeoutMs / 1000}s")
            } catch (e: Exception) {
                Log.w(TAG, "Command failed to run: $command", e)
                CommandResult(command, -1, "", "", "${e.javaClass.simpleName}: ${e.message}")
            } finally {
                try {
                    process?.destroy()
                } catch (e: Exception) {
                    Log.w(TAG, "Could not destroy process for: $command", e)
                }
            }
        }
    }

    private var newProcessMethod: Method? = null

    // Shizuku.newProcess is private in API 13; UserService is the long-term replacement.
    private fun newProcess(command: String): ShizukuRemoteProcess {
        val method = newProcessMethod ?: Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        ).also { it.isAccessible = true; newProcessMethod = it }
        return method.invoke(null, arrayOf("sh", "-c", command), null, null) as ShizukuRemoteProcess
    }
}
