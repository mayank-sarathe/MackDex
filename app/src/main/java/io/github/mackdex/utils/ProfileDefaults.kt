package io.github.mackdex.utils

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import java.io.File

/**
 * The profile a fresh install starts with: the developer's name and photo. Everything else
 * (email and social handles) starts empty, and the user can change or remove all of it on
 * the Account page. It runs once, and only on a first install, never on an update, so a
 * profile the user already set is never touched.
 */
object ProfileDefaults {
    private const val SEEDED = "profile_seeded"
    const val DEFAULT_NAME = "Mayank Sarathe"

    fun seedOnFirstInstall(context: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (prefs.contains(SEEDED)) return
        val freshInstall = try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.firstInstallTime == info.lastUpdateTime
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        if (freshInstall) {
            val photo = savePhoto(context)
            prefs.edit {
                if (prefs.getString("user_name", "").isNullOrEmpty()) putString("user_name", DEFAULT_NAME)
                val current = prefs.getString("user_icon_uri", "default")
                if ((current.isNullOrEmpty() || current == "default") && photo != null)
                    putString("user_icon_uri", Uri.fromFile(photo).toString())
            }
        }
        prefs.edit { putBoolean(SEEDED, true) }
    }

    private fun savePhoto(context: Context): File? = try {
        val bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.default_profile)
        File(context.filesDir, "profile_default.png").also { file ->
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    } catch (_: Exception) {
        null
    }
}
