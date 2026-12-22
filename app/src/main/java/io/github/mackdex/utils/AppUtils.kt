package io.github.mackdex.utils

import android.app.ActivityManager
import android.app.ActivityOptions
import android.util.Log
import android.app.Notification
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.os.UserManager
import android.view.Display
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.net.toUri
import androidx.preference.PreferenceManager
import io.github.mackdex.models.App
import io.github.mackdex.models.AppTask
import io.github.mackdex.models.DockApp
import io.github.mackdex.models.WINDOWING_MODE_FREEFORM
import io.github.mackdex.models.WINDOWING_MODE_FULLSCREEN
import io.github.mackdex.wrappers.ActivityManagerWrapper
import java.io.File
import kotlin.math.max

object AppUtils {
    /**
     * An app's launcher icon is built from its resources (and the system's icon theme) every time it
     * is asked for, which for a hundred apps is most of the memory the app drawer takes while it is
     * open. The icons are kept, keyed by the app and the time its package was last changed, so an
     * update picks up the new one. Each caller gets its own drawable sharing the same pixels.
     */
    private val iconCache = object : android.util.LruCache<String, Drawable.ConstantState>(300) {}

    private fun cachedIcon(info: LauncherActivityInfo): Drawable {
        val key = "${info.componentName.flattenToShortString()}@${info.user.hashCode()}:${info.applicationInfo.sourceDir}:${File(info.applicationInfo.sourceDir).lastModified()}"
        iconCache.get(key)?.let { return it.newDrawable().mutate() }
        val icon = info.getIcon(0)
        icon.constantState?.let { iconCache.put(key, it) } ?: return icon
        return icon
    }

    /** Forgets the cached icons, for when the icon pack or theme changes. */
    fun clearIconCache() = iconCache.evictAll()

