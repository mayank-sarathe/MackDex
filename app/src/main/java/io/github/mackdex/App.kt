package io.github.mackdex

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import com.google.android.material.color.DynamicColors
import io.github.mackdex.activities.DebugActivity
import kotlin.system.exitProcess
import android.os.Process

/** A second crash this soon after the last one does not reopen the report screen. */
private const val CRASH_REPEAT_MS = 30_000L

class App : Application() {
    private lateinit var uncaughtExceptionHandler: Thread.UncaughtExceptionHandler
    override fun onCreate() {
        DynamicColors.applyToActivitiesIfAvailable(this)
        uncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler()!!
        Thread.setDefaultUncaughtExceptionHandler { thread, exception ->
            // Whatever happens while the report is prepared, the process must still end: a
            // process whose main thread has died but which lives on leaves frozen bars on screen.
            try {
                val report = StringBuilder("Exception: $exception\n")
                for (element in exception.stackTrace) report.append(element.toString()).append("\n")
                val cause = exception.cause
                if (cause != null) {
                    report.append("Cause: ").append(cause).append("\n")
                    for (element in cause.stackTrace) report.append(element.toString()).append("\n")
                }
                android.util.Log.e("MackDex/Crash", report.toString())
                // Show the report once, but never in a loop: a crash that repeats at start-up
                // would otherwise reopen the report screen (and wake the device) for ever.
                val prefs = getSharedPreferences("crash", MODE_PRIVATE)
                val now = System.currentTimeMillis()
                val repeated = now - prefs.getLong("last", 0L) < CRASH_REPEAT_MS
                prefs.edit().putLong("last", now).commit()
                if (!repeated) {
                    val intent = Intent(applicationContext, DebugActivity::class.java)
                        .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra("report", report.toString())
                    val pendingIntent = PendingIntent.getActivity(
                        applicationContext, 11111, intent,
                        PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val am = getSystemService(ALARM_SERVICE) as AlarmManager
                    am[AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + 500] = pendingIntent
                }
            } catch (_: Throwable) {
                // Nothing more can be done about the report; ending the process is what matters.
            } finally {
                Process.killProcess(Process.myPid())
                exitProcess(2)
            }
        }
        super.onCreate()
        io.github.mackdex.privileged.AdbShell.init(this)
        io.github.mackdex.utils.DesktopGuard.onProcessStart(this)
        io.github.mackdex.utils.ProfileDefaults.seedOnFirstInstall(this)
        io.github.mackdex.termux.BridgeServer.startIfEnabled(this)
    }
}
