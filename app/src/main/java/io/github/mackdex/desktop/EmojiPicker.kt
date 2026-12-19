package io.github.mackdex.desktop

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.utils.Utils

/** An emoji panel with category tabs and a "recent" tab; tapping one types it into the focused field. */
class EmojiPicker(
    private val context: Context,
    private val windowManager: WindowManager,
    private val layout: () -> ShellLayout,
    private val insert: (String) -> Unit
) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private var root: LinearLayout? = null
    private var tab = 1
    val isShowing get() = root != null

    private fun dp(v: Int) = Utils.dpToPx(context, v)

    private val categories: List<Pair<String, List<String>>> get() = listOf(
        "🕘" to recent(),
        "😀" to split("😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😙 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 🤥 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🤧 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕 😟 🙁 ☹️ 😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 ☠️ 💩 🤡 👹 👺 👻 👽 👾 🤖"),
        "👋" to split("👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 🖕 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦾 🦵 🦶 👂 👃 🧠 👀 👁️ 👅 👄 👶 🧒 👦 👧 🧑 👨 👩 🧓 👴 👵"),
        "🐶" to split("🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🐛 🦋 🐌 🐞 🐜 🐢 🐍 🦎 🐙 🦑 🦐 🦀 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🐘 🦒 🐪 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘️ 🍀 🍁 🍂 🍃 🌺 🌻 🌹 🌷 🌼 🌸"),
        "🍔" to split("🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥕 🌽 🌶️ 🥔 🍠 🥐 🍞 🥖 🧀 🥚 🍳 🥞 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥗 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍘 🍥 🍦 🍧 🍨 🍩 🍪 🎂 🍰 🧁 🍫 🍬 🍭 ☕ 🍵 🥤 🍺 🍻 🥂 🍷"),
        "⚽" to split("⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🥅 🏒 🏏 ⛳ 🏹 🎣 🥊 🥋 ⛸️ 🎿 🏂 🏋️ 🤸 🚴 🏆 🥇 🥈 🥉 🏅 🎮 🎲 🎯 🎳 🎸 🎹 🥁 🎷 🎺 🎻 🎤 🎧 🎬 🎨"),
        "🚗" to split("🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚚 🚜 🏍️ 🚲 🛴 ✈️ 🛫 🛬 🚀 🛸 🚁 ⛵ 🚤 🚢 ⚓ 🚉 🚆 🚄 🏠 🏢 🏥 🏫 🏰 🗼 🗽 ⛪ 🌋 🏔️ 🏖️ 🌅 🌃 🌉"),
        "💡" to split("⌚ 📱 💻 ⌨️ 🖥️ 🖱️ 💽 💾 📷 🎥 📺 📻 ⏰ 🔋 🔌 💡 🔦 💰 💳 💎 🔧 🔨 ⚙️ 🔒 🔑 📦 ✉️ 📧 📝 📁 📅 📌 📎 ✂️ 🔍 🔔 🎁 🎈 🎉 🎊"),
        "❤️" to split("❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 ✨ ⭐ 🌟 ⚡ 🔥 💥 ☀️ 🌈 ☁️ ❄️ ✅ ❌ ⭕ ❗ ❓ 💯 ➕ ➖ ➡️ ⬅️ ⬆️ ⬇️ 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ ✔️ ☑️ ™️ ©️ ®️")
    )

    private fun split(s: String) = s.split(' ').filter { it.isNotEmpty() }

    private fun recent(): List<String> = split(prefs.getString("emoji_recent", "") ?: "")

    private fun remember(emoji: String) {
        val list = recent().toMutableList()
        list.remove(emoji); list.add(0, emoji)
        prefs.edit().putString("emoji_recent", list.take(24).joinToString(" ")).apply()
    }

    fun toggle(bottomInset: Int, top: Int, screenWidth: Int, screenHeight: Int) =
        if (isShowing) hide() else show(bottomInset, top, screenWidth, screenHeight)

    fun show(bottomInset: Int, top: Int, screenWidth: Int, screenHeight: Int) {
        if (isShowing) return
        tab = if (recent().isEmpty()) 1 else 0
        val width = dp(380).coerceAtMost(screenWidth - dp(24))
        val height = dp(440).coerceAtMost(screenHeight - bottomInset - top - dp(24))
        val params = Utils.makeWindowParams(width, height, context)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        params.gravity = if (layout().hasTopBar) Gravity.TOP or Gravity.END else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        params.y = if (layout().hasTopBar) top + dp(8) else bottomInset + dp(10)
        params.x = if (layout().hasTopBar) dp(10) else 0
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(WinStyle(layout()).panel)
            clipToOutline = true
            elevation = dp(10).toFloat()
            setPadding(dp(10), dp(10), dp(10), dp(8))
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hide(); false }
        }
        root = panel
        windowManager.addView(panel, params)
        panel.alpha = 0f
        panel.animate().alpha(1f).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
        render()
    }

    private fun render() {
        val panel = root ?: return
        panel.removeAllViews()
        val accent = WinStyle(layout()).accent
        val tabs = LinearLayout(context)
        categories.forEachIndexed { index, (icon, _) ->
            tabs.addView(TextView(context).apply {
                text = icon; setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); gravity = Gravity.CENTER
                background = if (index == tab) GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dp(8).toFloat(); setStroke(dp(2), accent) } else null
                setOnClickListener { tab = index; render() }
            }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        panel.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        val list = categories[tab].second
        val grid = GridLayout(context).apply { columnCount = 8 }
        if (list.isEmpty()) grid.addView(TextView(context).apply {
            text = context.getString(R.string.emoji_none_yet); setTextColor(0xFFA0A0A0.toInt()); setPadding(dp(8), dp(20), 0, 0)
        })
        list.forEach { emoji ->
            grid.addView(TextView(context).apply {
                text = emoji; setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f); gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setOnClickListener { remember(emoji); hide(); insert(emoji) }
            }, GridLayout.LayoutParams().apply { width = dp(43); height = dp(43) })
        }
        panel.addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(grid) },
            LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
    }

    fun hide() {
        val panel = root ?: return
        root = null
        try { windowManager.removeView(panel) } catch (_: IllegalArgumentException) {}
    }
}
