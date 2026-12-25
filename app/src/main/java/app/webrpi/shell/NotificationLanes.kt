package app.webrpi.shell

import android.app.Notification

/**
 * Which system notification group each shell notification is posted in, and
 * whether that lane is the standing watch notice.
 *
 * Android auto-bundles every *ungrouped* notification of one package once
 * two are visible (`GroupHelper`, `config_autoGroupAtCount`) into a synthetic
 * `ranker_group` summary. That summary inherits `FLAG_ONGOING_EVENT` and
 * `FLAG_NO_CLEAR` from *any* child, so the standing watch notice (which has
 * both) made the whole bundle non-clearable: "Clear all" left finished
 * session alerts behind and the shade showed one confusing group.
 *
 * Every lane therefore gets its own explicit app group key, which marks the
 * notification as app-grouped (`StatusBarNotification.isAppGroup()`) and
 * keeps it out of the synthetic bundle. No lane posts a group summary, so
 * SystemUI prunes each incomplete group and shows its notices on their own.
 * The watch notice is the only ongoing one: "Clear all" removes session
 * results and settled download notices and leaves the watch notice in place.
 * The user can still dismiss the watch notice themselves where the platform
 * allows dismissing ongoing notifications (Android 14+).
 */
internal enum class NotificationLane(
    /** Explicit app group key, package scoped so lanes never collide. */
    val groupKey: String,
    /** Whether this lane is the standing watch notice Clear all must keep. */
    val standing: Boolean,
) {
    /** The foreground-service "WebrPi 监控中" notice. */
    WATCH(groupKey = "app.webrpi.shell.WATCH", standing = true),

    /** Finished / interrupted / waiting session alerts and the test notice. */
    SESSION_RESULTS(groupKey = "app.webrpi.shell.SESSION_RESULTS", standing = false),

    /** Download progress and its finished / failed results. */
    DOWNLOADS(groupKey = "app.webrpi.shell.DOWNLOADS", standing = false);

    /** Whether Clear all keeps this lane's notifications. */
    val survivesClearAll: Boolean get() = standing

    /** True when the platform could auto-bundle this lane with another one. */
    val canBeAutoGrouped: Boolean get() = groupKey.isBlank()
}

/**
 * Places [builder] in [lane]: every lane gets its explicit group key so the
 * platform cannot auto-bundle it with another, and the watch lane is marked
 * ongoing so Clear all leaves it in place.
 */
internal fun Notification.Builder.inLane(lane: NotificationLane): Notification.Builder =
    apply {
        setGroup(lane.groupKey)
        if (lane.standing) setOngoing(true)
    }
