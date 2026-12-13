package app.webrpi.shell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Keeps the session watcher running while the app is in the background.
 *
 * Without this the system freezes the app's threads and network soon after
 * the screen goes off. Measured on a phone: over two hours the watcher was
 * not polling at all for 53% of the time, in stretches of up to 12 minutes,
 * so runs that ended inside one of those stretches were reported late or not
 * at all. A foreground service is the one arrangement Android lets run
 * indefinitely, at the price of a standing notification, which it shows here.
 *
 * `remoteMessaging` is the type for a continuing connection that relays
 * messages between devices. It has no time limit, unlike `dataSync`, which
 * the system stops after six hours in the background.
 */
class SessionWatchService : Service() {
    private var notifier: SessionNotifier? = null
    private val main = Handler(Looper.getMainLooper())
    private var origin = ""

    /** Re-posts the standing notification with how long ago the last check was. */
    private val refresh = object : Runnable {
        override fun run() {
            if (origin.isNotEmpty()) startInForeground()
            main.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifier = SessionNotifier(SessionNotifications(applicationContext))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A restart after the process was killed arrives with no intent: the
        // origin is kept from the last real start.
        val origin = intent?.getStringExtra(EXTRA_ORIGIN)
            ?: getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(KEY_ORIGIN, null)
        if (origin.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // First, before anything that could take time: the system gives a
        // started foreground service about five seconds to show its
        // notification, and throws if it does not.
        this.origin = origin
        startInForeground()
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putString(KEY_ORIGIN, origin).apply()
        notifier?.start(origin)
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, REFRESH_MS)
        return START_STICKY
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(ONGOING_CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    ONGOING_CHANNEL_ID,
                    getString(R.string.session_ongoing_name),
                    // Lowest importance: listed, but silent and not a heads-up.
                    NotificationManager.IMPORTANCE_MIN,
                ),
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val language = ShellLanguage.current
        val last = notifier?.lastCheckedAt ?: 0L
        val text = when {
            // Wall-clock time, so a stretch of being frozen shows up as a
            // gap rather than as no time having passed.
            last == 0L -> Strings[language, "watch_waiting"]
            System.currentTimeMillis() - last < FRESH_MS -> Strings[language, "watch_fresh"]
            else -> Strings.format(language, "watch_late", since(language, last))
        }
        val notification = Notification.Builder(this, ONGOING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_session_notification)
            .setContentTitle(Strings[language, "watch_title"])
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
        // The typed overload is from API 29, and the remoteMessaging type
        // from API 34; before that the type is simply not declared.
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * The user swiped the app away. Staying alive would be a service nobody
     * can see or reach, so the watch ends with the task.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    /** "3 minutes", "over an hour": coarse on purpose, it only needs to show a gap. */
    private fun since(language: String, then: Long): String {
        val minutes = (System.currentTimeMillis() - then) / 60_000
        return when {
            minutes < 1 -> Strings[language, "watch_under_minute"]
            minutes < 60 -> Strings.format(language, "watch_minutes", minutes.toInt())
            else -> Strings.format(language, "watch_hours", (minutes / 60).toInt())
        }
    }

    override fun onDestroy() {
        main.removeCallbacks(refresh)
        notifier?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val PREFERENCES = "session_watch"
        private const val KEY_ORIGIN = "origin"
        private const val NOTIFICATION_ID = 7101
        /** How often the standing notification is re-posted. */
        private const val REFRESH_MS = 15_000L
        /** A check this recent counts as current. */
        private const val FRESH_MS = 45_000L
        const val ONGOING_CHANNEL_ID = "session_watch"
        const val EXTRA_ORIGIN = "app.webrpi.shell.EXTRA_ORIGIN"

        /** Starts the service, or retargets it when the node changed. */
        fun start(context: Context, origin: String) {
            context.startForegroundService(
                Intent(context, SessionWatchService::class.java).putExtra(EXTRA_ORIGIN, origin),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SessionWatchService::class.java))
        }
    }
}
