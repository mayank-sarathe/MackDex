package io.github.mackdex.desktop

import android.content.SharedPreferences

/**
 * The desktop arrangements MackDex can switch between. Each one is the same parts
 * (launcher button, apps, tray, panels) placed differently.
 */
enum class ShellLayout(val id: String) {
    /** Top system bar plus a floating dock that holds only apps. */
    BAR_DOCK("bar_dock"),

    /** One bottom bar with the launcher button and apps in the middle. */
    CENTERED("centered"),

    /** One bottom bar with the launcher button and apps on the left. */
    CLASSIC("classic"),

    /** One bottom bar with the launcher button on the left and apps in the middle. */
    SHELF("shelf");

    /** Windows 11 and Windows 10: one bottom taskbar with the Windows tray and flyouts. */
    /** Flyouts (menus, toasts, notification list) use a flat dark panel: Windows or the ChromeOS shelf. */
    val hasPanels get() = isWindows || this == SHELF
    val isWindows get() = this == CENTERED || this == CLASSIC

    val hasTopBar get() = this == BAR_DOCK

    /** Whether the launcher button sits right next to the apps instead of at the screen edge. */
    val launcherWithApps get() = this == BAR_DOCK || this == CENTERED

    val centredApps get() = this == CENTERED || this == SHELF

    /** Whether the app drawer opens in the middle instead of at the left edge. */
    val centredDrawer get() = this == BAR_DOCK || this == CENTERED

    companion object {
        const val PREFERENCE = "shell_layout"

        fun from(prefs: SharedPreferences): ShellLayout {
            val id = prefs.getString(PREFERENCE, BAR_DOCK.id)
            return values().firstOrNull { it.id == id } ?: BAR_DOCK
        }
    }
}
