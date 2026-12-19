package io.github.mackdex.wrappers

import android.app.ActivityManager
import android.app.IActivityManager
import android.graphics.Rect
import android.os.IBinder
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

class ActivityManagerWrapper {

    private var binder: ShizukuBinderWrapper? = null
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
            binder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("activity"))
            binder?.linkToDeath(deathRecipient, 0)
            activityManager = IActivityManager.Stub.asInterface(binder)
        }
    }

    fun isAlive() = binder?.isBinderAlive == true && activityManager != null

    fun getRunningTasks(max: Int): List<ActivityManager.RunningTaskInfo> {
        val tasks = activityManager?.getTasks(max)
        return tasks ?: emptyList()
    }

    /** [mode] 3 = user-driven and keep the window, the way the system resizes under a finger. */
    fun resizeTask(taskId: Int, bounds: Rect, mode: Int = 0) {
        activityManager?.resizeTask(taskId, bounds, mode)
    }

    fun removeTask(taskId: Int): Boolean {
        return activityManager?.removeTask(taskId) ?: false
    }
}