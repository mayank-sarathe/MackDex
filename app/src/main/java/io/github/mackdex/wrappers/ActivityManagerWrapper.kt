package io.github.mackdex.wrappers

import android.app.ActivityManager
import android.app.IActivityManager
import android.graphics.Rect
import android.os.IBinder

/** How long one task list is reused: shorter than a window animation, longer than one pass of the shell's own checks. */
private const val TASKS_FRESH_MS = 100L

class ActivityManagerWrapper {

    private var binder: IBinder? = null
    private var viaEngine = false
    private var activityManager: IActivityManager? = null

    private val deathRecipient = IBinder.DeathRecipient {
        synchronized(this) {
            activityManager = null
            binder = null
        }
    }

    init {
        init()
    }

    fun init() {
        synchronized(this) {
            if (activityManager != null)
                return
            check(io.github.mackdex.engine.Engine.isRunning()) { "helper not running" }
            viaEngine = true
            binder = io.github.mackdex.engine.Engine.binderFor("activity")
            binder?.linkToDeath(deathRecipient, 0)
            activityManager = IActivityManager.Stub.asInterface(binder)
        }
    }

    fun isAlive() = binder?.isBinderAlive == true && activityManager != null

    // The shell asks for the task list several times while it works out one change on screen
    // (which window is in front, where it is, which task the buttons act on), and every ask is
    // a round trip to the helper process. One answer is good for all of them.
    private var cachedTasks: List<ActivityManager.RunningTaskInfo> = emptyList()
    private var cachedMax = 0
    private var cachedAt = 0L

    fun getRunningTasks(max: Int): List<ActivityManager.RunningTaskInfo> {
        val now = android.os.SystemClock.uptimeMillis()
        synchronized(this) {
            if (now - cachedAt < TASKS_FRESH_MS && cachedMax >= max) return cachedTasks.take(max)
        }
        val tasks = if (viaEngine) io.github.mackdex.engine.Engine.tasks(max) ?: emptyList()
        else try { activityManager?.getTasks(max) ?: emptyList() } catch (e: android.os.RemoteException) { emptyList() }
        // An empty answer usually means the helper could not be reached: do not remember it.
        synchronized(this) {
            if (tasks.isNotEmpty()) { cachedTasks = tasks; cachedMax = max; cachedAt = now } else cachedAt = 0L
        }
        return tasks
    }

    private fun forgetTasks() = synchronized(this) { cachedAt = 0L }

    /** [mode] 3 = user-driven and keep the window, the way the system resizes under a finger. */
    fun resizeTask(taskId: Int, bounds: Rect, mode: Int = 0) {
        forgetTasks()
        try { activityManager?.resizeTask(taskId, bounds, mode) } catch (e: android.os.RemoteException) { android.util.Log.w("MackDex/Window", "resize failed", e) }
    }

    fun removeTask(taskId: Int): Boolean {
        forgetTasks()
        return try { activityManager?.removeTask(taskId) ?: false } catch (e: android.os.RemoteException) { android.util.Log.w("MackDex/Window", "remove failed", e); false }
    }

    /** A picture of what the task last showed. The helper takes it, since the call is not open to apps. Null when the system will not give one. */
    fun getTaskSnapshot(taskId: Int): android.graphics.Bitmap? = try {
        io.github.mackdex.engine.Engine.snapshot(taskId)?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
    } catch (e: Throwable) {
        android.util.Log.w("MackDex/TaskView", "No snapshot for task $taskId", e)
        null
    }
}
