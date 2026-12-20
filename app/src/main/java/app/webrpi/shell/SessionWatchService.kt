package app.webrpi.shell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log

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
 * The manifest declares `mediaPlayback|connectedDevice|specialUse|remoteMessaging`
 * and the typed start below tries those types in order until the system
 * accepts one. `mediaPlayback` may be mapped by the Droitong container to the HarmonyOS
 * audioPlayback continuous task (not verified on a real device), so the
 * service keeps a silent AudioTrack active while watching and tests that
 * type first. `connectedDevice` needs only the Wi-Fi permissions the Wi-Fi
 * lock already uses and is reported to survive in vendor containers. `specialUse` is the catch-all with no
 * time limit (unlike `dataSync`, stopped after six hours on Android 15+).
 * `remoteMessaging` is the last fallback for Android 14 devices or containers
 * that reject the combination. None of these types is verified to prevent
 * Droitong from freezing the app. The node's live stream is read on a foreground
 * thread and refreshed from keep-alives, so the service is not relying on the
 * stream alone to notice a finished run.
 *
 * A foreground service alone does not survive every vendor's background
 * policy (HarmonyOS and EMUI are known to freeze even these once the task is
 * swiped away, unless the user lets the app run in the background). Three
 * things back it up:
 *  - `stopWithTask="false"` plus no `stopSelf()` in [onTaskRemoved]: the
 *    service outlives the task, so swiping the app away does not end it;
 *  - a partial wake lock held while the watch is on, so the CPU is not put
 *    to sleep between the socket's keep-alives;
 *  - a watchdog alarm ([SessionWatchAlarm]) every few minutes that re-arms
 *    itself and pokes or restarts this service, and does a one-shot check if
 *    the system refuses the restart.
 */
class SessionWatchService : Service() {
    private var notifier: SessionNotifier? = null
    private val main = Handler(Looper.getMainLooper())
    private var origin = ""
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null
    private var silent: AudioTrack? = null

