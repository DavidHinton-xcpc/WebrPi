package app.webrpi.shell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Download feedback in the notification shade.
 *
 * The page's own "Download started" banner cannot show a file arriving or a
 * session that expired mid-download, and the WebView has no download UI of
 * its own. One notification per active download carries the progress; when
 * the download settles it is replaced by a short result the user can open or
 * share, or by the reason it failed.
 *
 * Uses the platform API only, like [SessionNotifications]: the app has no
 * AndroidX dependency and minSdk 26 already requires channels.
 */
class DownloadNotifications(context: Context) {
    private val context: Context = context.applicationContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun ensureChannel() {
        val manager = manager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.download_channel_name), NotificationManager.IMPORTANCE_LOW)
        channel.description = context.getString(R.string.download_channel_description)
        // Progress updates must not buzz on every tick.
        channel.setSound(null, null)
        manager.createNotificationChannel(channel)
    }

    private fun allowed(): Boolean {
        val manager = manager ?: return false
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(CHANNEL_ID)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun progress(entry: DownloadEntry) {
        if (!allowed()) return
        val manager = manager ?: return
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_notification)
            .setContentTitle(entry.name)
            .setContentText(context.getString(R.string.download_running))
            .setContentIntent(openDownloads())
            // Active progress is a live state, not a settled event: it is
            // ongoing until the download finishes, fails, or is cancelled.
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // Downloads are their own lane: never bundled with the watch notice
            // or with session results, and Clear all can remove settled ones.
            .inLane(NotificationLane.DOWNLOADS)
            .setCategory(Notification.CATEGORY_PROGRESS)
        if (entry.totalBytes > 0) {
            builder.setProgress(100, ((entry.bytes * 100) / entry.totalBytes).toInt().coerceIn(0, 100), false)
            builder.setContentText(
                context.getString(R.string.download_progress, formatDownloadSize(entry.bytes), formatDownloadSize(entry.totalBytes)),
            )
        } else {
            builder.setProgress(0, 0, true)
            builder.setContentText(context.getString(R.string.download_progress_unknown, formatDownloadSize(entry.bytes)))
        }
        manager.notify(entry.id.hashCode(), builder.build())
    }

    fun finished(entry: DownloadEntry) {
        val manager = manager ?: return
        if (!allowed()) {
            manager.cancel(entry.id.hashCode())
            return
        }
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_notification)
            .setContentTitle(entry.name)
            .setContentText(context.getString(R.string.download_done, formatDownloadSize(entry.bytes)))
            .setContentIntent(openDownloads())
            .setOnlyAlertOnce(true)
            // A settled download is an ordinary event notice: tapping it or
            // "Clear all" clears it, and its timeout removes it if the user
            // does not. It is not ongoing.
            .inLane(NotificationLane.DOWNLOADS)
            .asEventNotice(NotificationLane.DOWNLOADS)
            .setCategory(Notification.CATEGORY_STATUS)
        downloadsOf(entry)?.let { uri ->
            builder.addAction(openAction(entry))
            builder.addAction(shareAction(entry, uri))
        }
        manager.notify(entry.id.hashCode(), builder.build())
    }

    fun failed(entry: DownloadEntry) {
        val manager = manager ?: return
        if (!allowed()) {
            manager.cancel(entry.id.hashCode())
            return
        }
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_notification)
            .setContentTitle(entry.name)
            .setContentText(context.getString(R.string.download_failed_text, errorText(entry.error)))
            .setContentIntent(openDownloads())
            .setOnlyAlertOnce(true)
            .inLane(NotificationLane.DOWNLOADS)
            .asEventNotice(NotificationLane.DOWNLOADS)
            .setCategory(Notification.CATEGORY_ERROR)
        manager.notify(entry.id.hashCode(), builder.build())
    }

    /** Clears a download's notification when it is cancelled or removed. */
    fun clear(id: String) {
        manager?.cancel(id.hashCode())
    }

    private fun downloadsOf(entry: DownloadEntry): Uri? =
        Downloads.of(context).fileFor(entry.id)?.let { Downloads.of(context).uriFor(entry.id) }

    /**
     * "Open" brings the app back with the picker for this download, not the
     * system chooser: the chooser's list is wrong for most file types (see
     * [OpenWith]), and the shell cannot add its file-manager row to it.
     */
    private fun openAction(entry: DownloadEntry): Notification.Action {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_OPEN_DOWNLOAD, entry.id)
        }
        val pending = PendingIntent.getActivity(
            context,
            entry.id.hashCode() xor 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(null, context.getString(R.string.download_open), pending).build()
    }

    private fun shareAction(entry: DownloadEntry, uri: Uri): Notification.Action {
        val mime = Downloads.of(context).mimeType(entry.id)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pending = PendingIntent.getActivity(
            context,
            entry.id.hashCode() xor 2,
            Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(null, context.getString(R.string.download_share), pending).build()
    }

    /** Brings the app back with the download list open. */
    private fun openDownloads(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The failure code as the shell's current language prints it. */
    fun errorText(code: String): String = DownloadError.text(ShellLanguage.current, code)

    companion object {
        const val CHANNEL_ID = "downloads"
    }
}
