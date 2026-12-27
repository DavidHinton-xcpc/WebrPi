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
import android.util.Log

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
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.session_channel_name), IMPORTANCE)
        channel.description = context.getString(R.string.session_channel_description)
        // Called on every start, not only when the channel is missing: an
        // earlier build created this channel at IMPORTANCE_HIGH (heads-up).
        // The app may lower an unlocked channel's importance, so an update
        // moves existing installs to the ordinary alert tier; a user who
        // changed the importance themselves keeps their choice.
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
        if (!canNotify()) {
            Log.w(TAG, "notification suppressed: channels/notifications disabled")
            return
        }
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
            // Explicit group key: stays out of the system's auto bundle with
            // the standing watch notice. An ordinary event notice: tap or
            // "Clear all" clears it, and the timeout removes it if the user
            // does not.
            .inLane(NotificationLane.SESSION_RESULTS)
            .asEventNotice(NotificationLane.SESSION_RESULTS)
            // No setOnlyAlertOnce: the same session can finish again later
            // while its previous notification is still in the shade, and a
            // silent update would look like the app did nothing.
            .setCategory(Notification.CATEGORY_MESSAGE)
        manager.notify(settlement.sessionId.hashCode(), builder.build())
        Log.i(TAG, "notified session ${settlement.sessionId.take(8)} outcome=${settlement.outcome} waiting=${settlement.awaitingInput}")
    }

    /** Posts a diagnostic notification so the user can see whether alerts arrive. */
    fun test(): Boolean {
        val manager = manager ?: return false
        if (!canNotify()) {
            Log.w(TAG, "test notification suppressed: notifications disabled")
            return false
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_session_notification)
            .setContentTitle(context.getString(R.string.session_test_title))
            .setContentText(context.getString(R.string.session_test_text))
            .setContentIntent(open)
            .inLane(NotificationLane.SESSION_RESULTS)
            .asEventNotice(NotificationLane.SESSION_RESULTS)
            .setCategory(Notification.CATEGORY_MESSAGE)
        manager.notify(TEST_NOTIFICATION_ID, builder.build())
        Log.i(TAG, "test notification posted")
        return true
    }

    /** Session title, else a short stable placeholder derived from its id. */
    private fun label(settlement: SettlementTracker.Settlement): String =
        settlement.title.trim().ifEmpty { settlement.sessionId.take(8) }

    companion object {
        private const val TAG = "SessionNotify"
        private const val TEST_NOTIFICATION_ID = 0x7e57
        const val CHANNEL_ID = "session_events"
        // Ordinary alert tier: makes a sound and lists in the shade and on
        // the lock screen, but never shows a heads-up banner. An event is
        // therefore below the standing watch notice instead of interrupting
        // on top of it; heads-up is the top tier and is reserved for the
        // status notice's own foreground-service placement.
        private const val IMPORTANCE = NotificationManager.IMPORTANCE_DEFAULT
    }
}
