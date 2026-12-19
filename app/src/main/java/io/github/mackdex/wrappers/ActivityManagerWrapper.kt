package io.github.mackdex.wrappers

import android.app.ActivityManager
import android.app.IActivityManager
import android.graphics.Rect
import android.os.IBinder
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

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
            viaEngine = io.github.mackdex.engine.Engine.isRunning()
            binder = if (viaEngine) io.github.mackdex.engine.Engine.binderFor("activity")
            else ShizukuBinderWrapper(SystemServiceHelper.getSystemService("activity"))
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

    private var taskManager: Any? = null

    /**
     * A picture of what the task last showed, through the hidden task-snapshot call (Shizuku
     * lends the permission it needs). Null when the system will not give one.
     */
    fun getTaskSnapshot(taskId: Int): android.graphics.Bitmap? = try {
        if (viaEngine) {
            io.github.mackdex.engine.Engine.snapshot(taskId)?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
        } else {
        if (taskManager == null) {
            val raw = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("activity_task"))
            taskManager = Class.forName("android.app.IActivityTaskManager\$Stub")
                .getMethod("asInterface", IBinder::class.java).invoke(null, raw)
        }
        val manager = taskManager!!
        val method = manager.javaClass.methods.filter { it.name == "getTaskSnapshot" }.minByOrNull { it.parameterCount }!!
        val args = when (method.parameterTypes.size) {
            2 -> arrayOf<Any>(taskId, false)
            3 -> arrayOf<Any>(taskId, false, true)
            else -> arrayOf<Any>(taskId)
        }
        val snapshot = method.invoke(manager, *args)
        val buffer = snapshot?.javaClass?.getMethod("getHardwareBuffer")?.invoke(snapshot) as? android.hardware.HardwareBuffer
        buffer?.let {
            android.graphics.Bitmap.wrapHardwareBuffer(it, android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        }
        }
    } catch (e: Throwable) {
        android.util.Log.w("MackDex/TaskView", "No snapshot for task $taskId", e)
        null
    }
}
