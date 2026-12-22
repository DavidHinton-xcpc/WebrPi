package app.webrpi.shell

import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Raises a system notification when a session on the configured node finishes,
 * stops, or pauses for the user.
 *
 * The page draws its own in-app banner, but a WebView cannot post an Android
 * notification and its scripts are paused with the activity. This watcher is
 * native and keeps its own connection, so a finished run still surfaces while
 * the app is in the background.
 *
 * Protocol, as the deployed front end uses it:
 *  - `GET {base}/api/v1/live/events?push=1` is a node-wide stream. It emits a
 *    `sessions_changed` event whenever the session registry moves, and a
 *    comment line every 15 s as a keep-alive. `push=1` is required: the node
 *    answers 400 without it. The event is only a wake-up signal and carries
 *    no session data.
 *  - `GET {base}/api/v1/sessions` is the source of truth for `status`,
 *    `lastTurnEndedAt` and `latestSettlement`.
 *
 * The stream only decides when the list is read; it is never relied on for
 * what is reported. The list is re-read on a `sessions_changed` event, on
 * every keep-alive comment, and on the socket read timeout when a stream
 * stays silent. That way a run that begins and ends between two events is
 * still seen, and a stream that stops delivering events only delays a report
 * by one refresh interval (about 15-18 s).
 *
 * The tracker state is persisted through [SessionWatchState], so a watcher
 * that the system kills and restarts (or a one-shot watchdog check) keeps its
 * baseline and catches up on runs that ended while it was gone.
 *
 * No credential is stored here. The session cookie the user already
 * established in the WebView is read through CookieManager when a request is
 * made; once it expires the watcher waits until the user signs in again.
 */
class SessionNotifier(private val context: Context, private val notifications: SessionNotifications) {
    private val started = AtomicBoolean(false)
    // All state below is guarded by the companion GATE, shared by every
    // notifier instance: the service loop and a one-shot watchdog check can
    // otherwise read the same snapshot, both announce it, and overwrite each
    // other's baseline.
    private val tracker = SettlementTracker()
    private val state = SessionWatchState(context)
    private var base = ""
    private var thread: Thread? = null
    /** The open live stream, if any. Disconnecting it unblocks the reader. */
    @Volatile private var stream: HttpURLConnection? = null
    /** Set by [poke]: the next pause returns at once so the list is read now. */
    @Volatile private var poked = false
    /** Set by [poke]: the open stream should return for an immediate read. */
    @Volatile private var pokedStream = false

    /**
     * Wall-clock time of the last successful read of the session list, in
     * milliseconds; 0 before the first one.
     *
     * Exposed because the watcher can be frozen by the system without any
     * error: the thread is simply not scheduled. The time since this is then
     * the only sign of it, and the background management sheet shows it.
     */
    @Volatile var lastCheckedAt = 0L
        private set

    /** Starts the watcher, or retargets it when the node changed. */
    fun start(origin: String) {
        val next = origin.trimEnd('/')
        val retarget: Boolean
        synchronized(GATE) {
            retarget = base != next
            if (retarget) {
                base = next
                state.setOrigin(next)
                // The snapshot belongs to the old node (setOrigin drops it);
                // clear the in-memory copy so a restart does not carry it
                // across either. The first read for the new node is a fresh
                // baseline.
                tracker.reset()
                stream?.disconnect() // leave the old node's stream
            }
        }
        if (started.get()) {
            // A previous loop that died on an unexpected error must not leave
            // the service alive with nobody reading the list.
            if (thread?.isAlive != true) {
                started.set(false)
            } else {
                // Any start/re-entry asks the live loop for an immediate read,
                // so returning to the app or a watchdog nudge catches up at once.
                poke()
                return
            }
        }
        if (!started.compareAndSet(false, true)) return
        notifications.ensureChannel()
        thread = Thread({ run() }, "rpi-session-notifier").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        synchronized(GATE) {
            base = ""
            GATE.notifyAll()
        }
        stream?.disconnect()
    }

    /** Asks the running loop to read the list now without dropping the stream. */
    fun poke() {
        poked = true
        pokedStream = true
        stream?.disconnect()
        synchronized(GATE) { GATE.notifyAll() }
    }

