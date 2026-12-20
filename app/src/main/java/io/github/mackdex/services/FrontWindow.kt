package io.github.mackdex.services

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityWindowInfo
import io.github.mackdex.activities.LauncherActivity
import io.github.mackdex.utils.DeviceProfile
import io.github.mackdex.utils.DeviceUtils
import io.github.mackdex.utils.Utils

/** Permission prompts and the like float over an app; the app is the one in front. */
private val SYSTEM_DIALOG_PACKAGES = setOf(
    "com.google.android.permissioncontroller", "com.android.permissioncontroller"
)
private const val FLOATING_MIN_TOP_DP = 40

/**
 * Works out what the user is looking at: which app is in front, where its window is, whether that
 * window floats or fills the screen, and what the desktop is. The answer comes from the windows on
 * screen (no helper needed) and from the task list when the windows cannot say. It keeps nothing
 * between calls except the name of MackDex's own window in front, and one line for the log.
 */
class FrontWindow(private val context: Context, private val host: Host) {

    interface Host {
        /** The windows on screen, as the accessibility service sees them. */
        fun windows(): List<AccessibilityWindowInfo>
        /** The running tasks (helper needed); empty when it cannot be reached. */
        fun runningTasks(max: Int): List<ActivityManager.RunningTaskInfo>
        fun screenBounds(): Rect
    }

    private val ownPackage = context.packageName

    /** The title of MackDex's own window when that is what is in front (Terminal, Account, Settings), else empty. */
    var ownTitle = ""
        private set

    /** What the last look at the window list found, for the log. */
    var note = ""
        private set

    /** The launcher apps that stand for the desktop: MackDex's own and the device's. */
    val launcherPackages: Set<String> by lazy {
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo }
            // Settings registers a fallback home screen for first boot; it is not a desktop.
            // A launcher the user installed is an app like any other as far as its windows go:
            // MackDex's desktop and the device's own launcher are the ones that stand for it.
            .filter { it.packageName != "com.android.settings" }
            .filter { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .map { it.packageName }.toSet() + ownPackage
    }

    fun isLauncher(candidate: String) = candidate in launcherPackages

    /** True for the task that holds the desktop: closing it would only expose the stock launcher. */
    fun isDesktopTask(task: ActivityManager.RunningTaskInfo) =
        task.topActivity?.className.orEmpty().endsWith("LauncherActivity") && task.topActivity?.packageName == ownPackage ||
                task.baseActivity?.packageName?.let { it in launcherPackages && it != ownPackage } == true

    /**
     * A window with free screen above or below it is floating. One that runs the full height is
     * docked even when it is narrower than the screen: that is a split-screen half or one pane of
     * an app that lays itself out in two, such as Settings.
     */
    fun isFloatingBounds(bounds: Rect): Boolean {
        val screen = host.screenBounds()
        return bounds.height() < screen.height() * 0.9 || bounds.top > Utils.dpToPx(context, FLOATING_MIN_TOP_DP)
    }

    fun frontPackage(): String? = find()?.first

    /**
     * The app the user is looking at and where its window is: the topmost app window on screen that
     * is not a desktop. This covers both a full-screen app and a floating window over the desktop,
     * and needs no helper. Null on a bare desktop.
     */
    fun find(): Pair<String, Rect>? {
        val front = fromWindows() ?: fromTasks() ?: return null
        // Which app is in front comes from the windows on screen, but where its window is comes from
        // its task: a task has its final bounds the moment a change starts, while a window's reported
        // bounds keep changing for a while after it looks settled.
        val task = taskBoundsOf(front.first) ?: return front
        // Xiaomi draws a floating app a little smaller than its task (about 89%), anchored at the top
        // left. The window is what the user sees, so once the two agree on where the top left is, the
        // window's size is the one to wrap the bar and frame around. Standard Android draws the window
        // at its task's size, so the task bounds are used as they are.
        val window = front.second
        if (DeviceProfile.isXiaomi && kotlin.math.abs(window.left - task.left) <= 4 && kotlin.math.abs(window.top - task.top) <= 4 &&
            window.width() in 1..task.width() && window.height() in 1..task.height()
        ) return front.first to Rect(task.left, task.top, task.left + window.width(), task.top + window.height())
        return front.first to task
    }

