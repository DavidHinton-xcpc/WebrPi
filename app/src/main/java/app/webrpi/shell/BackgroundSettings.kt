package app.webrpi.shell

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

/**
 * The system switches that decide whether the session watch survives in the
 * background: the battery-optimization exemption and the notification
 * permission. Phones such as Huawei's HarmonyOS also gate background apps on
 * their own launch-management page; [openBatterySettings] falls back to the
 * app's system details where the standard request is not handled, and the
 * settings sheet carries a line pointing at the vendor page.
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
