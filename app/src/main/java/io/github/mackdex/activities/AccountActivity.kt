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
 * Account, About and Contact in one place. Account is the user's profile (picture, name, email,
 * social handles), kept on the device and used by the Start menus. About credits the creator.
 * Contact sends a report as a GitHub issue, so no email address is ever shown or needed.
 */
class AccountActivity : AppCompatActivity() {
    private val prefs by lazy { PreferenceManager.getDefaultSharedPreferences(this) }
    private val accent by lazy { ShellLayout.from(prefs).let { if (it == ShellLayout.BAR_DOCK) 0xFFFF453A.toInt() else WinStyle(it).accent } }
    private lateinit var content: LinearLayout
    private lateinit var tabs: LinearLayout
    private var tab = 0
    private var avatarView: ImageView? = null
    private var contactType = 0

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && saveAvatar(uri)) showTab(0)
    }

    private fun dp(v: Int) = Utils.dpToPx(this, v)

    /** The tab comes as a number from the shell and as text from the Settings entry. */
    private fun tabOf(i: Intent) = (i.extras?.get(EXTRA_TAB)?.toString()?.toIntOrNull() ?: 0).coerceIn(0, 2)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.acct_tab_account)
        supportActionBar?.hide()
        tab = tabOf(intent)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF1B1B1D.toInt()) }
        tabs = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(30), dp(16), dp(8)) }
        root.addView(tabs, LinearLayout.LayoutParams(-1, -2))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(32)) }
        root.addView(ScrollView(this).apply { addView(content); isFillViewport = true }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        showTab(tab)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showTab(tabOf(intent))
    }

    // ---------------------------------------------------------------- shared pieces

    private fun text(s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun card(radius: Int = 14) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = GradientDrawable().apply { setColor(0xFF27272A.toInt()); cornerRadius = dp(radius).toFloat() }
    }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label; gravity = Gravity.CENTER
        setTextColor(if (filled) Color.WHITE else accent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            if (filled) setColor(accent) else { setColor(0x00000000); setStroke(dp(1), accent) }
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun field(hint: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT, lines: Int = 1, onChange: (String) -> Unit) =
        EditText(this).apply {
            setText(value); this.hint = hint; inputType = type
            if (lines > 1) { minLines = lines; gravity = Gravity.TOP or Gravity.START; inputType = type or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
            setTextColor(Color.WHITE); setHintTextColor(0xFF8A8A8E.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply { setColor(0xFF1B1B1D.toInt()); cornerRadius = dp(10).toFloat(); setStroke(dp(1), 0xFF3A3A3E.toInt()) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = onChange(s.toString())
            })
        }

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    private fun showTab(index: Int) {
        tab = index
        tabs.removeAllViews()
        listOf(R.string.acct_tab_account, R.string.acct_tab_about, R.string.acct_tab_contact).forEachIndexed { i, label ->
            tabs.addView(TextView(this).apply {
                setText(label); gravity = Gravity.CENTER
                setTextColor(if (i == index) Color.WHITE else 0xFFB0B0B5.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(22), dp(8), dp(22), dp(8))
                background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(if (i == index) accent else 0x00000000) }
                setOnClickListener { showTab(i) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        }
        content.removeAllViews()
        when (index) { 0 -> buildAccount(); 1 -> buildAbout(); else -> buildContact() }
    }

    // ---------------------------------------------------------------- Account

    private fun buildAccount() {
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val avatar = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF3A3A3E.toInt()) }
            setOnClickListener { picker.launch("image/*") }
            contentDescription = getString(R.string.acct_photo)
        }
        avatarView = avatar
        loadAvatar(avatar)
        head.addView(avatar, LinearLayout.LayoutParams(dp(96), dp(96)))
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, 0, 0) }
        side.addView(text(prefs.getString("user_name", "").orEmpty().ifEmpty { getString(R.string.user) }, 20f, bold = true))
        val buttons = LinearLayout(this).apply { setPadding(0, dp(10), 0, 0) }
        buttons.addView(button(getString(R.string.acct_change_photo), true) { picker.launch("image/*") })
        buttons.addView(button(getString(R.string.acct_remove_photo), false) { removeAvatar(); showTab(0) },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        side.addView(buttons)
        head.addView(side)
        content.addView(head, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val profile = card()
        profile.addView(text(getString(R.string.acct_name), 12f, 0xFF9A9AA0.toInt()))
        profile.addView(field(getString(R.string.acct_name_hint), prefs.getString("user_name", "").orEmpty()) { v -> prefs.edit { putString("user_name", v.trim()) } },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(14) })
        profile.addView(text(getString(R.string.acct_email), 12f, 0xFF9A9AA0.toInt()))
        profile.addView(field(getString(R.string.acct_email_hint), prefs.getString("profile_email", "").orEmpty(), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) { v -> prefs.edit { putString("profile_email", v.trim()) } },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        content.addView(profile, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        val links = card()
        links.addView(text(getString(R.string.acct_connections), 15f, bold = true))
        listOf(
            Triple(R.drawable.ic_github, "GitHub", "profile_github"),
            Triple(R.drawable.ic_instagram, "Instagram", "profile_instagram"),
            Triple(R.drawable.ic_linkedin, "LinkedIn", "profile_linkedin")
        ).forEach { (icon, name, key) ->
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(24), dp(24)))
            row.addView(text(name, 14f).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(dp(100), -2))
            row.addView(field(getString(R.string.acct_handle_hint), prefs.getString(key, "").orEmpty()) { v -> prefs.edit { putString(key, v.trim().removePrefix("@")) } },
                LinearLayout.LayoutParams(0, -2, 1f))
            links.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        content.addView(links, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        content.addView(text(getString(R.string.acct_local_note), 12f, 0xFF8A8A8E.toInt()).apply { setPadding(dp(4), dp(14), dp(4), 0) })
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
        hero.addView(ImageView(this).apply { setImageResource(R.drawable.ic_mackdex_logo) }, LinearLayout.LayoutParams(dp(72), dp(72)))
        hero.addView(text(getString(R.string.app_name), 26f, bold = true).apply { setPadding(0, dp(8), 0, 0) })
        hero.addView(text(getString(R.string.about_version, versionName()), 12f, 0xFF9A9AA0.toInt()))
        centerKids(hero)
        content.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val creator = card()
        creator.gravity = Gravity.CENTER_HORIZONTAL
        creator.addView(text(getString(R.string.about_creator), 12f, 0xFF9A9AA0.toInt()))
        creator.addView(text(getString(R.string.about_creator_name), 24f, bold = true).apply { setPadding(0, dp(4), 0, 0) })
        creator.addView(text(getString(R.string.about_creator_alias), 14f, accent))
        creator.addView(text(getString(R.string.about_blurb), 13f, 0xFFC4C4C8.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
        centerKids(creator)
        content.addView(creator, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        content.addView(text(getString(R.string.about_find_me), 14f, 0xFF9A9AA0.toInt(), true).apply { setPadding(dp(4), dp(22), 0, dp(10)) })
        val social = LinearLayout(this).apply { gravity = Gravity.CENTER }
        listOf(
            Triple(R.drawable.ic_github, "@mayank-sarathe", "https://github.com/mayank-sarathe"),
            Triple(R.drawable.ic_instagram, "@dynamic_mack", "https://www.instagram.com/dynamic_mack"),
            Triple(R.drawable.ic_linkedin, "Mayank Sarathe", "https://www.linkedin.com/in/mayank-sarathe")
        ).forEach { (icon, handle, url) ->
            val cell = card().apply { gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; setOnClickListener { open(url) } }
            cell.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(32), dp(32)))
            cell.addView(text(handle, 12f, 0xFFD6D6DA.toInt()).apply { setPadding(0, dp(8), 0, 0); maxLines = 1 })
            social.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
        content.addView(social, LinearLayout.LayoutParams(-1, -2))

        content.addView(text(getString(R.string.about_support), 14f, 0xFF9A9AA0.toInt(), true).apply { setPadding(dp(4), dp(22), 0, dp(10)) })
        val support = LinearLayout(this)
        support.addView(button(getString(R.string.about_star), true) { open("https://github.com/mayank-sarathe/MackDex") })
        if (DONATE_URL.isNotEmpty()) support.addView(button(getString(R.string.about_donate), false) { open(DONATE_URL) },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        content.addView(support)
        if (DISCORD_URL.isNotEmpty()) {
            val join = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; isClickable = true
                setPadding(dp(18), dp(14), dp(18), dp(14))
                background = GradientDrawable().apply { setColor(0xFF5865F2.toInt()); cornerRadius = dp(14).toFloat() }
                setOnClickListener { open(DISCORD_URL) }
            }
            join.addView(ImageView(this).apply { setImageResource(R.drawable.ic_discord) }, LinearLayout.LayoutParams(dp(28), dp(28)))
            val label = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
            label.addView(text(getString(R.string.about_discord), 15f, bold = true))
            label.addView(text(getString(R.string.about_discord_sub), 12f, 0xFFE3E5FF.toInt()))
            join.addView(label)
            content.addView(join, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        content.addView(text(getString(R.string.about_credit), 11f, 0xFF77777C.toInt()).apply { setPadding(dp(4), dp(26), dp(4), 0) })
    }

    private fun centerKids(group: LinearLayout) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            val lp = (child.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(-2, -2)
            lp.gravity = Gravity.CENTER_HORIZONTAL
            child.layoutParams = lp
            (child as? TextView)?.gravity = Gravity.CENTER
        }
    }

    private fun versionName() = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    // ---------------------------------------------------------------- Contact

    private fun buildContact() {
        content.addView(text(getString(R.string.contact_intro), 13f, 0xFFC4C4C8.toInt()).apply { setPadding(dp(4), dp(8), dp(4), dp(14)) })
        val form = card()
        val types = listOf(R.string.contact_type_bug, R.string.contact_type_idea, R.string.contact_type_question)
        val chips = LinearLayout(this)
        fun paint() {
            for (i in 0 until chips.childCount) (chips.getChildAt(i) as TextView).apply {
                setTextColor(if (i == contactType) Color.WHITE else 0xFFB0B0B5.toInt())
                (background as GradientDrawable).setColor(if (i == contactType) accent else 0xFF1B1B1D.toInt())
            }
        }
        types.forEachIndexed { i, label ->
            chips.addView(TextView(this).apply {
                setText(label); gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = GradientDrawable().apply { cornerRadius = dp(16).toFloat() }
                setOnClickListener { contactType = i; paint() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        paint()
        form.addView(chips)
        var subject = ""; var message = ""
        form.addView(field(getString(R.string.contact_subject), "") { subject = it }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        form.addView(field(getString(R.string.contact_message), "", lines = 6) { message = it }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val info = CheckBox(this).apply {
            text = getString(R.string.contact_include_info); isChecked = true
            setTextColor(0xFFC4C4C8.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        form.addView(info, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        form.addView(button(getString(R.string.contact_send), true) {
            if (subject.isBlank()) { android.widget.Toast.makeText(this, R.string.contact_need_text, android.widget.Toast.LENGTH_SHORT).show(); return@button }
            val kind = listOf("Bug", "Idea", "Question")[contactType]
            val body = buildString {
                append(message.trim())
                if (info.isChecked) append("\n\n---\nMackDex ${versionName()} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}")
            }
            val label = listOf("bug", "enhancement", "question")[contactType]
            open("https://github.com/mayank-sarathe/MackDex/issues/new?labels=${Uri.encode(label)}&title=${Uri.encode("[$kind] ${subject.trim()}")}&body=${Uri.encode(body)}")
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        content.addView(form)
    }

    companion object {
        const val EXTRA_TAB = "tab"
        /** Set to a donation page (GitHub Sponsors, Buy Me a Coffee, Ko-fi, a UPI link) to show the Donate button. */
        const val DONATE_URL = ""
        /** The Discord community invite. Invites expire unless made with "Never" in Discord, so replace it with a permanent one. */
        const val DISCORD_URL = "https://discord.gg/vjtzgQWX"

        fun intent(context: Context, tab: Int) = Intent(context, AccountActivity::class.java).putExtra(EXTRA_TAB, tab)
    }
}
