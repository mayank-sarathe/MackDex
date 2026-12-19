package io.github.mackdex.wrappers

import android.app.ActivityManager
import android.app.IActivityManager
import android.graphics.Rect
import android.os.IBinder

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

    fun getRunningTasks(max: Int): List<ActivityManager.RunningTaskInfo> {
        if (viaEngine) return io.github.mackdex.engine.Engine.tasks(max) ?: emptyList()
        return try { activityManager?.getTasks(max) ?: emptyList() } catch (e: android.os.RemoteException) { emptyList() }
    }

    /** [mode] 3 = user-driven and keep the window, the way the system resizes under a finger. */
    fun resizeTask(taskId: Int, bounds: Rect, mode: Int = 0) {
        try { activityManager?.resizeTask(taskId, bounds, mode) } catch (e: android.os.RemoteException) { android.util.Log.w("MackDex/Window", "resize failed", e) }
    }

    fun removeTask(taskId: Int): Boolean {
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
