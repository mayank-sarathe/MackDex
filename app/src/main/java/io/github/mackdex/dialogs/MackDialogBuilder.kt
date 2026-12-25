package io.github.mackdex.dialogs

import android.content.Context
import android.content.res.ColorStateList
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable

/**
 * The dialog builder of every Material dialog in MackDex. It is MaterialAlertDialogBuilder with one difference: the
 * dialog's own background, which takes its corners from the active layout (see MackDialog.* in themes.xml), also gets
 * a one-pixel outline in the layout's outline colour. Material draws that background itself and has no theme attribute
 * for a stroke, so the stroke is added here, in one place, and the call sites only name this class.
 *
 * The dialogs that are not built by Material (the settings pages' list dialogs and the AppCompat ones) get the same
 * outline from the windowBackground of DialogTheme.
 */
open class MackDialogBuilder(context: Context, overrideThemeResId: Int = 0) :
    MaterialAlertDialogBuilder(context, overrideThemeResId) {
    init {
        val themed = this.context
        // The same background MaterialAlertDialogBuilder would build, with a stroke.
        val shape = MaterialShapeDrawable(
            themed, null, androidx.appcompat.R.attr.alertDialogStyle,
            com.google.android.material.R.style.MaterialAlertDialog_MaterialComponents
        )
        shape.initializeElevationOverlay(themed)
        shape.fillColor = ColorStateList.valueOf(
            MaterialColors.getColor(themed, com.google.android.material.R.attr.colorSurface, "MackDialogBuilder")
        )
        shape.setStroke(
            themed.resources.displayMetrics.density,
            MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOutline, "MackDialogBuilder")
        )
        setBackground(shape)
    }
}