    private fun run() {
        var announcedWait = false
        while (started.get()) {
            try {
                val target = synchronized(GATE) { base }
                if (target.isEmpty()) {
                    if (!pause(1_000)) return
                    continue
                }
                val sessions = readSessions(target)
                if (sessions == null) {
                    // Not signed in yet (401), or the node is unreachable. A
                    // baseline taken now would be wrong, so wait and try again;
                    // a poked read (the "check now" action) returns at once.
                    if (!announcedWait) {
                        announcedWait = true
                        Log.w(TAG, "session list not readable yet; waiting for sign-in or network")
                    }
                    if (!pause(RETRY_MS)) return
                    continue
                }
                announcedWait = false
                apply(target, sessions)
                waitForChange(target)
                if (!pause(RECONNECT_MS)) return
            } catch (error: Throwable) {
                // A worker thread cannot report an uncaught exception to
                // anyone; without this catch it would simply die and leave the
                // foreground service posting a stale "watching" notification.
                Log.e(TAG, "session watch loop failed; retrying", error)
                if (!pause(RETRY_MS)) return
            }
        }
    }

    /**
     * Reads the list for [target] and applies it; a failed read is ignored.
     * A 401 here does not stop the stream from being watched: if the session
     * expired, the cookie is refreshed in the WebView when the user signs in
     * and the next refresh succeeds.
     */
    private fun refresh(target: String) {
        val sessions = try {
            readSessions(target)
        } catch (error: Throwable) {
            Log.e(TAG, "session list refresh threw", error)
            null
        }
        if (sessions == null) {
            Log.w(TAG, "session list refresh failed")
            return
        }
        apply(target, sessions)
    }

    /**
     * Feeds one session list read through the tracker, posts whatever it
     * decided, and persists the new state. The snapshot is saved before the
     * notification is posted: a process killed between the two must not report
     * the same run again when it restarts.
     */
    private fun apply(target: String, sessions: String) {
        val events = synchronized(GATE) {
            // The node may have been changed while the read was in flight.
            if (base != target) return@synchronized emptyList()
            val now = System.currentTimeMillis()
            lastCheckedAt = now
            state.setLastCheckedAt(now)
            // The persisted snapshot is the single source of truth, so a
            // long-lived watcher and a one-shot watchdog check never announce
            // the same run twice.
            tracker.reset()
            state.tracker()?.let { tracker.restore(it) }
            val wasPrimed = tracker.isPrimed
            val next = tracker.update(sessions)
            state.saveTracker(tracker.snapshot())
            if (!wasPrimed) Log.i(TAG, "watching $target")
            next
        }
        if (events.isNotEmpty()) Log.i(TAG, "session settlements to report: ${events.size}")
        // NotificationManager is safe to call from this worker thread.
        events.forEach { event ->
            try {
                notifications.notify(event)
            } catch (error: Throwable) {
                Log.e(TAG, "could not post notification", error)
            }
        }
    }

    /** One session list document, or null when it cannot be read. */
    private fun readSessions(target: String): String? =
        readSessions(target, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS)

