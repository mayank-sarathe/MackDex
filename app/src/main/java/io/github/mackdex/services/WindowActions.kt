package io.github.mackdex.services

import android.app.ActivityManager
import android.content.Context
import android.graphics.Rect
import android.util.Log
import android.widget.Toast
import io.github.mackdex.R
import io.github.mackdex.models.WINDOWING_MODE_FREEFORM
import io.github.mackdex.models.WINDOWING_MODE_FULLSCREEN
import io.github.mackdex.privileged.ShizukuManager
import io.github.mackdex.utils.AppUtils
import io.github.mackdex.utils.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Facts about a task that the system object does not offer under one name on every Android version. */
object Tasks {
    fun isShowing(task: ActivityManager.RunningTaskInfo): Boolean = try {
        ActivityManager.RunningTaskInfo::class.java.getField("isVisible").getBoolean(task)
    } catch (e: Exception) {
        try {
            ActivityManager.RunningTaskInfo::class.java.getMethod("isVisible").invoke(task) as Boolean
        } catch (e: Exception) {
            true
        }
    }

    fun isFloating(task: ActivityManager.RunningTaskInfo): Boolean = try {
        ActivityManager.RunningTaskInfo::class.java.getMethod("getWindowingMode")
            .invoke(task) as Int == WINDOWING_MODE_FREEFORM
    } catch (e: Exception) {
        false
    }
}

/**
 * What the window buttons do to the window in front: minimise it, switch it between full screen and
 * a floating window, tile it, close it, force-quit its app, or send it a Forward key. It remembers
 * where minimised windows were parked and where a maximised one used to float, so each goes back
 * where it came from. Everything goes through MackDex's helper; without it a toast says so.
 */
