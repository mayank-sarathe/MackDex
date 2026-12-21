package io.github.mackdex.activities

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject

/** Lets the person choose any file (on the device, on Google Drive and so on) to pin in the clipboard's Pinned files. */
class PinFileActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), REQUEST
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri? = data?.data
        if (requestCode == REQUEST && resultCode == RESULT_OK && uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            var name = uri.lastPathSegment ?: "File"
            try {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) }
            } catch (_: Exception) {}
            val prefs = PreferenceManager.getDefaultSharedPreferences(this)
            val list = try { JSONArray(prefs.getString("pinned_files", "[]")) } catch (_: Exception) { JSONArray() }
            val kept = JSONArray()
            kept.put(JSONObject().put("uri", uri.toString()).put("name", name).put("mime", contentResolver.getType(uri) ?: ""))
            for (i in 0 until list.length()) if (list.getJSONObject(i).getString("uri") != uri.toString()) kept.put(list.getJSONObject(i))
            prefs.edit { putString("pinned_files", kept.toString()) }
        }
        finish()
    }

    private companion object { const val REQUEST = 41 }
}
