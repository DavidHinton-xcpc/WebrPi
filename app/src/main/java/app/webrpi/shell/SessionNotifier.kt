package app.webrpi.shell

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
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
 * what is reported. Whatever happens to it, the loop comes back to reading
 * the list within about one keep-alive interval, and a run's end is
 * recognised from the list itself (see [SettlementTracker]).
 *
 * No credential is stored here. The session cookie the user already
 * established in the WebView is read through CookieManager when a request is
 * made; once it expires the watcher waits until the user signs in again.
 */
class SessionNotifier(private val notifications: SessionNotifications) {
    private val started = AtomicBoolean(false)
    private val lock = Object()
    private val tracker = SettlementTracker()
    private val main = Handler(Looper.getMainLooper())
    private var base = ""
    private var thread: Thread? = null
    /** The open live stream, if any. Disconnecting it unblocks the reader. */
    @Volatile private var stream: HttpURLConnection? = null

    /**
     * Wall-clock time of the last successful read of the session list, in
     * milliseconds; 0 before the first one.
     *
     * Exposed because the watcher can be frozen by the system without any
     * error: the thread is simply not scheduled. The time since this is then
     * the only sign of it, and the standing notification shows it.
     */
    @Volatile var lastCheckedAt = 0L
        private set

    /** Starts the watcher, or retargets it when the node changed. */
    fun start(origin: String) {
        val next = origin.trimEnd('/')
        synchronized(lock) {
            if (base != next) {
                base = next
                tracker.reset()
                stream?.disconnect() // leave the old node's stream
            }
        }
        if (started.get()) return
        if (!started.compareAndSet(false, true)) return
        notifications.ensureChannel()
        thread = Thread({ run() }, "rpi-session-notifier").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        synchronized(lock) { base = ""; (lock as Object).notifyAll() }
        stream?.disconnect()
    }

    private fun run() {
        var primed = false
        var announcedWait = false
        while (started.get()) {
            val target = synchronized(lock) { base }
            if (target.isEmpty()) {
                if (!pause(1_000)) return
                continue
            }
            val sessions = readSessions(target)
            if (sessions != null) lastCheckedAt = System.currentTimeMillis()
            if (sessions == null) {
                // Not signed in yet (401), or the node is unreachable. A
                // baseline taken now would be wrong, so wait and try again.
                if (!announcedWait) {
                    announcedWait = true
                    Log.i(TAG, "session list not readable yet; waiting for sign-in or network")
                }
                if (!pause(RETRY_MS)) return
                continue
            }
            announcedWait = false
            val events = tracker.update(sessions)
            // The page draws its own banner, but only while it is visible:
            // a WebView in the background is paused and shows nothing.
            if (primed && events.isNotEmpty()) main.post { events.forEach { notifications.notify(it) } }
            if (!primed) Log.i(TAG, "watching $target")
            primed = true
            waitForChange(target)
            if (!pause(RECONNECT_MS)) return
        }
    }

    /** One session list document, or null when it cannot be read. */
    private fun readSessions(target: String): String? {
        val connection = connect(target + PATH_SESSIONS, "application/json", READ_TIMEOUT_MS)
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
     * Blocks until the node reports a change, the stream ends, or the link
     * stops delivering anything.
     *
     * The stream is only a way to wake up promptly; the session list read
     * after it is what decides what to report. So this is bounded however the
     * stream behaves, and the caller re-reads the list every time it returns.
     *
     * On a mobile network the stream is not dependable. Looking at what
     * actually reached a phone: the same build alternated between the first
     * event arriving at once and nothing at all arriving before an
     * intermediary cut the connection at 60 s. During such a stretch the list
     * was only re-read when that cut happened, and a run that began and ended
     * inside it was never seen. The read timeout is therefore kept close to
     * the keep-alive interval (15 s) so a silent stream costs about that much
     * and no more.
     */
    private fun waitForChange(target: String) {
        val connection = connect(target + PATH_LIVE, "text/event-stream", STALE_MS)
        stream = connection
        try {
            if (connection.responseCode != 200) {
                pause(RETRY_MS)
                return
            }
            val reader = BufferedReader(InputStreamReader(connection.inputStream, StandardCharsets.UTF_8), 4096)
            // Returns at the first real event; null when the stream ends or the
            // socket timeout fires because no keep-alive arrived in time.
            SseReader.from(reader).next()
        } catch (cause: IOException) {
            // Dropped link or a stopped watcher. The loop reconnects.
        } finally {
            stream = null
            connection.disconnect()
        }
    }

    private fun connect(url: String, accept: String, readTimeout: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            this.readTimeout = readTimeout
            setRequestProperty("accept", accept)
            setRequestProperty("x-rpi-web", "1")
            CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("cookie", it) }
        }

    /** Sleeps unless stopped. Returns false only when the watcher was stopped. */
    private fun pause(millis: Long): Boolean {
        val deadline = System.currentTimeMillis() + millis
        while (started.get()) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return true
            try {
                synchronized(lock) { (lock as Object).wait(left.coerceAtLeast(1)) }
            } catch (_: InterruptedException) {
                // Not used for control; loop and re-check.
            }
        }
        return false
    }

    companion object {
        private const val TAG = "SessionNotifier"
        private const val PATH_SESSIONS = "/api/v1/sessions"
        private const val PATH_LIVE = "/api/v1/live/events?push=1"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
        /** Nothing received for this long means the stream is not delivering.
         *  One keep-alive interval plus half of the next. */
        private const val STALE_MS = 22_000
        private const val RETRY_MS = 15_000L
        /** Pause between a stream ending and the list being read again. */
        private const val RECONNECT_MS = 1_000L
    }
}
