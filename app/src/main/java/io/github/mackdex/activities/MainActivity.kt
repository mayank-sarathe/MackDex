package io.github.mackdex.activities

import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.widget.Button
import android.widget.Toast
import android.widget.ViewSwitcher
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.preference.PreferenceManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.mackdex.R
import io.github.mackdex.dialogs.DockLayoutDialog
import io.github.mackdex.dialogs.NotificationPermissionDialog
import io.github.mackdex.fragments.PreferencesFragment
import io.github.mackdex.privileged.ShizukuManager
import io.github.mackdex.services.NotificationService
import io.github.mackdex.utils.ColorUtils
import io.github.mackdex.utils.DeviceUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.reflect.KFunction0


class MainActivity : AppCompatActivity() {
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var permissionsDialog: AlertDialog
    private lateinit var overlayBtn: MaterialButton
    private lateinit var storageBtn: MaterialButton
    private lateinit var notificationsBtn: MaterialButton
    private lateinit var accessibilityBtn: MaterialButton
    private lateinit var settingsOverlays: MaterialButton
    private lateinit var recentAppsBtn: MaterialButton
    private lateinit var secureBtn: MaterialButton
    private lateinit var shizukuBtn: MaterialButton
    private var canDrawOverOtherApps = false
    private var hasStoragePermission = false
    private var settingsOverlaysAllowed = false
    private var hasShizukuPermission = false
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onCreate(savedInstanceState: Bundle?) {
        // MackDex's own screens are dark only, and take the look of the active desktop layout.
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        super.onCreate(savedInstanceState)
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this)
        theme.applyStyle(io.github.mackdex.desktop.ShellTheme.current(this).overlay, true)
        setContentView(R.layout.activity_settings)
        sharedPreferences.registerOnSharedPreferenceChangeListener(layoutListener)
        supportFragmentManager.beginTransaction()
            .replace(R.id.settings_container, PreferencesFragment())
            .commit()
        if (!DeviceUtils.hasStoragePermission(this)) {
            DeviceUtils.requestStoragePermissions(this)
        }
        val needsPermissions = !DeviceUtils.canDrawOverOtherApps(this) || !DeviceUtils.isAccessibilityServiceEnabled(this)
        if (needsPermissions && !sharedPreferences.getBoolean(WELCOME_SHOWN, false))
            showWelcomeDialog()
        else
            continueFirstRun(needsPermissions)
    }

    /** Layout choice and permissions, in the order a new user needs them. */
    private fun continueFirstRun(needsPermissions: Boolean) {
        // One thing at a time, in this order: dock layout, Control Center tile, permissions. Shown together
        // they stacked on top of each other and the user had to dig the earlier ones out.
        fun permissions() { if (needsPermissions) showPermissionsDialog() }
        fun tileThenPermissions() = offerQuickSettingsTile { permissions() }
        if (sharedPreferences.getInt("dock_layout", -1) == -1) DockLayoutDialog(this, false) { tileThenPermissions() }
        else tileThenPermissions()
    }

    /**
     * Asks Android to add the "MackDex desktop" tile to Control Center, once. Android shows its own
     * "Add tile?" prompt (Android 13 and newer); [then] runs when it is answered, or at once when there is
     * nothing to ask. Where the tile is placed is up to the system, so it is moved to the front later
     * (see DesktopModeTileService.moveToFront). On older versions the tile is added by hand, as the guide says.
     */
    private fun offerQuickSettingsTile(then: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 33 || sharedPreferences.getBoolean("tile_offered", false)) { then(); return }
        sharedPreferences.edit().putBoolean("tile_offered", true).apply()
        try {
            getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
                android.content.ComponentName(this, io.github.mackdex.desktop.DesktopModeTileService::class.java),
                getString(R.string.desktop_mode),
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_mackdex_logo),
                mainExecutor
            ) { then() }
        } catch (e: Exception) {
            android.util.Log.w("MackDex", "Could not ask for the tile: $e")
            then()
        }
    }

    /** Shown once, before the permission list: what MackDex asks for and why, and the sideload step. */
    private fun showWelcomeDialog() {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.permission_intro_title)
            .setMessage(R.string.permission_intro_message)
            .setCancelable(false)
            .setNeutralButton(R.string.permission_intro_open_app_settings, null)
            .setPositiveButton(R.string.permission_intro_continue) { _, _ ->
                sharedPreferences.edit().putBoolean(WELCOME_SHOWN, true).apply()
                // Notifications first: setting up Advanced access later types the pairing code in a notification,
                // and Android's permission prompt would otherwise be hidden behind Developer options.
                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
                else continueFirstRun(true)
            }
            .create()
        dialog.show()
        // Opening MackDex's app info must not close the dialog, so the user comes back to it.
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null))
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) continueFirstRun(true)
    }

    private val layoutListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == io.github.mackdex.desktop.ShellLayout.PREFERENCE) recreate()
    }

    override fun onDestroy() {
        sharedPreferences.unregisterOnSharedPreferenceChangeListener(layoutListener)
        uiScope.cancel()
        super.onDestroy()
    }

    override fun onPause() {
        isShowing = false
        super.onPause()
    }

    override fun onResume() {
        isShowing = true
        super.onResume()
        if (::permissionsDialog.isInitialized && permissionsDialog.isShowing) {
            updatePermissionsStatus()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_grant_permissions -> showPermissionsDialog()
        }
        return super.onOptionsItemSelected(item)
    }

    private fun showPermissionsDialog() {
        val builder = MaterialAlertDialogBuilder(this)
        builder.setTitle(R.string.manage_permissions)
        val view = layoutInflater.inflate(R.layout.dialog_permissions, null)
        val viewSwitcher = view.findViewById<ViewSwitcher>(R.id.permissions_view_switcher)
        val requiredBtn = view.findViewById<Button>(R.id.show_required_button)
        val optionalBtn = view.findViewById<Button>(R.id.show_optional_button)
        overlayBtn = view.findViewById(R.id.btn_grant_overlay)
        storageBtn = view.findViewById(R.id.btn_grant_storage)
        notificationsBtn = view.findViewById(R.id.btn_grant_notifications)
        accessibilityBtn = view.findViewById(R.id.btn_manage_service)
        settingsOverlays = view.findViewById(R.id.btn_manage_settings_overlays)
        recentAppsBtn = view.findViewById(R.id.btn_manage_recent_apps)
        secureBtn = view.findViewById(R.id.btn_manage_secure)
        shizukuBtn = view.findViewById(R.id.btn_grant_shizuku)
        builder.setView(view)
        permissionsDialog = builder.create()
        overlayBtn.setOnClickListener {
            showPermissionInfoDialog(
                R.string.display_over_other_apps, R.string.display_over_other_apps_desc,
                ::grantOverlayPermissions, canDrawOverOtherApps
            )
        }
        storageBtn.setOnClickListener {
            showPermissionInfoDialog(
                R.string.storage, R.string.storage_desc,
                ::requestStoragePermissions, hasStoragePermission
            )
        }
        notificationsBtn.setOnClickListener { NotificationPermissionDialog(this) }
        accessibilityBtn.setOnClickListener { showAccessibilityDialog() }
        settingsOverlays.setOnClickListener {
            showPermissionInfoDialog(
                R.string.overlays_in_settings, R.string.overlays_in_settings_desc,
                null, true
            )
        }
        recentAppsBtn.setOnClickListener {
            showPermissionInfoDialog(
                R.string.recent_apps, R.string.recent_apps_desc,
                ::requestRecentAppsPermission,
                DeviceUtils.hasRecentAppsPermission(this)
            )
        }
        secureBtn.setOnClickListener {
            showPermissionInfoDialog(
                R.string.write_secure,
                R.string.write_secure_desc,
                null,
                true
            )
        }
        shizukuBtn.setOnClickListener {
            showPermissionInfoDialog(
                R.string.shizuku_permission,
                R.string.shizuku_permission_desc,
                ::requestShizukuPermission,
                hasShizukuPermission
            )
        }
        requiredBtn.setOnClickListener { viewSwitcher.showPrevious() }
        optionalBtn.setOnClickListener { viewSwitcher.showNext() }
        updatePermissionsStatus()
        permissionsDialog.show()
    }

    private fun grantOverlayPermissions() {
        DeviceUtils.grantOverlayPermissions(this)
    }

    private fun requestStoragePermissions() {
        DeviceUtils.requestStoragePermissions(this)
    }

    private fun requestRecentAppsPermission() {
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    private fun requestShizukuPermission() {
        when {
            ShizukuManager.hasPermission -> runShizukuSetup()
            else -> startActivity(Intent(this, HelperActivity::class.java))
        }
    }

    /** Grants MackDex its permissions through Shizuku and shows exactly what failed, if anything. */
    private fun runShizukuSetup() {
        uiScope.launch {
            val report = ShizukuManager.grantAll(this@MainActivity)
            if (::permissionsDialog.isInitialized && permissionsDialog.isShowing)
                updatePermissionsStatus()
            if (report.allOk && report.freeformEnabled) {
                Toast.makeText(this@MainActivity, R.string.shizuku_setup_done, Toast.LENGTH_LONG).show()
                AccountActivity.showWelcomeOnce(this@MainActivity)
            } else {
                val details = buildString {
                    report.failed.forEach { appendLine("• " + it.describeFailure()) }
                    if (!report.freeformEnabled) appendLine("• " + getString(R.string.shizuku_freeform_not_applied))
                }
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.shizuku_setup_partial)
                    .setMessage(details.trim())
                    .setPositiveButton(R.string.ok, null)
                    .show()
            }
        }
    }

    private fun updatePermissionsStatus() {
        canDrawOverOtherApps = DeviceUtils.canDrawOverOtherApps(this)
        accessibilityBtn.isEnabled = canDrawOverOtherApps
        if (canDrawOverOtherApps) {
            overlayBtn.setIconResource(R.drawable.ic_granted)
            overlayBtn.iconTint = ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[0])
        }
        if (DeviceUtils.isAccessibilityServiceEnabled(this)) {
            accessibilityBtn.setIconResource(R.drawable.ic_settings)
            accessibilityBtn.iconTint =
                ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[0])
        } else {
            accessibilityBtn.setIconResource(R.drawable.ic_alert)
            accessibilityBtn.iconTint =
                ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[2])
        }
        if (DeviceUtils.hasRecentAppsPermission(this)) {
            recentAppsBtn.setIconResource(R.drawable.ic_granted)
            recentAppsBtn.iconTint =
                ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[0])
        }
        if (DeviceUtils.isServiceRunning(this, NotificationService::class.java)) {
            notificationsBtn.setIconResource(R.drawable.ic_settings)
            notificationsBtn.iconTint =
                ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[0])
        }
        hasStoragePermission = DeviceUtils.hasStoragePermission(this)
        if (hasStoragePermission) {
            storageBtn.setIconResource(R.drawable.ic_granted)
            storageBtn.iconTint = ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[0])
        }
        settingsOverlaysAllowed = DeviceUtils.getSettingsOverlaysAllowed(this)
        if (settingsOverlaysAllowed) {
            settingsOverlays.setIconResource(R.drawable.ic_granted)
            settingsOverlays.iconTint =
                ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[0])
        }
        val hasWriteSettingsPermission = DeviceUtils.hasWriteSettingsPermission(this)
        if (hasWriteSettingsPermission) {
            secureBtn.setIconResource(R.drawable.ic_granted)
            secureBtn.iconTint = ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[0])
        }
        hasShizukuPermission = DeviceUtils.hasShizukuPermission()
        if (hasShizukuPermission) {
            shizukuBtn.setIconResource(R.drawable.ic_granted)
            shizukuBtn.iconTint = ColorStateList.valueOf(ColorUtils.getThemeColors(this, false)[0])
        }
    }

    private fun showPermissionInfoDialog(
        permission: Int,
        description: Int,
        grantMethod: KFunction0<Unit>?,
        granted: Boolean
    ) {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
        dialogBuilder.setTitle(permission)
        dialogBuilder.setMessage(description)
        if (!granted)
            dialogBuilder.setPositiveButton(R.string.grant) { _, _ -> grantMethod!!.invoke() }
        else dialogBuilder.setPositiveButton(R.string.ok, null)
        dialogBuilder.show()
    }

    private fun showAccessibilityDialog() {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
        dialogBuilder.setTitle(R.string.accessibility_service)
        dialogBuilder.setMessage(R.string.accessibility_service_desc)
        if (DeviceUtils.hasWriteSettingsPermission(this)) {
            dialogBuilder.setPositiveButton(R.string.enable) { _, _ ->
                DeviceUtils.enableService(this)
                Handler(mainLooper).postDelayed({ updatePermissionsStatus() }, 500)
            }
            dialogBuilder.setNegativeButton(R.string.disable) { _, _ ->
                DeviceUtils.disableService(this)
                Handler(mainLooper).postDelayed({ updatePermissionsStatus() }, 500)
            }
        } else {
            dialogBuilder.setPositiveButton(R.string.manage) { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                Toast.makeText(this, R.string.enable_access_help, Toast.LENGTH_LONG).show()
            }
        }
        dialogBuilder.setNeutralButton(R.string.help) { _, _ ->
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    "https://github.com/mayank-sarathe/MackDex#setup".toUri()
                )
            )
        }
        dialogBuilder.show()
    }

    companion object {
        private const val WELCOME_SHOWN = "permission_intro_shown"   // not the creator-welcome key of AccountActivity
        private const val REQUEST_NOTIFICATIONS = 77
        /** Whether MackDex's settings screen is the one being used right now. */
        @Volatile
        var isShowing = false
            private set
    }
}