class WindowActions(
    private val context: Context,
    private val scope: CoroutineScope,
    private val host: Host
) {
    interface Host {
        val dockHeight: Int
        val screenHeight: Int
        fun frontTask(): ActivityManager.RunningTaskInfo?
        fun frontAppPackage(): String?
        fun runningTasks(max: Int): List<ActivityManager.RunningTaskInfo>
        fun resizeTask(taskId: Int, bounds: Rect)
        fun removeTask(taskId: Int)
        fun isDesktopTask(task: ActivityManager.RunningTaskInfo): Boolean
        fun showDesktop()
        fun refreshFront()
    }

    /** Windows parked below the screen edge, with the place to put each back. */
    private val minimized = HashMap<Int, Rect>()
    /** Where each maximised window floated before, by task. */
    private val floated = HashMap<Int, Rect>()

    fun isMinimized(taskId: Int) = minimized.containsKey(taskId)

    private fun needsHelper() = Toast.makeText(context, R.string.win_needs_shizuku, Toast.LENGTH_LONG).show()

    fun goForward() {
        scope.launch {
            if (ShizukuManager.exec("input keyevent KEYCODE_FORWARD").exitCode != 0) needsHelper()
        }
    }

    /**
     * Minimises only the window in front and leaves its app running in the dock. A full-screen app
     * is covered by the desktop. A floating window is parked below the screen edge, because Android
     * has no call to hide one window: going home would instead shrink every floating window into a
     * corner on some devices.
     */
    fun minimizeFront() = minimize(host.frontTask())

    fun minimize(task: ActivityManager.RunningTaskInfo?) {
        if (task == null || !Tasks.isFloating(task)) { host.showDesktop(); return }
        if (minimized.containsKey(task.taskId)) return
        scope.launch {
            val bounds = taskBounds(task.taskId)
            if (bounds == null) { host.showDesktop(); return@launch }
            val below = host.screenHeight + Utils.dpToPx(context, 100)
            try {
                host.resizeTask(task.taskId, Rect(bounds.left, below, bounds.right, below + bounds.height()))
                minimized[task.taskId] = bounds
                host.refreshFront()
            } catch (e: Exception) {
                Log.w("MackDex/Window", "Could not park task ${task.taskId}", e)
                host.showDesktop()
            }
        }
    }

    /**
     * The exact bounds of a task. The window list cannot be used for this: some devices draw
     * floating windows scaled, so what is on screen is not the task's own size.
     */
    suspend fun taskBounds(taskId: Int): Rect? {
        val result = ShizukuManager.exec("am stack list")
        if (result.exitCode != 0) return null
        val match = Regex("taskId=$taskId: .*? bounds=\\[(-?\\d+),(-?\\d+)]\\[(-?\\d+),(-?\\d+)]")
            .find(result.stdout) ?: return null
        val (left, top, right, bottom) = match.destructured
        return Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
    }

    /** Puts the minimised windows of [target] back where they were. */
    fun restoreMinimized(target: String) {
        if (minimized.isEmpty()) return
        try {
            val running = host.runningTasks(30)
            // No answer from the helper is not "nothing is running": forgetting the saved places
            // now would leave every minimised window parked off screen for good.
            if (running.isEmpty()) return
            // Forget windows whose app was closed while minimised or maximised.
            val alive = running.map { it.taskId }.toSet()
            minimized.keys.retainAll(alive)
            floated.keys.retainAll(alive)
            for (task in running) {
                val base = task.baseActivity ?: continue
                if (io.github.mackdex.utils.AppUtils.taskKey(base.packageName, base.className) != target) continue
                val bounds = minimized.remove(task.taskId) ?: continue
                host.resizeTask(task.taskId, bounds)
            }
        } catch (e: Exception) {
            Log.w("MackDex/Window", "Could not restore minimised windows of $target", e)
        }
    }

    /** Switches the app in front between full screen and a floating window. */
    fun toggleMaximize() {
        val task = host.frontTask() ?: return needsHelper()
        val target = task.baseActivity?.packageName ?: return
        // MackDex's own screens (Terminal, Account) are not what its launcher entry opens, so
        // they are moved by their own activity; every other app by its launcher entry.
        val launcher = if (target == context.packageName) task.baseActivity ?: task.topActivity
        else context.packageManager.getLaunchIntentForPackage(target)?.component
        if (launcher == null) {
            Toast.makeText(context, R.string.win_cannot_float, Toast.LENGTH_LONG).show()
            return
        }
        val wasFloating = Tasks.isFloating(task)
        val mode = if (wasFloating) WINDOWING_MODE_FULLSCREEN else WINDOWING_MODE_FREEFORM
        scope.launch {
            // Remember where the window floated, so restoring it puts it back there instead of at
            // the system's default size.
            if (wasFloating) taskBounds(task.taskId)?.let { floated[task.taskId] = it }
            // Starting the launcher entry of a running app brings its task forward as it is, and
            // the windowing mode option moves that task into the new mode.
            val result = ShizukuManager.exec(
                "am start --windowingMode $mode -a android.intent.action.MAIN " +
                        "-c android.intent.category.LAUNCHER -n ${launcher.flattenToShortString()}"
            )
            if (result.exitCode != 0) needsHelper()
            if (!wasFloating) floated.remove(task.taskId)?.let { bounds ->
                delay(350)
                try { host.resizeTask(task.taskId, bounds) } catch (e: Exception) {
                    Log.w("MackDex/Window", "Could not restore the size of task ${task.taskId}", e)
                }
            }
            host.refreshFront()
        }
    }

    fun closeFront() {
        val task = host.frontTask() ?: return
        if (host.isDesktopTask(task)) return
        try {
            host.removeTask(task.taskId)
        } catch (e: Exception) {
            Log.w("MackDex/Window", "Could not close task ${task.taskId}", e)
            needsHelper()
        }
    }

    /** Snaps the window in front to [mode] ("tiled-left", "tiled-right", "maximized" ...), floating it first when it is full screen. */
    fun tile(mode: String) {
        val task = host.frontTask() ?: return
        val bounds = AppUtils.makeLaunchBounds(context, mode, host.dockHeight)
        scope.launch {
            if (!Tasks.isFloating(task)) {
                if (mode == "maximized") return@launch
                val target = task.baseActivity?.packageName ?: return@launch
                val launcher = context.packageManager.getLaunchIntentForPackage(target)?.component ?: return@launch
                ShizukuManager.exec(
                    "am start --windowingMode $WINDOWING_MODE_FREEFORM -a android.intent.action.MAIN " +
                            "-c android.intent.category.LAUNCHER -n ${launcher.flattenToShortString()}"
                )
                delay(450)
            }
            try {
                host.resizeTask(task.taskId, bounds)
            } catch (e: Exception) {
                Log.w("MackDex/Window", "Could not tile task ${task.taskId}", e)
                needsHelper()
            }
            host.refreshFront()
        }
    }

    fun forceQuitFront() {
        val target = host.frontAppPackage()
        if (target == null || target == context.packageName) return
        scope.launch {
            if (ShizukuManager.exec("am force-stop $target").exitCode != 0) needsHelper()
        }
    }
}
