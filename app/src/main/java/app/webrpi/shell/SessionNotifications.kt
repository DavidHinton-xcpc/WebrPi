package app.webrpi.shell

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Presentation half of the session watcher: the channel and the notification
 * itself. Kept apart from the network loop so it has no threading and can be
 * read on its own. Uses the platform API only; the app has no AndroidX
 * dependencies and minSdk 26 already requires channels.
 */
class SessionNotifications(context: Context) {
    // The application context, always: notifications are posted from a
    // watcher that outlives any activity.
    private val context: Context = context.applicationContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** Creates the channel. Idempotent, and required before the first post. */
    fun ensureChannel() {
        val manager = manager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.session_channel_name), IMPORTANCE)
        channel.description = context.getString(R.string.session_channel_description)
        manager.createNotificationChannel(channel)
    }

    /**
     * Whether a notification can be shown: only when the user allows
     * notifications, and only if the channel has not been silenced.
     *
     * Not suppressed while the page is on screen. It used to be, on the
     * grounds that the page's own banner already says it; but whether the page
     * is visible was a flag that the notification code raced against when the
     * app was being left, so a run finishing at that moment was reported
     * nowhere at all. A message app notifies in the foreground too.
     */
    fun canNotify(): Boolean {
        val manager = manager ?: return false
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val channel = manager.getNotificationChannel(CHANNEL_ID)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun notify(settlement: SettlementTracker.Settlement) {
        val manager = manager ?: return
        if (!canNotify()) return
        val session = label(settlement)
        val (title, detail) = when {
            settlement.awaitingInput ->
                context.getString(R.string.session_waiting_title) to context.getString(R.string.session_waiting_text, session)
            settlement.failed ->
                context.getString(R.string.session_interrupted_title) to
                    (settlement.error.ifBlank { context.getString(R.string.session_interrupted_text, session) })
            else ->
                context.getString(R.string.session_finished_title) to context.getString(R.string.session_finished_text, session)
        }
        // Second line: the reason for an interruption, or the start of the reply.
        val body = settlement.error.ifBlank { settlement.finalText }.trim()
        val open = PendingIntent.getActivity(
            context,
            settlement.sessionId.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(MainActivity.EXTRA_OPEN_SESSION, settlement.sessionId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_session_notification)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(listOf(detail, body).filter { it.isNotBlank() }.joinToString("\n")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setTimeoutAfter(if (settlement.failed) 30 * 60_000L else 15 * 60_000L)
        manager.notify(settlement.sessionId.hashCode(), builder.build())
    }

    /** Session title, else a short stable placeholder derived from its id. */
    private fun label(settlement: SettlementTracker.Settlement): String =
        settlement.title.trim().ifEmpty { settlement.sessionId.take(8) }

    companion object {
        const val CHANNEL_ID = "session_events"
        // Messages: shows a heads-up banner, has sound, and can be silenced
        // by the user with Do Not Disturb, like an SMS.
        private const val IMPORTANCE = NotificationManager.IMPORTANCE_HIGH
    }
}