    /** The task of the app in front, which the window buttons act on. Needs the helper. */
    fun frontTask(): ActivityManager.RunningTaskInfo? {
        val front = frontPackage() ?: return null
        return try {
            host.runningTasks(12).firstOrNull {
                (it.baseActivity?.packageName == front || it.topActivity?.packageName == front) && !isDesktopTask(it)
            }
        } catch (e: Exception) {
            Log.w("MackDex/Window", "Could not read running tasks", e)
            null
        }
    }

    private fun taskBoundsOf(target: String): Rect? = try {
        host.runningTasks(10).firstOrNull { task ->
            task.baseActivity?.packageName == target && Tasks.isShowing(task) &&
                    !(target == ownPackage && task.topActivity?.className.orEmpty().endsWith("LauncherActivity"))
        }?.let { taskWindowBounds(it) }
    } catch (e: Exception) {
        null
    }

    /**
     * The same answer from the system's task list, for when the window list cannot say: an app's
     * window is not readable until it has drawn, and some apps never make it readable. Needs the helper.
     */
    private fun fromTasks(): Pair<String, Rect>? = try {
        val screen = host.screenBounds()
        host.runningTasks(10).firstNotNullOfOrNull { task ->
            val owner = task.baseActivity?.packageName ?: return@firstNotNullOfOrNull null
            val top = task.topActivity?.className.orEmpty()
            val desktop = isLauncher(owner) && !(owner == ownPackage && !top.endsWith("LauncherActivity"))
            if (desktop || owner.contains("systemui") || owner in SYSTEM_DIALOG_PACKAGES || !Tasks.isShowing(task))
                return@firstNotNullOfOrNull null
            val bounds = taskWindowBounds(task) ?: return@firstNotNullOfOrNull null
            if (!Rect.intersects(bounds, screen)) null else owner to bounds
        }
    } catch (e: Exception) {
        Log.w("MackDex/Window", "Could not read the task list", e)
        null
    }

    private fun taskWindowBounds(task: ActivityManager.RunningTaskInfo): Rect? = try {
        val configuration = ActivityManager.RunningTaskInfo::class.java.getField("configuration").get(task)
        val windowConfiguration = configuration.javaClass.getField("windowConfiguration").get(configuration)
        (windowConfiguration.javaClass.getMethod("getBounds").invoke(windowConfiguration) as Rect).takeIf { !it.isEmpty }
    } catch (e: Exception) {
        null
    }

    private fun fromWindows(): Pair<String, Rect>? = try {
        val screen = host.screenBounds()
        val appWindows = host.windows().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        var unreadable = 0
        val onScreen = appWindows.mapNotNull { window ->
            val bounds = Rect().also { window.getBoundsInScreen(it) }
            val owner = window.root?.packageName?.toString()
            if (owner == null) unreadable++
            // A minimised floating window is parked off screen; it is not in front.
            if (owner == null || !Rect.intersects(bounds, screen)) null
            else Triple(owner, bounds, window.title?.toString().orEmpty())
        }
        note = "windows=${appWindows.size} unreadable=$unreadable"
        // System UI also owns app-type windows (the navigation bar among them). Of MackDex's own
        // windows only the desktop is not an app: Terminal, Account and Settings are, whether they
        // fill the screen or float over the desktop. The desktop names its window, so it can be told
        // apart at any size.
        fun isApp(entry: Triple<String, Rect, String>): Boolean = when {
            entry.first == ownPackage -> entry.third != LauncherActivity.DESKTOP_WINDOW_TITLE
            else -> !isLauncher(entry.first) && !entry.first.contains("systemui") && entry.first !in SYSTEM_DIALOG_PACKAGES
        }
        val front = onScreen.firstOrNull { isApp(it) }?.first
        // An app can have dialogs and popups on top of its main window; the main window is the biggest one.
        val main = onScreen.filter { it.first == front && isApp(it) }.maxByOrNull { it.second.width().toLong() * it.second.height() }
        ownTitle = if (front == ownPackage) main?.third.orEmpty() else ""
        main?.let { it.first to it.second }
    } catch (e: Exception) {
        Log.w("MackDex/Window", "Could not read the windows on screen", e)
        null
    }
}
