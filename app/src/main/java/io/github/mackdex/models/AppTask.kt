package io.github.mackdex.models

import android.graphics.drawable.Drawable
const val WINDOWING_MODE_FULLSCREEN = 1
const val WINDOWING_MODE_FREEFORM = 5
class AppTask(val id: Int, label: String, packageName: String, icon: Drawable, val windowingMode: Int = -1, val activityClass: String = "") : App(label, packageName, icon) {
    /** One of MackDex's own terminal windows: it belongs under the Terminal icon, not under a MackDex entry. */
    val isTerminalWindow get() = packageName == "io.github.mackdex" && activityClass.endsWith("TerminalActivity")
}
