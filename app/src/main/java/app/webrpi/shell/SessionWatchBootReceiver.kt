package app.webrpi.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Brings the session watch back after a reboot or an app update.
 *
 * The node and the tracker snapshot are kept in preferences, so the restarted
 * watch still reports runs that ended while the phone was restarting.
 */
class SessionWatchBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> return
        }
        val app = context.applicationContext
        val origin = SessionWatchState(app).origin()
        if (origin.isBlank()) return
        // The system alarm is cleared on reboot; re-arm it in both paths.
        SessionWatchAlarm.schedule(app)
        if (SessionWatchService.start(app, origin)) return
        // Android 15 refuses dataSync/camera/microphone foreground starts
        // from BOOT_COMPLETED (specialUse is not on that list), but a vendor
        // container may still refuse it; one read reports a run that ended
        // meanwhile if the start did not happen.
        val pending = goAsync()
        Thread({
            try {
                SessionNotifier.checkOnce(app, origin)
            } finally {
                pending.finish()
            }
        }, "rpi-session-watchdog").apply { isDaemon = true }.start()
    }
}
