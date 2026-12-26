package io.github.mackdex.activities

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.desktop.ShellLayout
import io.github.mackdex.desktop.WinStyle
import io.github.mackdex.utils.Utils
import java.io.File

/**
 * Account, About and Contact in one place, dressed in the design language of the layout in use:
 * macOS System Settings (grouped lists, segmented tabs), Windows 11 Settings (cards, underlined
 * pivots), Windows 10 Settings (flat squares) and ChromeOS (rounded tonal surfaces, pill tabs).
 * Account is the user's profile, kept on the device. About credits the creator. Contact sends a
 * report as a GitHub issue, so no email address is ever shown or needed.
 */
class AccountActivity : AppCompatActivity() {
    private enum class Tabs { SEGMENT, UNDERLINE, PILL }

    /** The look of one desktop: surfaces, corner radii and how the tabs are drawn. */
    private class Look(
        val bg: Int, val surface: Int, val stroke: Int, val radius: Int, val control: Int,
        val accent: Int, val onAccent: Int, val tabs: Tabs, val hair: Int, val flat: Boolean = false
    )

    private val prefs by lazy { PreferenceManager.getDefaultSharedPreferences(this) }
    private val layoutKind by lazy { ShellLayout.from(prefs) }
    private val look by lazy {
        val win = WinStyle(layoutKind)
        when (layoutKind) {
            ShellLayout.BAR_DOCK -> Look(0xFF1E1E1E.toInt(), 0xFF2C2C2E.toInt(), 0, 10, 7, 0xFFFF453A.toInt(), Color.WHITE, Tabs.SEGMENT, 0x1FFFFFFF)
            ShellLayout.CLASSIC -> Look(0xFF1F1F1F.toInt(), 0xFF2D2D2D.toInt(), 0, 0, 0, win.accent, Color.WHITE, Tabs.UNDERLINE, 0x00000000, flat = true)
            ShellLayout.SHELF -> Look(0xFF202124.toInt(), 0xFF303134.toInt(), 0, 22, 100, win.accent, 0xFF202124.toInt(), Tabs.PILL, 0x14FFFFFF)
            else -> Look(0xFF202020.toInt(), 0xFF2B2B2B.toInt(), 0xFF383838.toInt(), 8, 4, win.accent, Color.BLACK, Tabs.UNDERLINE, 0x14FFFFFF)
        }
    }
    private val accent get() = look.accent
    private lateinit var content: LinearLayout
    private lateinit var tabs: LinearLayout
    private var tab = 0
    private var contactType = 0
    // Only MackDex itself may ask for the welcome pages: the window can be opened by other apps
    // (the shell needs that to move it), and one of them must not be able to mark them as seen.
    private val welcome by lazy { intent.getBooleanExtra(EXTRA_WELCOME, false) && io.github.mackdex.utils.DeviceUtils.startedByMackDex(this) }
    private var welcomePage = 0

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && saveAvatar(uri)) showTab(0)
    }

    private fun dp(v: Int) = Utils.dpToPx(this, v)

    /** The tab comes as a number from the shell and as text from the Settings entry. */
    private fun tabOf(i: Intent) = (i.extras?.get(EXTRA_TAB)?.toString()?.toIntOrNull() ?: 0).coerceIn(0, 4)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.acct_tab_account)
        supportActionBar?.hide()
        tab = tabOf(intent)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(look.bg) }
        tabs = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(30), dp(16), dp(10)) }
        root.addView(tabs, LinearLayout.LayoutParams(-1, -2))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(32)) }
        // Keep the page a comfortable reading width, centred, however wide the window is.
        val column = object : FrameLayout(this) {
            override fun onMeasure(w: Int, h: Int) {
                val cap = MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(w), dp(if (welcome) 880 else 640)), MeasureSpec.EXACTLY)
                super.onMeasure(cap, h)
            }
        }.apply { addView(content, FrameLayout.LayoutParams(-1, -2)) }
        root.addView(ScrollView(this).apply {
            isFillViewport = true; isVerticalScrollBarEnabled = false
            addView(column, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        if (welcome) {
            prefs.edit { putBoolean(WELCOME_SHOWN, true) }
            tabs.visibility = View.GONE
            root.addView(buildWelcomeFooter(), LinearLayout.LayoutParams(-1, -2))
            welcomeSteps()
        } else showTab(tab)
        setContentView(root)
    }

    // ---------------------------------------------------------------- welcome

    private lateinit var footerNext: TextView
    private lateinit var footerDots: LinearLayout

    private fun buildWelcomeFooter(): View {
        val bar = FrameLayout(this).apply { setBackgroundColor(look.bg); setPadding(dp(24), dp(10), dp(24), dp(84)) }
        footerDots = LinearLayout(this).apply { gravity = Gravity.CENTER }
        bar.addView(footerDots, FrameLayout.LayoutParams(-2, dp(40), Gravity.CENTER))
        footerNext = button(getString(R.string.welcome_next), true) {
            if (welcomePage == 0) { welcomePage = 1; welcomeSteps() } else finish()
        }
        bar.addView(footerNext, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
        return bar
    }

    /** Two cards side by side, as many rows as needed, so a page fits on one screen. */
    private fun grid(cards: List<View>): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        cards.chunked(2).forEach { pair ->
            val line = LinearLayout(this@AccountActivity)
            pair.forEachIndexed { i, c ->
                line.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) marginEnd = dp(5); if (i == 1) marginStart = dp(5) })
            }
            if (pair.size == 1) line.addView(View(this@AccountActivity), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(5) })
            addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
    }

    private fun card(icon: Int, tint: Int, title: String, sub: String?, onClick: (() -> Unit)? = null): View =
        row(icon, tint, title, sub, onClick != null, onClick).apply {
            background = shape(look.surface, look.radius, look.stroke)
            minimumHeight = dp(64)
        }

    private fun welcomeSteps() {
        content.removeAllViews()
        if (welcomePage == 0) {
            content.addView(text(getString(R.string.welcome_title), 26f, bold = true).apply { setPadding(dp(4), dp(36), 0, 0) })
            content.addView(text(getString(R.string.welcome_intro), 14f, 0xFFC4C4C8.toInt()).apply { setPadding(dp(4), dp(4), dp(4), 0) })
            // The creator, with his photo.
            val me = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(16))
                background = shape(look.surface, look.radius, look.stroke)
            }
            me.addView(ImageView(this).apply {
                setImageResource(R.drawable.default_profile); scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF111113.toInt()) }
                clipToOutline = true
            }, LinearLayout.LayoutParams(dp(84), dp(84)).apply { marginEnd = dp(18) })
            val who = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            who.addView(text(getString(R.string.about_creator), 12f, 0xFF9A9AA0.toInt(), true))
            who.addView(text(getString(R.string.about_creator_name), 22f, bold = true))
            who.addView(text(getString(R.string.about_creator_alias), 12.5f, 0xFF9A9AA0.toInt()))
            who.addView(text(getString(R.string.about_blurb), 13f, 0xFFC4C4C8.toInt()).apply { setPadding(0, dp(6), 0, 0) })
            me.addView(who, LinearLayout.LayoutParams(0, -2, 1f))
            content.addView(me, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

            content.addView(text(getString(R.string.about_support), 12f, 0xFF9A9AA0.toInt(), true).apply { setPadding(dp(6), dp(18), 0, 0) })
            val cards = mutableListOf<View>(
                card(R.drawable.ic_star_small, 0xFFE0A100.toInt(), getString(R.string.about_star), "github.com/mayank-sarathe/MackDex") { open("https://github.com/mayank-sarathe/MackDex") }
            )
            if (DISCORD_URL.isNotEmpty()) cards += card(R.drawable.ic_discord, 0xFF5865F2.toInt(), getString(R.string.about_discord), getString(R.string.about_discord_sub)) { open(DISCORD_URL) }
            cards += card(R.drawable.ic_github, 0xFF24292F.toInt(), "GitHub", "@mayank-sarathe") { open("https://github.com/mayank-sarathe") }
            cards += card(R.drawable.ic_instagram, 0xFFD62976.toInt(), "Instagram", "@dynamic_mack") { open("https://www.instagram.com/dynamic_mack") }
            cards += card(R.drawable.ic_linkedin, 0xFF0A66C2.toInt(), "LinkedIn", "Mayank Sarathe") { open("https://www.linkedin.com/in/mayank-sarathe") }
            cards += if (DONATE_URL.isNotEmpty()) card(R.drawable.ic_heart_small, 0xFFE5484D.toInt(), getString(R.string.about_donate), getString(R.string.support_donate_sub)) { open(DONATE_URL) }
            else card(R.drawable.ic_heart_small, 0xFFE5484D.toInt(), getString(R.string.support_share), getString(R.string.support_share_sub)) { share() }
            content.addView(grid(cards))
        } else {
            content.addView(text(getString(R.string.welcome_guide_title), 26f, bold = true).apply { setPadding(dp(4), dp(36), 0, 0) })
            content.addView(text(getString(R.string.welcome_guide_intro), 14f, 0xFFC4C4C8.toInt()).apply { setPadding(dp(4), dp(4), dp(4), 0) })
            val g = 0xFF3A3A3E.toInt()
            content.addView(grid(listOf(
                card(R.drawable.ic_desktop, g, getString(R.string.guide_rightclick), getString(R.string.guide_rightclick_sub)),
                card(R.drawable.ic_apps_menu, g, getString(R.string.guide_menu), getString(R.string.guide_menu_sub)),
                card(R.drawable.ic_layouts, g, getString(R.string.guide_layout), getString(R.string.guide_layout_sub)),
                card(R.drawable.ic_widgets, g, getString(R.string.guide_widgets), getString(R.string.guide_widgets_sub)),
                card(R.drawable.ic_search, g, "Ctrl / Cmd + Space", getString(R.string.guide_k_search)),
                card(R.drawable.ic_task_view, g, "Win + Tab  or  F3", getString(R.string.guide_k_taskview)),
                card(R.drawable.ic_recents, g, "Alt + Tab", getString(R.string.guide_k_switch)),
                card(R.drawable.ic_control_centre, g, "Win + A  ·  Win + N", getString(R.string.guide_k_quick)),
                card(R.drawable.ic_maximized, g, getString(R.string.guide_hold), getString(R.string.guide_k_snap)),
                card(R.drawable.ic_support_heart, 0xFF3A3A3E.toInt(), getString(R.string.support_mackdex), getString(R.string.guide_heart_sub))
            )))
            content.addView(text(getString(R.string.guide_more), 12f, 0xFF77777C.toInt()).apply { setPadding(dp(6), dp(16), dp(6), 0) })
        }
        footerNext.text = getString(if (welcomePage == 0) R.string.welcome_next else R.string.welcome_done)
        footerDots.removeAllViews()
        repeat(2) { i ->
            footerDots.addView(View(this).apply {
                background = shape(if (i == welcomePage) accent else 0xFF55555A.toInt(), 100)
            }, LinearLayout.LayoutParams(dp(if (i == welcomePage) 18 else 8), dp(8)).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
    }

    // ---------------------------------------------------------------- Support

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.support_share_text))
        try { startActivity(Intent.createChooser(send, getString(R.string.support_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    private fun buildSupport() {
        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        hero.addView(ImageView(this).apply { setImageResource(R.drawable.ic_support_heart) }, LinearLayout.LayoutParams(dp(64), dp(64)))
        hero.addView(text(getString(R.string.support_title), 24f, bold = true).apply { setPadding(0, dp(10), 0, 0) })
        hero.addView(text(getString(R.string.support_lead), 14f, 0xFFC4C4C8.toInt()).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(8), dp(8), 0) })
        centerKids(hero)
        content.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val free = mutableListOf<View>(
            row(R.drawable.ic_star_small, 0xFFE0A100.toInt(), getString(R.string.about_star), getString(R.string.support_star_sub), true) { open("https://github.com/mayank-sarathe/MackDex") }
        )
        if (DISCORD_URL.isNotEmpty()) free += row(R.drawable.ic_discord, 0xFF5865F2.toInt(), getString(R.string.about_discord), getString(R.string.about_discord_sub), true) { open(DISCORD_URL) }
        free += row(R.drawable.ic_heart_small, 0xFFE5484D.toInt(), getString(R.string.support_share), getString(R.string.support_share_sub), true) { share() }
        free += row(R.drawable.ic_info, 0xFF3A3A3E.toInt(), getString(R.string.support_feedback), getString(R.string.support_feedback_sub), true) { showTab(2) }
        addGroup(group(*free.toTypedArray()), getString(R.string.support_free))

        addGroup(group(
            row(R.drawable.ic_instagram, 0xFFD62976.toInt(), "Instagram", "@dynamic_mack", true) { open("https://www.instagram.com/dynamic_mack") },
            row(R.drawable.ic_linkedin, 0xFF0A66C2.toInt(), "LinkedIn", "Mayank Sarathe", true) { open("https://www.linkedin.com/in/mayank-sarathe") }
        ), getString(R.string.support_follow))

        val money = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(16)) }
        money.addView(text(getString(R.string.support_money), 13.5f, 0xFFC4C4C8.toInt()))
        if (DONATE_URL.isNotEmpty()) money.addView(button(getString(R.string.about_donate), true) { open(DONATE_URL) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        else money.addView(text(getString(R.string.support_soon), 12.5f, 0xFF9A9AA0.toInt()).apply { setPadding(0, dp(10), 0, 0) })
        addGroup(group(money), getString(R.string.support_donate_title))
        content.addView(text(getString(R.string.support_thanks), 12f, 0xFF77777C.toInt()).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(20), dp(8), 0) },
            LinearLayout.LayoutParams(-1, -2))
    }

    // ---------------------------------------------------------------- building blocks

    private fun text(s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun shape(color: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != 0) setStroke(dp(1), stroke)
    }

    /** A rounded group of rows, the building block of every page. */
    private fun group(vararg rows: View): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(look.surface, look.radius, look.stroke)
            clipToOutline = true
            if (look.flat) setPadding(0, 0, 0, 0)
        }
        rows.forEachIndexed { i, row ->
            if (i > 0 && !look.flat) box.addView(View(this).apply { setBackgroundColor(look.hair) },
                LinearLayout.LayoutParams(-1, dp(1)).apply { marginStart = dp(16) })
            if (i > 0 && look.flat) box.addView(View(this).apply { setBackgroundColor(look.bg) }, LinearLayout.LayoutParams(-1, dp(2)))
            box.addView(row)
        }
        return box
    }

    private fun addGroup(g: View, label: String? = null) {
        if (label != null) content.addView(text(label, 12f, 0xFF9A9AA0.toInt(), true).apply {
            setPadding(dp(6), dp(22), 0, dp(8))
            if (layoutKind == ShellLayout.BAR_DOCK) isAllCaps = false
        })
        content.addView(g, LinearLayout.LayoutParams(-1, -2).apply { if (label == null) topMargin = dp(16) })
    }

    private fun tile(icon: Int, color: Int): View = FrameLayout(this).apply {
        val flatTile = layoutKind == ShellLayout.CENTERED || layoutKind == ShellLayout.CLASSIC
        background = if (flatTile) null else shape(color, if (layoutKind == ShellLayout.SHELF) 17 else 8)
        addView(ImageView(this@AccountActivity).apply {
            setImageResource(icon)
            if (flatTile) setColorFilter(Color.WHITE)
            val p = if (flatTile) dp(4) else dp(7); setPadding(p, p, p, p)
        }, FrameLayout.LayoutParams(-1, -1))
    }

    /** One line of a group: icon tile, title and subtitle, and a chevron when it opens something. */
    private fun row(icon: Int? = null, tint: Int = 0, title: String, sub: String? = null, chevron: Boolean = false, onClick: (() -> Unit)? = null): LinearLayout =
        LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(14), dp(12))
            minimumHeight = dp(56)
            if (icon != null) addView(tile(icon, tint), LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(14) })
            val label = LinearLayout(this@AccountActivity).apply { orientation = LinearLayout.VERTICAL }
            label.addView(text(title, 15f))
            if (sub != null) label.addView(text(sub, 12.5f, 0xFF9A9AA0.toInt()).apply { setPadding(0, dp(1), 0, 0) })
            addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            if (chevron) addView(ImageView(this@AccountActivity).apply {
                setImageResource(R.drawable.ic_chevron_right); setColorFilter(0xFF8A8A8E.toInt())
            }, LinearLayout.LayoutParams(dp(18), dp(18)))
            if (onClick != null) { isClickable = true; setOnClickListener { onClick() }
                foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, android.graphics.drawable.ColorDrawable(Color.WHITE)) }
        }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label; gravity = Gravity.CENTER
        setTextColor(if (filled) look.onAccent else accent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(20), dp(10), dp(20), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(look.control).toFloat()
            if (filled) setColor(accent) else { setColor(0x00000000); setStroke(dp(1), if (look.flat) 0xFF8A8A8E.toInt() else accent) }
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** A settings line with the label on the left and an input on the right. */
    private fun fieldRow(label: String, hint: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT, icon: Int? = null, onChange: (String) -> Unit): LinearLayout =
        row(icon, 0xFF3A3A3E.toInt(), label).apply {
            addView(EditText(this@AccountActivity).apply {
                setText(value); this.hint = hint; inputType = type; maxLines = 1; isSingleLine = true
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setTextColor(Color.WHITE); setHintTextColor(0xFF6E6E73.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                background = null; setPadding(dp(8), dp(8), 0, dp(8))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun afterTextChanged(s: Editable?) = onChange(s.toString())
                })
            }, LinearLayout.LayoutParams(dp(240), -2))
        }

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    /** The window is a single task: asking for another tab while it is open arrives here, not in onCreate. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!welcome && !intent.getBooleanExtra(EXTRA_WELCOME, false)) showTab(tabOf(intent))
    }

    private fun showTab(index: Int) {
        tab = index
        tabs.removeAllViews()
        // Shown in this order; the number is the tab's id (4, Support, sits after About).
        val labels = listOf(0 to R.string.acct_tab_account, 1 to R.string.acct_tab_about, 4 to R.string.acct_tab_support, 2 to R.string.acct_tab_contact, 3 to R.string.acct_tab_guide)
        val host: LinearLayout = if (look.tabs == Tabs.SEGMENT) LinearLayout(this).apply {
            background = shape(0xFF3A3A3C.toInt(), 9); setPadding(dp(2), dp(2), dp(2), dp(2))
        }.also { tabs.addView(it) } else tabs
        labels.forEach { (i, label) ->
            val on = i == index
            val item = TextView(this).apply {
                setText(label); gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                isClickable = true; setOnClickListener { showTab(i) }
                when (look.tabs) {
                    Tabs.SEGMENT -> {
                        setTextColor(Color.WHITE); setPadding(dp(26), dp(6), dp(26), dp(6))
                        background = if (on) shape(0xFF636366.toInt(), 7) else null
                    }
                    Tabs.PILL -> {
                        setTextColor(if (on) 0xFFE8EAED.toInt() else 0xFFBDC1C6.toInt()); setPadding(dp(22), dp(9), dp(22), dp(9))
                        background = if (on) shape(0xFF394457.toInt(), 100) else null
                    }
                    Tabs.UNDERLINE -> {
                        setTextColor(if (on) Color.WHITE else 0xFFA0A0A5.toInt()); setPadding(dp(18), dp(8), dp(18), dp(10))
                        background = android.graphics.drawable.LayerDrawable(arrayOf(
                            android.graphics.drawable.ColorDrawable(if (on) accent else 0x00000000))).apply {
                            setLayerGravity(0, Gravity.BOTTOM)
                            setLayerHeight(0, dp(3))
                            if (!look.flat) { setLayerInsetLeft(0, dp(14)); setLayerInsetRight(0, dp(14)) }
                        }
                    }
                }
            }
            host.addView(item, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = if (look.tabs == Tabs.SEGMENT) 0 else dp(4) })
        }
        content.removeAllViews()
        when (index) {
            0 -> buildAccount(); 1 -> buildAbout(); 2 -> buildContact(); 4 -> buildSupport(); else -> buildGuide()
        }
    }

    // ---------------------------------------------------------------- Account

    private fun buildAccount() {
        val name = prefs.getString("user_name", "").orEmpty()
        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val avatar = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            background = GradientDrawable().apply {
                shape = if (layoutKind == ShellLayout.CLASSIC) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
                setColor(0xFF3A3A3E.toInt())
            }
            setOnClickListener { picker.launch("image/*") }
            contentDescription = getString(R.string.acct_photo)
        }
        loadAvatar(avatar)
        hero.addView(avatar, LinearLayout.LayoutParams(dp(104), dp(104)))
        hero.addView(text(name.ifEmpty { getString(R.string.user) }, 22f, bold = true).apply { setPadding(0, dp(12), 0, 0) })
        // (centred below)
        val buttons = LinearLayout(this).apply { setPadding(0, dp(12), 0, 0) }
        buttons.addView(button(getString(R.string.acct_change_photo), true) { picker.launch("image/*") })
        buttons.addView(button(getString(R.string.acct_remove_photo), false) { removeAvatar(); showTab(0) },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        hero.addView(buttons)
        centerKids(hero)
        content.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        addGroup(group(
            fieldRow(getString(R.string.acct_name), getString(R.string.acct_name_hint), name) { v -> prefs.edit { putString("user_name", v.trim()) } },
            fieldRow(getString(R.string.acct_email), getString(R.string.acct_email_hint), prefs.getString("profile_email", "").orEmpty(),
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) { v -> prefs.edit { putString("profile_email", v.trim()) } }
        ), getString(R.string.acct_profile))
        addGroup(group(
            *listOf(
                Triple(R.drawable.ic_github, "GitHub", "profile_github") to 0xFF24292F.toInt(),
                Triple(R.drawable.ic_instagram, "Instagram", "profile_instagram") to 0xFFD62976.toInt(),
                Triple(R.drawable.ic_linkedin, "LinkedIn", "profile_linkedin") to 0xFF0A66C2.toInt()
            ).map { (t, color) ->
                val (icon, label, key) = t
                fieldRow(label, getString(R.string.acct_handle_hint), prefs.getString(key, "").orEmpty(), icon = icon) { v ->
                    prefs.edit { putString(key, v.trim().removePrefix("@")) }
                }.also { if (layoutKind == ShellLayout.BAR_DOCK || layoutKind == ShellLayout.SHELF) (it.getChildAt(0) as FrameLayout).background = shape(color, if (layoutKind == ShellLayout.SHELF) 17 else 8) }
            }.toTypedArray()
        ), getString(R.string.acct_connections))
        content.addView(text(getString(R.string.acct_local_note), 12f, 0xFF8A8A8E.toInt()).apply { setPadding(dp(8), dp(12), dp(8), 0) })
    }

    private fun loadAvatar(view: ImageView) {
        val uri = prefs.getString("user_icon_uri", "default")
        val bitmap = if (uri != null && uri != "default") Utils.getBitmapFromUri(this, Uri.parse(uri)) else null
        if (bitmap != null) view.setImageBitmap(bitmap) else {
            view.setImageResource(R.drawable.ic_user); view.setColorFilter(Color.WHITE); view.setPadding(dp(22), dp(22), dp(22), dp(22))
        }
    }

    /** Keeps a 512 px square copy in the app's own storage, so the picture survives the source going away. */
    private fun saveAvatar(source: Uri): Boolean {
        val bitmap = Utils.getBitmapFromUri(this, source) ?: return false
        val side = minOf(bitmap.width, bitmap.height)
        val square = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, 512.coerceAtMost(side), 512.coerceAtMost(side), true)
        val file = File(filesDir, "profile_${System.currentTimeMillis()}.png")
        file.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        filesDir.listFiles { f -> f.name.startsWith("profile_") && f != file }?.forEach { it.delete() }
        prefs.edit { putString("user_icon_uri", Uri.fromFile(file).toString()) }
        return true
    }

    private fun removeAvatar() {
        filesDir.listFiles { f -> f.name.startsWith("profile_") }?.forEach { it.delete() }
        prefs.edit { putString("user_icon_uri", "default") }
    }

    // ---------------------------------------------------------------- About

    private fun buildAbout() {
        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        hero.addView(FrameLayout(this).apply {
            background = shape(0xFF111113.toInt(), if (layoutKind == ShellLayout.CLASSIC) 0 else 22)
            addView(ImageView(this@AccountActivity).apply { setImageResource(R.drawable.ic_mackdex_logo); setPadding(dp(14), dp(14), dp(14), dp(14)) })
        }, LinearLayout.LayoutParams(dp(88), dp(88)))
        hero.addView(text(getString(R.string.app_name), 26f, bold = true).apply { setPadding(0, dp(12), 0, 0) })
        hero.addView(text(getString(R.string.about_version, versionName()), 12.5f, 0xFF9A9AA0.toInt()))
        centerKids(hero)
        content.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        addGroup(group(
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(8))
                addView(ImageView(this@AccountActivity).apply {
                    setImageResource(R.drawable.default_profile); scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF111113.toInt()) }
                    clipToOutline = true
                    contentDescription = getString(R.string.about_creator_name)
                }, LinearLayout.LayoutParams(dp(72), dp(72)).apply { marginEnd = dp(16) })
                val names = LinearLayout(this@AccountActivity).apply { orientation = LinearLayout.VERTICAL }
                names.addView(text(getString(R.string.about_creator_name), 18f, bold = true))
                names.addView(text(getString(R.string.about_creator_alias), 12.5f, 0xFF9A9AA0.toInt()))
                addView(names, LinearLayout.LayoutParams(0, -2, 1f))
            },
            LinearLayout(this).apply {
                setPadding(dp(16), dp(4), dp(16), dp(16))
                addView(text(getString(R.string.about_blurb), 13.5f, 0xFFC4C4C8.toInt()))
            }
        ), getString(R.string.about_creator))
        addGroup(group(
            row(R.drawable.ic_github, 0xFF24292F.toInt(), "GitHub", "@mayank-sarathe", true) { open("https://github.com/mayank-sarathe") },
            row(R.drawable.ic_instagram, 0xFFD62976.toInt(), "Instagram", "@dynamic_mack", true) { open("https://www.instagram.com/dynamic_mack") },
            row(R.drawable.ic_linkedin, 0xFF0A66C2.toInt(), "LinkedIn", "Mayank Sarathe", true) { open("https://www.linkedin.com/in/mayank-sarathe") }
        ), getString(R.string.about_find_me))
        val community = mutableListOf<View>()
        if (DISCORD_URL.isNotEmpty()) community += row(R.drawable.ic_discord, 0xFF5865F2.toInt(), getString(R.string.about_discord), getString(R.string.about_discord_sub), true) { open(DISCORD_URL) }
        community += row(R.drawable.ic_star_small, 0xFFE0A100.toInt(), getString(R.string.about_star), "github.com/mayank-sarathe/MackDex", true) { open("https://github.com/mayank-sarathe/MackDex") }
        if (DONATE_URL.isNotEmpty()) community += row(R.drawable.ic_heart_small, 0xFFE5484D.toInt(), getString(R.string.about_donate), null, true) { open(DONATE_URL) }
        addGroup(group(*community.toTypedArray()), getString(R.string.about_support))
        if (!welcome) addGroup(group(
            row(R.drawable.ic_info, 0xFF3A3A3E.toInt(), getString(R.string.acct_tab_guide), getString(R.string.about_guide_sub), true) { showTab(3) },
            row(R.drawable.ic_shortcuts, 0xFF3A3A3E.toInt(), getString(R.string.based_on_title), getString(R.string.about_inspired_sub), true) { open("https://github.com/axel358/smartdock") },
            row(R.drawable.ic_user, 0xFF3A3A3E.toInt(), getString(R.string.contributors), null, true) { open("https://github.com/mayank-sarathe/MackDex/blob/main/Contributors.md") },
            row(R.drawable.ic_lock, 0xFF3A3A3E.toInt(), getString(R.string.license), getString(R.string.gnu_general_public_licence_v3), true) { open("https://www.gnu.org/licenses/gpl-3.0.html") }
        ), getString(R.string.about_project))
        content.addView(text(getString(R.string.about_credit), 11.5f, 0xFF77777C.toInt()).apply { setPadding(dp(8), dp(22), dp(8), 0) })
    }

    // ---------------------------------------------------------------- Guide

    private fun buildGuide() {
        val g = 0xFF3A3A3E.toInt()
        addGroup(group(
            row(R.drawable.ic_desktop, g, getString(R.string.guide_rightclick), getString(R.string.guide_rightclick_sub)),
            row(R.drawable.ic_apps_menu, g, getString(R.string.guide_menu), getString(R.string.guide_menu_sub)),
            row(R.drawable.ic_layouts, g, getString(R.string.guide_layout), getString(R.string.guide_layout_sub)),
            row(R.drawable.ic_widgets, g, getString(R.string.guide_widgets), getString(R.string.guide_widgets_sub))
        ), getString(R.string.guide_start))
        addGroup(group(
            row(R.drawable.ic_search, g, "Ctrl / Cmd + Space", getString(R.string.guide_k_search)),
            row(R.drawable.ic_task_view, g, "Win + Tab  or  F3", getString(R.string.guide_k_taskview)),
            row(R.drawable.ic_recents, g, "Alt + Tab", getString(R.string.guide_k_switch)),
            row(R.drawable.ic_control_centre, g, "Win + A  ·  Win + N", getString(R.string.guide_k_quick)),
            row(R.drawable.ic_maximized, g, getString(R.string.guide_hold), getString(R.string.guide_k_snap))
        ), getString(R.string.guide_shortcuts))
        content.addView(text(getString(R.string.guide_more), 12f, 0xFF77777C.toInt()).apply { setPadding(dp(8), dp(18), dp(8), 0) })
    }

    private fun centerKids(group: LinearLayout) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            val lp = (child.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(-2, -2)
            lp.gravity = Gravity.CENTER_HORIZONTAL
            if (lp.width == -1) lp.width = -2
            child.layoutParams = lp
        }
    }

    private fun versionName() = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    // ---------------------------------------------------------------- Contact

    private fun buildContact() {
        content.addView(text(getString(R.string.contact_intro), 13.5f, 0xFFC4C4C8.toInt()).apply { setPadding(dp(6), dp(8), dp(6), 0) })
        var subject = ""; var message = ""
        val chips = LinearLayout(this).apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }
        fun paint() {
            for (i in 0 until chips.childCount) (chips.getChildAt(i) as TextView).apply {
                setTextColor(if (i == contactType) look.onAccent else 0xFFD0D0D4.toInt())
                background = shape(if (i == contactType) accent else look.bg, if (look.flat) 0 else if (look.control >= 100) 100 else 8)
            }
        }
        listOf(R.string.contact_type_bug, R.string.contact_type_idea, R.string.contact_type_question).forEachIndexed { i, label ->
            chips.addView(TextView(this).apply {
                setText(label); gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPadding(dp(18), dp(8), dp(18), dp(8))
                setOnClickListener { contactType = i; paint() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        paint()
        fun input(hint: String, lines: Int, onChange: (String) -> Unit) = EditText(this).apply {
            this.hint = hint; setTextColor(Color.WHITE); setHintTextColor(0xFF6E6E73.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            if (lines > 1) { minLines = lines; gravity = Gravity.TOP or Gravity.START; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
            else { isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT }
            setPadding(dp(16), dp(14), dp(16), dp(14)); background = null
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = onChange(s.toString())
            })
        }
        val info = CheckBox(this).apply {
            text = getString(R.string.contact_include_info); isChecked = true
            setTextColor(0xFFC4C4C8.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            buttonTintList = android.content.res.ColorStateList.valueOf(accent)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        addGroup(group(chips, input(getString(R.string.contact_subject), 1) { subject = it }, input(getString(R.string.contact_message), 6) { message = it }, info))
        content.addView(button(getString(R.string.contact_send), true) {
            if (subject.isBlank()) { android.widget.Toast.makeText(this, R.string.contact_need_text, android.widget.Toast.LENGTH_SHORT).show(); return@button }
            val kind = listOf("Bug", "Idea", "Question")[contactType]
            val body = buildString {
                append(message.trim())
                if (info.isChecked) append("\n\n---\nMackDex ${versionName()} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}")
            }
            val label = listOf("bug", "enhancement", "question")[contactType]
            open("https://github.com/mayank-sarathe/MackDex/issues/new?labels=${Uri.encode(label)}&title=${Uri.encode("[$kind] ${subject.trim()}")}&body=${Uri.encode(body)}")
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val EXTRA_WELCOME = "welcome"
        const val WELCOME_SHOWN = "welcome_shown"

        /** Opens the first-run welcome (creator, support links, short guide) once, unless already seen. */
        fun showWelcomeOnce(context: Context) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            if (prefs.getBoolean(WELCOME_SHOWN, false)) return
            context.startActivity(Intent(context, AccountActivity::class.java)
                .putExtra(EXTRA_WELCOME, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        /** Set to a donation page (GitHub Sponsors, Buy Me a Coffee, Ko-fi, a UPI link) to show the Donate button. */
        const val DONATE_URL = "https://github.com/sponsors/mayank-sarathe"
        /** The Discord community invite. This invite never expires. */
        const val DISCORD_URL = "https://discord.gg/8YBNjNqHh2"

        fun intent(context: Context, tab: Int) = Intent(context, AccountActivity::class.java).putExtra(EXTRA_TAB, tab)
    }
}