    /**
     * What to show as pinned before anything has been pinned: the apps that do the everyday jobs on this device
     * (phone, browser, camera, messages, mail, photos, maps, music, calendar, contacts, calculator), as the system
     * itself resolves them, instead of the first apps in alphabetical order.
     */
    fun suggestedPinned(context: Context, apps: List<App>, limit: Int): List<App> {
        val pm = context.packageManager
        val intents = listOf(
            Intent(Intent.ACTION_DIAL), Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")),
            Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MAPS),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR),
            Intent(android.provider.Settings.ACTION_SETTINGS)
        )
        val chosen = LinkedHashSet<String>()
        intents.forEach { i ->
            val pkg = try { pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName } catch (_: Exception) { null }
            if (pkg != null && pkg != "android" && apps.any { it.packageName == pkg }) chosen += pkg
        }
        val picked = chosen.mapNotNull { pkg -> apps.firstOrNull { it.packageName == pkg } }
        return (picked + apps.filterNot { a -> picked.any { it.packageName == a.packageName } }).take(limit)
    }

    const val PINNED_LIST = "pinned.lst"
    const val DOCK_PINNED_LIST = "dock_pinned.lst"
    const val DESKTOP_LIST = "desktop.lst"
    /** True once the dock has worked out the front app from the windows on screen; the task list guess is then not used. */
    @Volatile var frontKnown = false
    var currentApp = ""
    /** True while the window in front is one of MackDex's terminal windows. */
    var currentIsTerminal = false
    fun getInstalledPackages(context: Context): List<App> {
        val apps = ArrayList<App>()
        val packages = context.packageManager.getInstalledPackages(0)
        packages.forEach { packageInfo ->
            val appInfo = packageInfo.applicationInfo
            if (appInfo != null) {
                apps.add(
                    App(
                        appInfo.loadLabel(context.packageManager).toString(),
                        appInfo.packageName,
                        appInfo.loadIcon(context.packageManager)
                    )
                )
            }
        }
        return apps.sortedWith(compareBy { it.name })
    }

    fun getInstalledApps(context: Context): ArrayList<App> {
        val apps = ArrayList<App>()
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        var appsInfo = mutableListOf<LauncherActivityInfo>()
        for (profile in userManager.userProfiles) appsInfo.addAll(
            launcherApps.getActivityList(
                null,
                profile
            )
        )

        appsInfo = appsInfo.sortedWith(compareBy { it.label.toString() }).toMutableList()

        //TODO: Filter Google App
        for (appInfo in appsInfo) {
            apps.add(
                App(
                    appInfo.label.toString(),
                    appInfo.componentName.packageName,
                    cachedIcon(appInfo),
                    appInfo.componentName,
                    appInfo.user
                )
            )
        }
        return apps
    }

    fun getPinnedApps(context: Context, type: String): ArrayList<App> {
        val file = File(context.filesDir, type)
        val apps = ArrayList<App>()
        val appsInfo = mutableListOf<LauncherActivityInfo>()
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        if (file.exists()) {
            for (line in file.readLines()) {
                if (line.isBlank()) continue
                val info = line.split(" ")
                val packageName = info[0]
                val userHandle = userManager.getUserForSerialNumber(info.getOrNull(1)?.toLongOrNull() ?: continue) ?: continue
                val list = launcherApps.getActivityList(packageName, userHandle)
                if (list.isNullOrEmpty()) {
                    // Only an app that is really gone is let go; a lookup that came back empty for a moment (the system
                    // busy, a profile switching) must not wipe the person's favourites.
                    val installed = try { context.packageManager.getApplicationInfo(packageName, 0); true } catch (_: Exception) { false }
                    if (!installed) { Log.w("MackDex/Apps", "Dropping $packageName from $type: not installed"); unpinApp(context, packageName, type) }
                    continue
                }
                appsInfo.addAll(list)
            }
        }

        for (appInfo in appsInfo) {
            apps.add(
                App(
                    appInfo.label.toString(),
                    appInfo.componentName.packageName,
                    cachedIcon(appInfo),
                    appInfo.componentName,
                    appInfo.user
                )
            )
        }
        return apps
    }

    fun pinApp(context: Context, app: App, type: String) {
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        val file = File(context.filesDir, type)
        file.appendText("${app.packageName} ${userManager.getSerialNumberForUser(app.userHandle)}\n")
    }

    fun unpinApp(context: Context, packageName: String, type: String) {
        val file = File(context.filesDir, type)
        val updatedList = file.readLines().filter { it.split(" ")[0] != packageName }
        if (updatedList.isNotEmpty()) file.writeText(updatedList.joinToString("\n") + "\n")
        else {
            file.writeText("")
        }
    }

    /** Rewrites the pinned list in the order of [packages]; lines not named keep their place after. */
    fun reorderPinned(context: Context, type: String, packages: List<String>) {
        val file = File(context.filesDir, type)
        if (!file.exists()) return
        val lines = file.readLines().filter { it.isNotBlank() }
        val ordered = packages.mapNotNull { pkg -> lines.firstOrNull { it.split(" ")[0] == pkg } }
        val rest = lines - ordered.toSet()
        file.writeText((ordered + rest).joinToString("\n") + "\n")
    }

    fun moveApp(context: Context, app: App, type: String, direction: Int) {
        val file = File(context.filesDir, type)
        val lines = file.readLines().toMutableList()

        val lineIndex = lines.indexOfFirst { it.split(" ")[0] == app.packageName }

        if (lineIndex != -1) {
            if (direction == 0 && lineIndex > 0) {
                val line = lines.removeAt(lineIndex)
                lines.add(lineIndex - 1, line)
            } else if (direction == 1 && lineIndex < lines.size - 1) {
                val line = lines.removeAt(lineIndex)
                lines.add(lineIndex + 1, line)
            }

            file.writeText(lines.joinToString("\n") + "\n")
        }
    }

    fun isPinned(context: Context, app: App, type: String): Boolean {
        val file = File(context.filesDir, type)
        if (!file.exists()) return false
        file.readLines().forEach { line ->
            if (line.split(" ")[0] == app.packageName) return true
        }
        return false
    }

    fun isGame(packageManager: PackageManager, packageName: String): Boolean {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            info.category == ApplicationInfo.CATEGORY_GAME
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun getCurrentLauncher(packageManager: PackageManager): String {
        val intent = Intent(Intent.ACTION_MAIN)
        intent.addCategory(Intent.CATEGORY_HOME)
        val resolveInfo = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolveInfo!!.activityInfo.packageName
    }

    /** The dock entry a task belongs to: MackDex's Terminal and Work Mode Meetings have entries of their own. */
    fun taskKey(pkg: String, cls: String): String = when {
        pkg != "io.github.mackdex" -> pkg
        cls.endsWith("MeetingActivity") -> MEETING_KEY
        cls.endsWith("AccountActivity") -> ACCOUNT_KEY
        cls.endsWith("WorkBrowserActivity") -> BROWSER_KEY
        cls.endsWith("TerminalActivity") -> "io.github.mackdex.terminal"
        else -> pkg
    }

    /** Stands in for the package of a Work Mode Meetings window, so it is grouped on its own. */
    const val MEETING_KEY = "io.github.mackdex.meeting"
    /** The same for the Account / About / Support window. */
    const val ACCOUNT_KEY = "io.github.mackdex.account"
    /** The same for the Work Mode Browser window. */
    const val BROWSER_KEY = "io.github.mackdex.workbrowser"

    fun getRunningTasks(
        activityManager: ActivityManager,
        iActivityManager: ActivityManagerWrapper? = null,
        packageManager: PackageManager,
        max: Int
    ): ArrayList<AppTask> {
        val tasksInfo =
            iActivityManager?.getRunningTasks(max) ?: activityManager.getRunningTasks(max)
        // A task can be listed without a base activity for a moment (while it starts or ends).
        tasksInfo.firstOrNull { it.baseActivity != null }?.let {
            // Only a first guess: the dock overwrites it with what is really in front (DockService.markFrontApp).
            if (!frontKnown) {
                currentApp = taskKey(it.baseActivity!!.packageName, it.baseActivity!!.className)
                currentIsTerminal = currentApp == "io.github.mackdex.terminal"
            }
        }
        val getWindowingModeMethod =
            ActivityManager.RunningTaskInfo::class.java.getMethod("getWindowingMode")
        val appTasks = ArrayList<AppTask>()
        for (taskInfo in tasksInfo) {
            try {
                if (taskInfo.baseActivity == null || taskInfo.topActivity == null) continue
                //Exclude systemui, launcher and other system apps from the tasklist
                if (taskInfo.baseActivity!!.packageName.contains("com.android.systemui") || taskInfo.baseActivity!!.packageName.contains(
                        "com.google.android.packageinstaller"
                    ) || taskInfo.baseActivity!!.className == "com.android.quickstep.RecentsActivity"
                ) continue

                //Hack to save Dock settings activity from being excluded
                if (!(taskInfo.topActivity!!.className == "io.github.mackdex.activities.MainActivity" || taskInfo.topActivity!!.className == "io.github.mackdex.activities.DebugActivity" || taskInfo.topActivity!!.className == "io.github.mackdex.activities.MeetingActivity" || taskInfo.topActivity!!.className == "io.github.mackdex.activities.AccountActivity" || taskInfo.topActivity!!.className == "io.github.mackdex.activities.WorkBrowserActivity" || taskInfo.baseActivity!!.className.startsWith("io.github.mackdex.activities.") && taskInfo.baseActivity!!.className.endsWith("TerminalActivity")) && taskInfo.topActivity!!.packageName == getCurrentLauncher(
                        packageManager
                    )
                ) continue

                // Other home screen apps stay alive in the background; they are not apps
                // the user opened, so they do not belong in the dock.
                if (isOtherHomeApp(packageManager, taskInfo.baseActivity!!.packageName))
                    continue

                if (!taskInfo.isRunning)
                    continue

                appTasks.add(
                    AppTask(
                        taskInfo.id,
                        packageManager.getActivityInfo(taskInfo.topActivity!!, 0)
                            .loadLabel(packageManager).toString(),
                        taskInfo.baseActivity!!.className.let { c -> if (taskInfo.topActivity!!.packageName == "io.github.mackdex" && (c.endsWith("MeetingActivity") || c.endsWith("AccountActivity") || c.endsWith("WorkBrowserActivity"))) taskKey("io.github.mackdex", c) else taskInfo.topActivity!!.packageName },
                        packageManager.getActivityIcon(taskInfo.topActivity!!),
                        getWindowingModeMethod.invoke(taskInfo) as Int,
                        taskInfo.baseActivity!!.className
                    )
                )
            } catch (_: PackageManager.NameNotFoundException) {
            }
        }
        return appTasks
    }

    private var homePackages: Set<String>? = null

    private fun isOtherHomeApp(packageManager: PackageManager, candidate: String): Boolean {
        val known = homePackages ?: packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
        ).map { it.activityInfo.packageName }
            // Settings only registers a fallback home screen, and MackDex's own settings
            // screen is handled above.
            .filterNot { it == "com.android.settings" || it == "io.github.mackdex" }
            .toSet().also { homePackages = it }
        return candidate in known
    }

    fun getRecentTasks(context: Context, max: Int): ArrayList<AppTask> {
        val ignoredApps =
            listOf<String>(context.packageName, getCurrentLauncher(context.packageManager))
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val start = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val usageStats = usm.queryUsageStats(
            UsageStatsManager.INTERVAL_BEST, start, System.currentTimeMillis()
        ).sortedWith(compareByDescending { it.lastTimeUsed })
            .filterNot { ignoredApps.contains(it.packageName) }
        val appTasks = ArrayList<AppTask>()
        if (usageStats.isNotEmpty())
            currentApp = usageStats[0].packageName
        for (stat in usageStats) {
            val app = stat.packageName
            try {
                if (isLaunchable(context, app)) {
                    appTasks.add(
                        AppTask(
                            -1,
                            getPackageLabel(context, app),
                            app,
                            context.packageManager.getApplicationIcon(app)
                        )
                    )
                }
            } catch (_: PackageManager.NameNotFoundException) {
            }
            if (appTasks.size >= max) break
        }
        return appTasks
    }

    fun isSystemApp(context: Context, app: String): Boolean {
        return try {
            val appInfo = context.packageManager.getApplicationInfo(app, 0)
            appInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun isLaunchable(context: Context, app: String): Boolean {
        val resolveInfo = context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app), 0
        )
        return resolveInfo.isNotEmpty()
    }

    fun getPackageLabel(context: Context, packageName: String): String {
        try {
            val packageManager = context.packageManager
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            return packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: PackageManager.NameNotFoundException) {
        }
        return ""
    }

    fun getAppIcon(context: Context, app: String): Drawable {
        return try {
            context.packageManager.getApplicationIcon(app)
        } catch (_: PackageManager.NameNotFoundException) {
            AppCompatResources.getDrawable(context, android.R.drawable.sym_def_app_icon)!!
        }
    }

    fun makeLaunchBounds(
        context: Context, mode: String, dockHeight: Int, displayId: Int = Display.DEFAULT_DISPLAY
    ): Rect {
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        var left = 0
        var top = 0
        var right = 0
        var bottom = 0
        val bounds = DeviceUtils.getDisplayBounds(context, displayId)
        val deviceWidth = bounds.width()
        val deviceHeight = bounds.height()
        val statusBarHeight = DeviceUtils.getStatusBarHeight(context)
        val navHeight = DeviceUtils.getNavBarHeight(context)
        val usableHeight =
            if (DeviceUtils.shouldApplyNavbarFix()) deviceHeight - max(
                dockHeight,
                navHeight
            ) - statusBarHeight
            else deviceHeight - dockHeight - statusBarHeight
        val scaleFactor = sharedPreferences.getString("scale_factor", "1.0")!!.toFloat()
        when (mode) {
            "standard" -> {
                left = (deviceWidth / (5 * scaleFactor)).toInt()
                top = ((usableHeight + statusBarHeight) / (7 * scaleFactor)).toInt()
                right = deviceWidth - left
                bottom = usableHeight + dockHeight - top
            }

            "maximized" -> {
                right = deviceWidth
                bottom = usableHeight
            }

            "portrait" -> {
                left = deviceWidth / 3
                top = usableHeight / 15
                right = deviceWidth - left
                bottom = usableHeight + dockHeight - top
            }

            "tiled-left" -> {
                right = deviceWidth / 2
                bottom = usableHeight
            }

            "tiled-top" -> {
                right = deviceWidth
                bottom = (usableHeight + statusBarHeight) / 2
            }

            "tiled-right" -> {
                left = deviceWidth / 2
                right = deviceWidth
                bottom = usableHeight
            }

            "tiled-bottom" -> {
                right = deviceWidth
                top = (usableHeight + statusBarHeight) / 2
                bottom = usableHeight + statusBarHeight
            }
        }
        return Rect(left, top, right, bottom)
    }

    fun makeActivityOptions(
        context: Context, mode: String, dockHeight: Int, displayId: Int
    ): ActivityOptions {
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        val secondary = sharedPreferences.getBoolean("prefer_last_display", false)

        val display =
            if (displayId != Display.DEFAULT_DISPLAY)
                displayId
            else
                if (secondary)
                    DeviceUtils.getSecondaryDisplay(context).displayId
                else 0
        val options: ActivityOptions = ActivityOptions.makeBasic()

        val windowMode: Int
        if (mode == "fullscreen")
            windowMode = WINDOWING_MODE_FULLSCREEN
        else {
            windowMode = WINDOWING_MODE_FREEFORM
            options.launchBounds = makeLaunchBounds(
                context, mode, dockHeight, display
            )
        }
        options.launchDisplayId = display
        setLaunchWindowingMode(options, windowMode)
        return options
    }

    /**
     * setLaunchWindowingMode is a hidden API. Try the public lookup, then the declared one,
     * and if both fail launch with the system default instead of crashing the dock.
     * (Failures are logged here.)
     */
    private fun setLaunchWindowingMode(options: ActivityOptions, windowMode: Int) {
        val name = "setLaunchWindowingMode"
        val intType = Int::class.javaPrimitiveType
        try {
            ActivityOptions::class.java.getMethod(name, intType).invoke(options, windowMode)
            return
        } catch (e: ReflectiveOperationException) {
            Log.w("MackDex/Launch", "Public lookup of $name failed, trying declared", e)
        }
        try {
            ActivityOptions::class.java.getDeclaredMethod(name, intType)
                .apply { isAccessible = true }
                .invoke(options, windowMode)
        } catch (e: ReflectiveOperationException) {
            Log.e("MackDex/Launch", "Could not set windowing mode $windowMode; using system default", e)
        }
    }

    fun resizeTask(context: Context, mode: String, taskId: Int, dockHeight: Int) {
        if (taskId < 0) return
        val bounds = makeLaunchBounds(context, mode, dockHeight)
        DeviceUtils.runAsRoot(
            "am task resize " + taskId + " " + bounds.left + " " + bounds.top + " " + bounds.right + " " + bounds.bottom
        )
    }

    fun containsTask(apps: ArrayList<DockApp>, task: AppTask): Int {
        for (i in apps.indices) {
            if (apps[i].packageName == task.packageName) return i
        }
        return -1
    }

    fun isMediaNotification(notification: Notification) =
        notification.extras[Notification.EXTRA_TEMPLATE].toString() == "android.app.Notification\$MediaStyle"

    fun uninstallApp(context: Context, packageName: String) {
        if (isSystemApp(context, packageName))
            DeviceUtils.runAsRoot("pm uninstall --user 0 $packageName")
        else context.startActivity(
            Intent(
                Intent.ACTION_UNINSTALL_PACKAGE,
                "package:$packageName".toUri()
            )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /**
     * The icon of a notification action, or null when it has none that can be drawn. An action's
     * icon may be a resource, a bitmap or a file; asking the system to load it covers all three,
     * where looking the resource up by hand threw for every icon that was not a resource.
     */
    fun actionIcon(context: Context, action: android.app.Notification.Action): android.graphics.drawable.Drawable? = try {
        action.getIcon()?.loadDrawable(context)?.mutate()
    } catch (e: Exception) {
        null
    }
}
