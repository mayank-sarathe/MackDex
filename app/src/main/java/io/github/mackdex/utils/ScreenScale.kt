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
 * The design is drawn for a tablet about 800 dp across its short side. A phone's short side is about 360 dp,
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

    private const val PHONE_DP = 360f
    private const val TABLET_DP = 800f
    private const val PHONE_FACTOR = 0.72f
    private const val MAX_FACTOR = 1.8f
    private const val CAST_BOOST = 1.25f

    /**
     * The automatic scale for a display whose short side is [shortSideDp] dp and [shortSideInches] inches wide.
     * Below a tablet's 800 dp the interface shrinks towards a phone's 360 dp; above it, it grows with the dp width
     * and, for a TV or monitor much bigger than any tablet, a little more for the distance it is watched from.
     */
    fun autoFactor(shortSideDp: Float, shortSideInches: Float = 0f): Float {
        val byDp = when {
            shortSideDp <= PHONE_DP -> PHONE_FACTOR
            shortSideDp < TABLET_DP -> PHONE_FACTOR + (1f - PHONE_FACTOR) * (shortSideDp - PHONE_DP) / (TABLET_DP - PHONE_DP)
            else -> (shortSideDp / TABLET_DP).coerceAtMost(1.6f)
        }
        val byDistance = if (shortSideInches > 10f) kotlin.math.sqrt(shortSideInches / 10f).coerceAtMost(1.5f) else 1f
        return (byDp * byDistance).coerceAtMost(MAX_FACTOR)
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
        val shortSideInches = if (m.ydpi > 0f && m.xdpi > 0f) min(m.widthPixels / m.xdpi, m.heightPixels / m.ydpi) else 0f
        var auto = autoFactor(shortSideDp, shortSideInches)
        // Casting: the TV repeats this screen at a smaller size and is watched from further away, so
        // the interface is made larger while it is connected.
        if (displayId == android.view.Display.DEFAULT_DISPLAY && DeviceUtils.isMirrorActive(base)) auto = (auto * CAST_BOOST).coerceAtMost(MAX_FACTOR)
        return auto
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
