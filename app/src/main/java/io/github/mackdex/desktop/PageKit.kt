package io.github.mackdex.desktop

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.preference.PreferenceManager
import io.github.mackdex.utils.Utils

/**
 * Building blocks for MackDex's own pages (Meetings, Termux link, Helper), drawn in the design language of the layout
 * in use, the same as Account and Settings: macOS System Settings (soft grouped cards, red accent), Windows 11
 * (cards with a hairline, accent blue), Windows 10 (flat squares) and ChromeOS (very round tonal surfaces, pill buttons).
 */
class PageKit(private val activity: Activity) {
    class Look(
        val bg: Int, val surface: Int, val stroke: Int, val radius: Int, val control: Int,
        val accent: Int, val onAccent: Int, val flat: Boolean = false
    )

    private val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
    val shell = ShellLayout.from(prefs)
    val look: Look = WinStyle(shell).let { win ->
        when (shell) {
            ShellLayout.BAR_DOCK -> Look(0xFF1E1E1E.toInt(), 0xFF2C2C2E.toInt(), 0x24FFFFFF, 10, 7, 0xFFFF453A.toInt(), Color.WHITE)
            ShellLayout.CLASSIC -> Look(0xFF1F1F1F.toInt(), 0xFF2D2D2D.toInt(), 0, 0, 0, win.accent, Color.WHITE, flat = true)
            ShellLayout.SHELF -> Look(0xFF202124.toInt(), 0xFF303134.toInt(), 0, 22, 100, win.accent, 0xFF202124.toInt())
            else -> Look(0xFF202020.toInt(), 0xFF2B2B2B.toInt(), 0xFF383838.toInt(), 8, 4, win.accent, Color.BLACK)
        }
    }
    val accent get() = look.accent
    val ok = 0xFF30D158.toInt()
    val warn = 0xFFFF9F0A.toInt()

    fun dp(v: Int) = Utils.dpToPx(activity, v)

