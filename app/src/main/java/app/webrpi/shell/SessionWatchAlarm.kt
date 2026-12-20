package app.webrpi.shell

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * The watch's watchdog alarm.
 *
 * A foreground service is the main way the watch stays alive, but a phone can
 * still freeze or kill it once the app is in the background and the screen is
 * off. An allow-while-idle alarm is the one wake-up the system delivers even
 * then (needs no exact-alarm access), so it is scheduled whenever the watch is
 * on and re-armed by every firing.
 */
object SessionWatchAlarm {
    private const val REQUEST_CODE = 7102

    /** How often the watchdog wakes the watcher while the screen is off. */
    const val INTERVAL_MS = 2 * 60_000L

    fun schedule(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(AlarmManager::class.java) ?: return
        val trigger = SystemClock.elapsedRealtime() + INTERVAL_MS
        val operation = pending(app)
        // Allow-while-idle needs no special access and fires even in Doze,
        // though the system spaces it out to its own maintenance intervals.
        try {
            manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, operation)
        } catch (_: SecurityException) {
            manager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, operation)
        }
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(AlarmManager::class.java) ?: return
        manager.cancel(pending(app))
    }

    private fun pending(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app,
        REQUEST_CODE,
        Intent(app, SessionWatchAlarmReceiver::class.java).setAction(SessionWatchAlarmReceiver.ACTION_CHECK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
