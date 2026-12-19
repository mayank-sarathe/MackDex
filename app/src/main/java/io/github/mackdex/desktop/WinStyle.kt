package io.github.mackdex.desktop

import io.github.mackdex.R

/** The drawables and accent colour of the Windows flyouts, which differ between 11 (rounded, cyan) and 10 (flat, blue). */
class WinStyle(layout: ShellLayout) {
    private val win10 = layout == ShellLayout.CLASSIC
    private val chrome = layout == ShellLayout.SHELF
    val panel get() = if (chrome) R.drawable.chrome_panel_bg else if (win10) R.drawable.win10_panel_bg else R.drawable.win_panel_bg
    val card get() = if (chrome) R.drawable.chrome_card_bg else if (win10) R.drawable.win10_card_bg else R.drawable.win_card_bg
    val tileOn get() = if (win10) R.drawable.win10_tile_on else R.drawable.win_tile_on
    val tileOff get() = if (win10) R.drawable.win10_tile_off else R.drawable.win_tile_off
    val accent get() = if (chrome) 0xFF8AB4F8.toInt() else if (win10) 0xFF0078D7.toInt() else 0xFF4CC2FF.toInt()
    /** Text on a lit tile: black on Windows 11's light cyan, white on Windows 10's deep blue. */
    val onTile get() = if (win10) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    val onTileSub get() = if (win10) 0xCCFFFFFF.toInt() else 0xCC000000.toInt()
}
