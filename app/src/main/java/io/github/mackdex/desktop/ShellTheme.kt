package io.github.mackdex.desktop

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import androidx.preference.PreferenceManager
import io.github.mackdex.R

/**
 * How MackDex's own screens look, following the desktop arrangement that is active:
 * macOS for the bar-and-dock layout, Windows 11 / Windows 10 / ChromeOS for the three bottom bars.
 */
class ShellTheme private constructor(
    val overlay: Int,
    private val card: Int,
    private val stroke: Int,
    private val divider: Int,
    private val outerRadiusDp: Float,
    private val innerRadiusDp: Float,
    private val gapDp: Float,
    private val grouped: Boolean,
    val tile: Tile
) {
    /** How the icon of a main-list row is drawn. */
    enum class Tile { COLOURED_SQUARE, ACCENT_GLYPH, TONAL_CIRCLE }

    /** The colour of a card in this layout, for custom chrome that has to match the settings rows. */
    val surface: Int get() = card
    /** Corner radius of a dialog or menu card, in dp (matches the MackDialog styles). */
    val dialogRadiusDp: Float get() = when (tile) { Tile.COLOURED_SQUARE -> 14f; Tile.TONAL_CIRCLE -> 28f; else -> if (outerRadiusDp == 0f) 0f else 8f }
    /** A hairline for the edge of a menu card; 0 when the layout draws none. */
    val hairline: Int get() = if (stroke != 0) stroke else 0x24FFFFFF

    fun marginPx(context: Context) = (14 * context.resources.displayMetrics.density).toInt()
    fun gapPx(context: Context) = (gapDp * context.resources.displayMetrics.density).toInt()

    /** The card behind one row; first and last rows of a group get the outer corners. */
    fun rowBackground(context: Context, first: Boolean, last: Boolean): LayerDrawable {
        val d = context.resources.displayMetrics.density
        val outer = outerRadiusDp * d
        val inner = if (grouped) innerRadiusDp * d else outer
        val top = if (!grouped || first) outer else inner
        val bottom = if (!grouped || last) outer else inner
        val shape = GradientDrawable().apply {
            setColor(card)
            cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
            if (stroke != 0) setStroke(d.toInt().coerceAtLeast(1), stroke)
        }
        val layers = LayerDrawable(arrayOf(shape))
        if (divider != 0 && grouped && !last) {
            val line = GradientDrawable().apply { setColor(divider) }
            val index = layers.addLayer(line)
            layers.setLayerGravity(index, android.view.Gravity.BOTTOM)
            layers.setLayerHeight(index, d.toInt().coerceAtLeast(1))
            layers.setLayerInset(index, (16 * d).toInt(), 0, 0, 0)
        }
        return layers
    }

    fun accent(context: Context): Int {
        val a = context.obtainStyledAttributes(overlay, intArrayOf(androidx.appcompat.R.attr.colorPrimary))
        return a.getColor(0, Color.WHITE).also { a.recycle() }
    }

    fun tileTint(context: Context) = ColorStateList.valueOf(accent(context))

    companion object {
        private val MAC = ShellTheme(
            R.style.ShellOverlay_Mac, 0xFF2C2C2E.toInt(), 0, 0xFF3F3F42.toInt(), 10f, 10f, 0f, true, Tile.COLOURED_SQUARE
        )
        private val WIN11 = ShellTheme(
            R.style.ShellOverlay_Win11, 0xFF2B2B2B.toInt(), 0xFF3A3A3A.toInt(), 0, 6f, 6f, 3f, false, Tile.ACCENT_GLYPH
        )
        private val WIN10 = ShellTheme(
            R.style.ShellOverlay_Win10, 0xFF2D2D30.toInt(), 0, 0, 0f, 0f, 2f, false, Tile.ACCENT_GLYPH
        )
        private val CHROMEOS = ShellTheme(
            R.style.ShellOverlay_ChromeOS, 0xFF303134.toInt(), 0, 0, 24f, 6f, 2f, true, Tile.TONAL_CIRCLE
        )

        fun of(layout: ShellLayout) = when (layout) {
            ShellLayout.BAR_DOCK -> MAC
            ShellLayout.CENTERED -> WIN11
            ShellLayout.CLASSIC -> WIN10
            ShellLayout.SHELF -> CHROMEOS
        }

        fun current(context: Context) =
            of(ShellLayout.from(PreferenceManager.getDefaultSharedPreferences(context)))
    }
}