    fun shape(color: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != 0) setStroke(dp(1), stroke)
    }

    /** The page: dark surface, a large title, and a centred column that stays a comfortable width on a wide window. */
    fun page(title: String, subtitle: String? = null): Pair<View, LinearLayout> {
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(44), dp(20), dp(32))
        }
        column.addView(text(title, 28f, bold = true).apply { setPadding(dp(4), 0, 0, 0) })
        if (subtitle != null) column.addView(text(subtitle, 14f, 0xFF9A9AA0.toInt()).apply { setPadding(dp(4), dp(4), dp(4), dp(6)) })
        val capped = object : FrameLayout(activity) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(w), dp(680)), MeasureSpec.EXACTLY), h)
            }
        }.apply { addView(column, FrameLayout.LayoutParams(-1, -2)) }
        val scroll = PageScroll(activity).apply {
            setBackgroundColor(look.bg); isFillViewport = true; isVerticalScrollBarEnabled = false
            addView(capped, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))
        }
        return scroll to column
    }

    /**
     * A page scroller that opens at the top and stays there until the person scrolls, touches or presses a key.
     * Android otherwise scrolls a ScrollView to whichever child first takes focus (a button far down the page) and a
     * page that rebuilds its cards would carry that jump with it.
     */
    class PageScroll(activity: Activity) : ScrollView(activity) {
        private var engaged = false
        private var shownAt = 0L
        override fun onAttachedToWindow() { super.onAttachedToWindow(); shownAt = android.os.SystemClock.uptimeMillis() }
        // Tab and D-pad moves go through the focus system and may never pass through this view's key handling, so a
        // short window after the page opens covers the automatic first-focus jump; after it, focus always scrolls.
        override fun requestChildRectangleOnScreen(child: View, rectangle: android.graphics.Rect, immediate: Boolean) =
            if (engaged || android.os.SystemClock.uptimeMillis() - shownAt > 700) super.requestChildRectangleOnScreen(child, rectangle, immediate) else false
        override fun onTouchEvent(ev: android.view.MotionEvent): Boolean { engaged = true; return super.onTouchEvent(ev) }
        override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean { engaged = true; return super.onInterceptTouchEvent(ev) }
        override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean { engaged = true; return super.dispatchGenericMotionEvent(ev) }
        override fun dispatchKeyEvent(ev: android.view.KeyEvent): Boolean { engaged = true; return super.dispatchKeyEvent(ev) }
    }

    fun text(s: CharSequence, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(activity).apply {
        text = s; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    /** A small grey caption above a group, as in the Settings lists. */
    fun heading(s: String) = text(s.uppercase(), 12f, 0xFF9A9AA0.toInt(), true).apply { setPadding(dp(6), dp(22), 0, dp(6)) }

    /** A rounded card, the surface every group sits on. */
    fun card(): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = shape(look.surface, look.radius, look.stroke)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
    }

    /** The coloured tile or round badge that leads a row; [glyph] is a short symbol such as a tick. */
    fun tile(glyph: String, color: Int, size: Int = 36): View = TextView(activity).apply {
        gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, size * 0.5f)
        setTypeface(typeface, Typeface.BOLD)
        paintTile(this, glyph, color)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginEnd = dp(14) }
    }

    /** Draws (or redraws) a tile for [glyph] in [color], in the style of the layout. */
    fun paintTile(v: TextView, glyph: String, color: Int) {
        v.text = glyph
        when (shell) {
            ShellLayout.SHELF -> { v.setTextColor(color); v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor((color and 0x00FFFFFF) or 0x33000000) } }
            ShellLayout.BAR_DOCK -> { v.setTextColor(Color.WHITE); v.background = shape(color, 9) }
            else -> { v.setTextColor(color); v.background = shape((color and 0x00FFFFFF) or 0x26000000, if (look.flat) 0 else 8) }
        }
    }

    /** A card with a leading tile, a title and a line of detail; further views (buttons) are added below. */
    fun step(glyph: String, color: Int, title: String, detail: String?): LinearLayout = card().apply {
        val head = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(tile(glyph, color))
        val words = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        words.addView(text(title, 16f, bold = true))
        if (!detail.isNullOrEmpty()) words.addView(text(detail, 13.5f, 0xFFB4B4B9.toInt()).apply { setPadding(0, dp(2), 0, 0) })
        head.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        addView(head)
    }

    fun button(label: String, filled: Boolean = false, onClick: () -> Unit) = TextView(activity).apply {
        text = label; gravity = Gravity.CENTER
        setTextColor(if (filled) look.onAccent else accent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(20), dp(10), dp(20), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(look.control).toFloat()
            if (filled) setColor(accent) else { setColor(0x00000000); setStroke(dp(1), if (look.flat) 0xFF8A8A8E.toInt() else accent) }
        }
        foreground = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, GradientDrawable().apply { cornerRadius = dp(look.control).toFloat(); setColor(Color.WHITE) })
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10); marginEnd = dp(8) }
    }

    /** Buttons side by side; wraps to the width of the card. */
    fun buttons(vararg b: View): LinearLayout = object : LinearLayout(activity) {
        // In a narrow window the buttons stack instead of squeezing the labels into single letters.
        override fun onMeasure(w: Int, h: Int) {
            orientation = HORIZONTAL
            super.onMeasure(w, h)
            val need = (0 until childCount).sumOf { val c = getChildAt(it); c.measuredWidth + ((c.layoutParams as? MarginLayoutParams)?.let { m -> m.marginStart + m.marginEnd } ?: 0) }
            val widest = (0 until childCount).maxOfOrNull { getChildAt(it).measuredWidth } ?: 0
            if (MeasureSpec.getSize(w) in 1 until need + 1 && childCount > 1 || (0 until childCount).any { (getChildAt(it) as? TextView)?.lineCount ?: 1 > 1 }) {
                orientation = VERTICAL
                super.onMeasure(w, h)
            }
        }
    }.apply { b.forEach { addView(it) } }

    fun input(hint: String): android.widget.EditText = android.widget.EditText(activity).apply {
        this.hint = hint; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(0xFF6E6E73.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = shape(look.bg, look.radius.coerceAtLeast(0), 0xFF444448.toInt())
    }
}
