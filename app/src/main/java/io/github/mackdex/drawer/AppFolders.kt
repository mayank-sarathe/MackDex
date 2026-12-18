package io.github.mackdex.drawer

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import androidx.core.content.edit
import io.github.mackdex.R
import io.github.mackdex.models.App
import java.util.Locale

/** The folders of the app drawer, in the order they are shown. */
enum class AppFolder(val id: String, val titleRes: Int) {
    OFFICE("office", R.string.folder_office),
    INTERNET("internet", R.string.folder_internet),
    SOCIAL("social", R.string.folder_social),
    MEDIA("media", R.string.folder_media),
    GAMES("games", R.string.folder_games),
    UTILITIES("utilities", R.string.folder_utilities),
    SYSTEM("system", R.string.folder_system),
    OTHER("other", R.string.folder_other);

    companion object {
        fun fromId(id: String?): AppFolder? = values().firstOrNull { it.id == id }
    }
}

class FolderGroup(val folder: AppFolder, val apps: List<App>)

/**
 * Sorts apps into drawer folders. An app goes where the user moved it; otherwise it is
 * placed by what its name says it is, then by the category it declares, and system apps
 * that match nothing land in System.
 */
object AppFolders {
    private const val OVERRIDE_PREFIX = "app_folder_"

    // Checked in order; the first folder with a matching keyword wins.
    private val keywords: List<Pair<AppFolder, List<String>>> = listOf(
        AppFolder.SOCIAL to listOf(
            "whatsapp", "telegram", "messenger", "messaging", "messages", "instagram",
            "facebook", "twitter", "discord", "snapchat", "signal", "linkedin", "reddit",
            "dialer", "contacts", "phone", "zoom", "teams", "skype", "threads", "mms"
        ),
        AppFolder.MEDIA to listOf(
            "music", "video", "player", "gallery", "photo", "camera", "youtube", "spotify",
            "vlc", "netflix", "recorder", "podcast", "radio", "hotstar", "primevideo", "tv"
        ),
        AppFolder.OFFICE to listOf(
            "docs", "sheets", "slides", "office", "word", "excel", "powerpoint", "pdf",
            "notes", "keep", "calendar", "drive", "notion", "wps", "onenote", "todo",
            "tasks", "editor", "document", "outlook", "mail", "meet"
        ),
        AppFolder.INTERNET to listOf(
            "browser", "chrome", "firefox", "opera", "brave", "emmx", "duckduckgo",
            "download", "vpn", "news", "maps"
        ),
        AppFolder.GAMES to listOf("game"),
        AppFolder.UTILITIES to listOf(
            "calculator", "clock", "file", "weather", "compass", "scanner", "translate",
            "cleaner", "terminal", "shizuku", "wallet", "authenticator", "lens", "store",
            "vending", "mackdex", "smartdock", "gpay", "paisa", "paytm", "phonepe"
        ),
        AppFolder.SYSTEM to listOf(
            "settings", "security", "update", "feedback", "service", "wellbeing", "safety",
            "find hub", "google one"
        )
    )

    fun isEnabled(prefs: SharedPreferences) = prefs.getBoolean("app_menu_folders", true)

    fun setFolder(prefs: SharedPreferences, packageName: String, folder: AppFolder) {
        prefs.edit { putString(OVERRIDE_PREFIX + packageName, folder.id) }
    }

    /** Groups [apps] into the folders that have at least one app. */
    fun group(context: Context, prefs: SharedPreferences, apps: List<App>): List<FolderGroup> {
        val byFolder = apps.groupBy { folderOf(context, prefs, it) }
        return AppFolder.values().mapNotNull { folder ->
            byFolder[folder]?.let { FolderGroup(folder, it) }
        }
    }

    fun folderOf(context: Context, prefs: SharedPreferences, app: App): AppFolder {
        AppFolder.fromId(prefs.getString(OVERRIDE_PREFIX + app.packageName, null))?.let { return it }

        val info = try {
            context.packageManager.getApplicationInfo(app.packageName, 0)
        } catch (_: Exception) {
            null
        }
        @Suppress("DEPRECATION")
        val isGame = info != null && (info.category == ApplicationInfo.CATEGORY_GAME
                || info.flags and ApplicationInfo.FLAG_IS_GAME != 0)
        if (isGame) return AppFolder.GAMES

        val text = (app.packageName + " " + app.name).lowercase(Locale.ROOT)
        for ((folder, words) in keywords)
            if (words.any { matches(text, it) }) return folder

        when (info?.category) {
            ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO,
            ApplicationInfo.CATEGORY_IMAGE -> return AppFolder.MEDIA
            ApplicationInfo.CATEGORY_SOCIAL -> return AppFolder.SOCIAL
            ApplicationInfo.CATEGORY_NEWS, ApplicationInfo.CATEGORY_MAPS -> return AppFolder.INTERNET
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> return AppFolder.OFFICE
            ApplicationInfo.CATEGORY_ACCESSIBILITY -> return AppFolder.SYSTEM
        }
        val isSystem = info != null && info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        return if (isSystem) AppFolder.SYSTEM else AppFolder.OTHER
    }

    // Short keywords must be a whole word, so "tv" does not match "activity".
    private fun matches(text: String, word: String): Boolean {
        if (word.length > 3) return text.contains(word)
        return text.split(' ', '.', '_', '-').contains(word)
    }
}
