package io.github.mackdex.utils

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Makes MackDex's own screens (top bar, dock, taskbar, menus, window buttons, panels) fit the display they are on.
 *
 * The design is drawn for a tablet about 500 to 720 dp across its short side. A phone's short side is about 360 dp,
 * so the same bar and dock would take a third of the screen; a TV or monitor is often 1000 dp or more, where the
 * same bar is a thin strip far from the viewer. The scale is worked out from the display's short side in dp, which does
 * not change when the screen turns, and applied by giving the views a context with a different density, so every dp
 * and sp in every layout follows it with no change to the layouts themselves.
 *
 * The person can override it in Settings, Appearance, "Interface size".
 */
object ScreenScale {
    const val PREF = "ui_scale"
    const val AUTO = "auto"

    private const val PHONE_MIN_DP = 320f
    private const val TABLET_FROM_DP = 500f
    private const val LARGE_FROM_DP = 720f
    private const val PHONE_FACTOR = 0.70f
    private const val MAX_FACTOR = 1.6f

    /** The automatic scale for a display whose short side is [shortSideDp] dp wide. */
    fun autoFactor(shortSideDp: Float): Float = when {
        shortSideDp <= PHONE_MIN_DP -> PHONE_FACTOR
        shortSideDp < TABLET_FROM_DP ->
            PHONE_FACTOR + (1f - PHONE_FACTOR) * (shortSideDp - PHONE_MIN_DP) / (TABLET_FROM_DP - PHONE_MIN_DP)
        shortSideDp <= LARGE_FROM_DP -> 1f
        else -> (shortSideDp / LARGE_FROM_DP).coerceAtMost(MAX_FACTOR)
    }

    private fun metricsOf(base: Context, displayId: Int): DisplayMetrics {
        val metrics = DisplayMetrics()
        try {
            val dm = base.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            dm.getDisplay(displayId)?.getRealMetrics(metrics)
        } catch (_: Exception) {
        }
        if (metrics.widthPixels == 0 || metrics.densityDpi == 0) return base.resources.displayMetrics
        return metrics
    }

    /** The scale to use on display [displayId]: the person's choice, or the automatic one. */
    fun factor(base: Context, prefs: SharedPreferences, displayId: Int): Float {
        val choice = prefs.getString(PREF, AUTO) ?: AUTO
        choice.toFloatOrNull()?.let { return it.coerceIn(0.5f, 2f) }
        val m = metricsOf(base, displayId)
        val shortSideDp = min(m.widthPixels, m.heightPixels) / (m.densityDpi / 160f)
        return autoFactor(shortSideDp)
    }

    /** [base] with its density changed by the scale for [displayId]; [base] itself when no change is needed. */
    fun wrap(base: Context, prefs: SharedPreferences, displayId: Int): Context {
        val factor = factor(base, prefs, displayId)
        val m = metricsOf(base, displayId)
        val dpi = (m.densityDpi * factor).roundToInt().coerceAtLeast(60)
        if (dpi == base.resources.configuration.densityDpi) return base
        val config = Configuration(base.resources.configuration)
        config.densityDpi = dpi
        val widthPx = if (config.orientation == Configuration.ORIENTATION_PORTRAIT) min(m.widthPixels, m.heightPixels)
        else maxOf(m.widthPixels, m.heightPixels)
        val heightPx = if (config.orientation == Configuration.ORIENTATION_PORTRAIT) maxOf(m.widthPixels, m.heightPixels)
        else min(m.widthPixels, m.heightPixels)
        config.screenWidthDp = (widthPx * 160f / dpi).toInt()
        config.screenHeightDp = (heightPx * 160f / dpi).toInt()
        config.smallestScreenWidthDp = min(config.screenWidthDp, config.screenHeightDp)
        return base.createConfigurationContext(config)
    }

    /** Changes whenever the scale for [displayId] would change, so callers can tell when to rebuild. */
    fun key(base: Context, prefs: SharedPreferences, displayId: Int): Int =
        (factor(base, prefs, displayId) * 100).roundToInt()
}
