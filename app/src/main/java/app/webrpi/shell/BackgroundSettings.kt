package app.webrpi.shell

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * The system switches that decide whether the session watch survives in the
 * background: the battery-optimization exemption and the notification
 * permission.
 *
 * Phones with vendor background managers gate apps beyond the standard
 * Android settings. Huawei's HarmonyOS 4.x and EMUI have "应用启动管理", where
 * an app must be switched to manual management with background activity
 * allowed; HarmonyOS 5+ removed that page and manages app launches itself
 * (the background sheet tells the user this rather than sending them to a
 * screen that no longer exists). [openVendorStartupSettings] tries the known
 * vendor pages in order and falls back to the app's system details.
 */
object BackgroundSettings {
    fun ignoringBatteryOptimizations(context: Context): Boolean {
        val power = context.getSystemService(PowerManager::class.java) ?: return true
        return power.isIgnoringBatteryOptimizations(context.applicationContext.packageName)
    }

    fun notificationsEnabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled()
    }

    /**
     * Huawei/Honor devices (HarmonyOS / EMUI / MagicOS). This cannot tell
     * HarmonyOS 4.x from 5+ reliably, so callers must give both the 4.x
     * launch-management path and the 5+ no-such-menu guidance.
     */
    fun isHuaweiFamily(): Boolean {
        val manufacturer = android.os.Build.MANUFACTURER.lowercase()
        val brand = android.os.Build.BRAND.lowercase()
        return manufacturer.contains("huawei") || manufacturer.contains("honor") ||
            brand.contains("huawei") || brand.contains("honor")
    }

    /** Asks for the battery-optimization exemption, else opens the system list. */
    fun openBatterySettings(context: Context) {
        val app = context.applicationContext
        if (!ignoringBatteryOptimizations(app)) {
            val ask = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + app.packageName),
            )
            if (launch(app, ask)) return
        }
        if (!launch(app, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) openAppDetails(app)
    }

    fun openNotificationSettings(context: Context) {
        val app = context.applicationContext
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
        if (!launch(app, intent)) openAppDetails(app)
    }

    /** Huawei/Honor launch management on HarmonyOS 4.x/EMUI; other vendors' starts. */
    fun openVendorStartupSettings(context: Context) {
        val app = context.applicationContext
        val candidates = listOf(
            // HarmonyOS 4.x / EMUI
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
            // Xiaomi / OPPO / vivo / Samsung
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
        )
        for (component in candidates) {
            val intent = Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch(app, intent)) return
        }
        openAppDetails(app)
    }

    private fun openAppDetails(context: Context) {
        launch(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)),
        )
    }

    private fun launch(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