    /** Re-posts the standing notification with how long ago the last check was. */
    private val refresh = object : Runnable {
        override fun run() {
            if (origin.isNotEmpty()) {
                try {
                    startInForeground()
                } catch (error: RuntimeException) {
                    Log.w(TAG, "ongoing notification refresh failed: ${error.javaClass.simpleName}")
                }
            }
            main.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifier = SessionNotifier(applicationContext, SessionNotifications(applicationContext))
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A restart after the process was killed arrives with no intent: the
        // origin is kept from the last real start.
        val origin = intent?.getStringExtra(EXTRA_ORIGIN)
            ?: SessionWatchState(this).origin()
        if (origin.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // First, before anything that could take time: the system gives a
        // started foreground service about five seconds to show its
        // notification, and throws if it does not.
        this.origin = origin
        acquireSilentPlayback()
        val foreground = try {
            startInForeground()
            true
        } catch (error: RuntimeException) {
            // Android 12+ can refuse a foreground start from the background
            // (ForegroundServiceStartNotAllowedException). The one-shot check
            // in the alarm receiver still reports this cycle's run.
            Log.w(TAG, "foreground start refused: ${error.javaClass.simpleName}")
            false
        }
        if (!foreground) {
            // No standing notification could be posted. Keep the watchdog
            // armed and make this cycle's read from a worker thread instead.
            SessionWatchAlarm.schedule(this)
            Thread({ SessionNotifier.checkOnce(applicationContext, origin) }, "rpi-session-watchdog")
                .apply { isDaemon = true }.start()
            stopSelf()
            return START_NOT_STICKY
        }
        SessionWatchState(this).setOrigin(origin)
        SessionWatchAlarm.schedule(this)
        acquireWakeLock()
        acquireWifiLock()
        notifier?.start(origin)
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, REFRESH_MS)
        return START_STICKY
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java) ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "webrpi:session-watch").apply {
            setReferenceCounted(false)
            try {
                acquire()
            } catch (_: SecurityException) {
                // Without the permission the service still runs while awake.
            }
        }
    }

    /**
     * Keeps Wi-Fi from dropping into power-save between checks. On a mobile
     * network there is no Wi-Fi lock to take and the wake lock alone applies.
     */
    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        val wifi = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java) ?: return
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wifi.createWifiLock(mode, "webrpi:session-watch").apply {
            setReferenceCounted(false)
            try {
                acquire()
            } catch (_: SecurityException) {
                // Wi-Fi lock is a best-effort aid, not required for the watch.
            }
        }
    }

    /**
     * Keeps an inaudible AudioTrack active while the watch runs. The
     * mediaPlayback foreground type then describes an actual playback, and
     * the Droitong container may map it to a HarmonyOS audioPlayback
     * continuous task (this mapping is a hypothesis, not verified on the
     * device). No audio focus is requested, so music playing in another app
     * is not interrupted; the track is silent.
     */
    private fun acquireSilentPlayback() {
        if (silent != null || Build.VERSION.SDK_INT < 34) return
        try {
            val frames = SAMPLE_RATE
            val bufferBytes = frames * 2 // mono 16-bit PCM
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setSampleRate(SAMPLE_RATE)
                .build()
            val track = if (Build.VERSION.SDK_INT >= 26) {
                AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(attributes, format, bufferBytes, AudioTrack.MODE_STATIC, 0)
            }
            val silence = ShortArray(frames)
            track.write(silence, 0, silence.size)
            track.setLoopPoints(0, frames, -1)
            track.play()
            silent = track
        } catch (error: Throwable) {
            Log.w(TAG, "silent playback unavailable: ${error.javaClass.simpleName}")
        }
    }

    private fun releaseSilentPlayback() {
        silent?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            try {
                it.release()
            } catch (_: RuntimeException) {
            }
        }
        silent = null
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        wifiLock?.let { if (it.isHeld) it.release() }
        wifiLock = null
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(ONGOING_CHANNEL_ID) == null) {
            // A channel's importance cannot be raised once created, and 0.2.38
            // and earlier created the old id with IMPORTANCE_MIN, which some
            // vendors (HarmonyOS among them) hide from the status bar. Use a
            // fresh id so an update gets the visible-but-silent channel.
            manager.deleteNotificationChannel(LEGACY_ONGOING_CHANNEL_ID)
            manager.createNotificationChannel(
                NotificationChannel(
                    ONGOING_CHANNEL_ID,
                    getString(R.string.session_ongoing_name),
                    // LOW rather than MIN: MIN is hidden from the status bar
                    // by some vendors, including HarmonyOS, which hides the
                    // only sign that the watch is alive. LOW is listed but
                    // silent and never heads-up.
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setSound(null, null)
                    setShowBadge(false)
                },
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val checkNow = PendingIntent.getBroadcast(
            this,
            CHECK_REQUEST_CODE,
            Intent(this, SessionWatchAlarmReceiver::class.java).setAction(SessionWatchAlarmReceiver.ACTION_CHECK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val language = ShellLanguage.current
        // Prefer the persisted time: after a process restart the in-memory
        // value is 0 until the first read, but the user should see how stale
        // the watch actually was while it was gone.
        val last = maxOf(notifier?.lastCheckedAt ?: 0L, SessionWatchState(this).lastCheckedAt())
        val text = when {
            // Wall-clock time, so a stretch of being frozen shows up as a
            // gap rather than as no time having passed.
            last == 0L -> Strings[language, "watch_waiting"]
            System.currentTimeMillis() - last < FRESH_MS -> Strings[language, "watch_fresh"]
            else -> Strings.format(language, "watch_late", since(language, last))
        }
        val builder = Notification.Builder(this, ONGOING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_session_notification)
            .setContentTitle(Strings[language, "watch_title"])
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, Strings[language, "watch_check_now"], checkNow).build())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        // Ask the system to show the notification at once rather than holding
        // it back for the usual ten seconds (API 31+).
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        val notification = builder.build()
        // The typed overload is from API 29, and these types from API 34;
        // before that the type is simply not declared. Try the types in
        // order: a container may accept one and reject another with
        // SecurityException/ForegroundServiceStartNotAllowedException.
        if (Build.VERSION.SDK_INT >= 34) {
            val types = intArrayOf(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING,
            )
            var last: RuntimeException? = null
            for (type in types) {
                try {
                    startForeground(NOTIFICATION_ID, notification, type)
                    SessionWatchState(this).setForegroundType(type)
                    if (type and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK == 0) {
                        // The system would not take mediaPlayback; no reason to
                        // keep the silent track running for another type.
                        releaseSilentPlayback()
                    }
                    if (last != null) Log.i(TAG, "foreground started with fallback type 0x${type.toString(16)}")
                    return
                } catch (error: RuntimeException) {
                    last = error
                }
            }
            throw last ?: IllegalStateException("no foreground service type accepted")
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * The user swiped the app away. The watch stays: on HarmonyOS and other
     * vendor systems the task being swiped away is exactly when the app is
     * otherwise frozen, so ending the service here would end notifications
     * with it. The standing notification still shows and opens the app.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (origin.isNotEmpty()) {
            SessionWatchAlarm.schedule(this)
            try {
                startInForeground()
            } catch (error: RuntimeException) {
                Log.w(TAG, "could not refresh notification after task removal: ${error.javaClass.simpleName}")
            }
        }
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
        releaseSilentPlayback()
        releaseWakeLock()
        // Keep the watchdog armed only while the watch is meant to be on: a
        // user stop clears the origin before stopping the service.
        if (SessionWatchState(this).origin().isBlank()) SessionWatchAlarm.cancel(this)
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "SessionWatchService"
        private const val NOTIFICATION_ID = 7101
        private const val CHECK_REQUEST_CODE = 7103
        /** How often the standing notification is re-posted. */
        private const val REFRESH_MS = 15_000L
        /** Sample rate of the inaudible AudioTrack; 8 kHz mono silence. */
        private const val SAMPLE_RATE = 8_000
        /** A check this recent counts as current. */
        private const val FRESH_MS = 45_000L
        const val ONGOING_CHANNEL_ID = "session_watch_v2"
        private const val LEGACY_ONGOING_CHANNEL_ID = "session_watch"
        const val EXTRA_ORIGIN = "app.webrpi.shell.EXTRA_ORIGIN"

        /**
         * The running service, if any. Read from the main thread only (the
         * alarm receiver and onStartCommand both run there).
         */
        @Volatile private var instance: SessionWatchService? = null

        /** Starts the service, or retargets it when the node changed. */
        fun start(context: Context, origin: String): Boolean {
            val app = context.applicationContext
            return try {
                app.startForegroundService(
                    Intent(app, SessionWatchService::class.java).putExtra(EXTRA_ORIGIN, origin),
                )
                true
            } catch (error: RuntimeException) {
                // Background-start restriction (Android 12+): the caller
                // falls back to a one-shot check.
                Log.w(TAG, "could not start foreground service: ${error.javaClass.simpleName}")
                false
            }
        }

        fun stop(context: Context) {
            val app = context.applicationContext
            SessionWatchState(app).clear()
            SessionWatchAlarm.cancel(app)
            app.stopService(Intent(app, SessionWatchService::class.java))
        }

        /** Whether the foreground watch service instance is alive in this process. */
        fun isRunning(): Boolean = instance != null

        /** Asks the running service to read the list now; true when it is running. */
        fun poke(): Boolean {
            val running = instance ?: return false
            running.main.post {
                running.notifier?.poke()
                try {
                    running.startInForeground()
                } catch (error: RuntimeException) {
                    Log.w(TAG, "poke could not refresh notification: ${error.javaClass.simpleName}")
                }
            }
            return true
        }
    }
}
