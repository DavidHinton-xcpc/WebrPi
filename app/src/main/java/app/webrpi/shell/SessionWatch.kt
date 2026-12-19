package app.webrpi.shell

import android.content.Context

/**
 * The one place that decides whether the session watch is on.
 *
 * The watch itself runs in [SessionWatchService], a foreground service, so
 * that it keeps going once the app leaves the screen. Before it was tied to
 * the activity's process and simply froze with it: measured on a phone, it
 * was not polling for 53% of two hours in the background. The cost is a
 * standing notification, which the system requires for a foreground service.
 *
 * The watch is backed up by a wake lock and a watchdog alarm (see
 * [SessionWatchService]), and its state is persisted (see
 * [SessionWatchState]) so a restart catches up rather than starting over.
 *
 * The page reports finished runs with a banner of its own while it is
 * visible. Notifications are posted regardless: holding them back while the
 * page was on screen raced with the app being left, and a run finishing at
 * that moment was then reported nowhere at all.
 */
object SessionWatch {
    /** The node the watch was last asked to follow; empty when stopped. */
    @Volatile var currentOrigin: String = ""
        private set

    /** Starts the watch, or retargets it when the node changed. */
    @Synchronized
    fun start(context: Context, origin: String) {
        currentOrigin = origin
        val state = SessionWatchState(context)
        state.setOrigin(origin)
        SessionWatchAlarm.schedule(context)
        SessionWatchService.start(context, origin)
    }

    /** Stops the watch and with it the standing notification. */
    @Synchronized
    fun stop(context: Context) {
        currentOrigin = ""
        SessionWatchService.stop(context)
    }
}