    private fun readSessions(target: String, connectTimeout: Int, readTimeout: Int): String? {
        val connection = connect(target + PATH_SESSIONS, "application/json", readTimeout, connectTimeout)
        return try {
            if (connection.responseCode != 200) null
            else connection.inputStream.use { it.readBytes().toString(StandardCharsets.UTF_8) }
        } catch (cause: IOException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Reads the live stream until the node reports a change, the stream ends,
     * or the link stops delivering anything.
     *
     * The stream is only a way to wake up promptly; the session list read
     * after it is what decides what to report. A read timeout means the
     * connection is open but silent: refresh on the same connection instead
     * of tearing it down, because on a mobile network agents and proxies can
     * hold the socket open while no keep-alive or event is delivered. A named
     * event refreshes in place too: the node greets every new stream with
     * `sessions_changed`, so reconnecting on each event would be a tight
     * reconnect loop. Only a closed/failed stream reconnects.
     */
    private fun waitForChange(target: String) {
        val connection = connect(target + PATH_LIVE, "text/event-stream", STREAM_TIMEOUT_MS, CONNECT_TIMEOUT_MS)
        stream = connection
        pokedStream = false
        try {
            if (connection.responseCode != 200) {
                pause(RETRY_MS)
                return
            }
            val reader = connection.inputStream.bufferedReader(StandardCharsets.UTF_8)
            val sse = SseReader.from(reader)
            while (started.get()) {
                val frame = try {
                    sse.next()
                } catch (_: SocketTimeoutException) {
                    // Silent stream: the socket is still open, but no event
                    // or keep-alive arrived. Refresh on the same connection
                    // instead of tearing it down (reconnecting would also
                    // replay the node's greeting `sessions_changed` event).
                    refresh(target)
                    if (pokedStream) return
                    continue
                }
                when (frame) {
                    // The node greets every stream with `sessions_changed`
                    // and sends another on each change. Refresh in place; do
                    // not reconnect on every event or a greeting would cause
                    // an endless reopen loop.
                    is SseReader.Frame.Event -> refresh(target)
                    // 15 s keep-alive comment: refresh in case an event was lost.
                    SseReader.Frame.KeepAlive -> refresh(target)
                    SseReader.Frame.End -> return
                }
                if (pokedStream) return
            }
        } catch (_: IOException) {
            // Dropped link or a stopped watcher. The loop reconnects.
        } finally {
            if (stream === connection) stream = null
            connection.disconnect()
        }
    }

    private fun connect(url: String, accept: String, readTimeout: Int, connectTimeout: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            this.connectTimeout = connectTimeout
            this.readTimeout = readTimeout
            setRequestProperty("accept", accept)
            setRequestProperty("x-rpi-web", "1")
            CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("cookie", it) }
        }

    /** Sleeps unless stopped or poked. Returns false only when stopped. */
    private fun pause(millis: Long): Boolean {
        val deadline = System.currentTimeMillis() + millis
        while (started.get()) {
            if (poked) {
                poked = false
                return true
            }
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return true
            try {
                synchronized(GATE) { GATE.wait(left.coerceAtLeast(1)) }
            } catch (_: InterruptedException) {
                // Not used for control; loop and re-check.
            }
        }
        return false
    }

    companion object {
        /** Serialises tracker updates across the service and one-shot checks. */
        private val GATE = Object()

        private const val TAG = "SessionNotifier"
        private const val PATH_SESSIONS = "/api/v1/sessions"
        private const val PATH_LIVE = "/api/v1/live/events?push=1"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
        /** Socket read timeout on the live stream: a little past the node's
         *  15 s keep-alive, so a silent stream still refreshes about twice a
         *  minute without tearing the connection down. */
        private const val STREAM_TIMEOUT_MS = 18_000
        private const val RETRY_MS = 5_000L
        /** Pause between a stream ending and the list being read again. */
        private const val RECONNECT_MS = 1_000L

        /** Short bounds for a one-shot check from the watchdog alarm. */
        private const val ONCE_CONNECT_TIMEOUT_MS = 5_000
        private const val ONCE_READ_TIMEOUT_MS = 5_000

        /**
         * Reads the session list once, reports anything new, and returns.
         * Used by the watchdog alarm when the foreground service could not be
         * started, so a finished run still reaches the notification shade.
         */
        @JvmStatic
        fun checkOnce(context: Context, origin: String) {
            val app = context.applicationContext
            val target = origin.trimEnd('/')
            if (target.isEmpty()) return
            val notifications = SessionNotifications(app)
            notifications.ensureChannel()
            val watcher = SessionNotifier(app, notifications)
            val sessions = watcher.readSessions(target, ONCE_CONNECT_TIMEOUT_MS, ONCE_READ_TIMEOUT_MS)
            val state = SessionWatchState(app)
            if (sessions == null) {
                Log.w(TAG, "one-shot check could not read the session list")
                return
            }
            val now = System.currentTimeMillis()
            val events = synchronized(GATE) {
                state.setLastCheckedAt(now)
                val tracker = SettlementTracker()
                state.tracker()?.let { tracker.restore(it) }
                val next = tracker.update(sessions)
                state.saveTracker(tracker.snapshot())
                next
            }
            Log.i(TAG, "one-shot check read the session list; ${events.size} new")
            SessionWatchState(app).noteWatchdog(now)
            events.forEach { event ->
                try {
                    notifications.notify(event)
                } catch (error: Throwable) {
                    Log.e(TAG, "could not post one-shot notification", error)
                }
            }
        }
    }
}
