package app.webrpi.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Wakes the session watch on its watchdog alarm (and on the notification's
 * "Check now" action).
 *
 * When the foreground service is still running the alarm only asks it to read
 * the session list again. When the service was frozen or killed, the alarm
 * first tries to start it again and then reads the list itself: a background
 * foreground-service start is refused on Android 12+ unless the app is allowed
 * to run in the background, and the one-shot read still reports a finished run.
 * Both paths share the tracker snapshot, so an event is never reported twice.
 */
class SessionWatchAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val origin = SessionWatchState(app).origin()
        if (origin.isBlank()) return
        // Re-arm first, so a failure below cannot end the watchdog.
        SessionWatchAlarm.schedule(app)
        if (SessionWatchService.poke()) {
            Log.i(TAG, "watchdog poked the running service")
            return
        }
        if (SessionWatchService.start(app, origin)) {
            Log.i(TAG, "watchdog restarted the foreground service")
            return
        }
        // The system refused a foreground-service start from the background
        // (Android 12+). One read with short timeouts still reports a run
        // that ended since the last check.
        val pending = goAsync()
        Thread({
            try {
                SessionNotifier.checkOnce(app, origin)
                SessionWatchState(app).noteWatchdog(System.currentTimeMillis())
                Log.i(TAG, "watch service refused in the background; used a one-shot check")
            } finally {
                pending.finish()
            }
        }, "rpi-session-watchdog").apply { isDaemon = true }.start()
    }

    companion object {
        private const val TAG = "SessionWatchAlarm"
        const val ACTION_CHECK = "app.webrpi.shell.ACTION_CHECK"
    }
}
