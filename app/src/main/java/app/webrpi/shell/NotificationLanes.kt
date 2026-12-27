package app.webrpi.shell

import android.app.Notification

/**
 * Which system notification group each shell notification is posted in, and
 * whether that lane is the standing watch notice.
 *
 * The hierarchy has two tiers:
 *
 *  - [WATCH] is the highest-level standing status notice. It is the
 *    foreground-service notice (`setOngoing(true)`, and the system also sets
 *    `FLAG_NO_CLEAR` on it), so "Clear all" keeps it in the shade. The
 *    service also marks it colorized so SystemUI's foreground-service section
 *    (Android 12+) places it above ordinary and silent notices. Its channel
 *    stays at `IMPORTANCE_LOW`: it is a quiet marker of the live watcher, not
 *    an alert.
 *  - [SESSION_RESULTS] and [DOWNLOADS] carry temporary events: a session
 *    finished/interrupted/waiting, a download finished/failed, and the test
 *    notice. They are ordinary, non-standing notices: not ongoing,
 *    `setAutoCancel(true)`, and they expire after [EVENT_TIMEOUT_MS] so an
 *    event cannot sit in the shade like the watch notice even where a vendor
 *    shade ignores "Clear all" grouping.
 *
 * Every lane gets its own explicit app group key, which keeps the system
 * from auto-bundling them into one synthetic `ranker_group` (GroupHelper only
 * bundles notifications with no app group). No lane posts a group summary,
 * so SystemUI prunes each incomplete group and shows its notices on their own.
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

    /**
     * How long a settled event notice in this lane stays before the system
     * clears it; 0 for the standing watch notice, which stays until the user
     * or the service removes it. Live progress in [DOWNLOADS] is ongoing and
     * does not use this timeout.
     */
    val eventTimeoutMs: Long get() = if (standing) 0L else EVENT_TIMEOUT_MS
}

/**
 * How long an ordinary event notice stays in the shade before the system
 * removes it. Long enough to be noticed and read (an alert that vanishes
 * within minutes is indistinguishable from the watcher never firing), short
 * enough that events are messages, not standing notices like the watch.
 */
internal const val EVENT_TIMEOUT_MS = 60 * 60_000L

/**
 * Places [builder] in [lane]: every lane gets its explicit group key so the
 * platform cannot auto-bundle it with another, and the watch lane is marked
 * ongoing so Clear all leaves it in place. Event lanes are left non-ongoing;
 * their builders call [asEventNotice].
 */
internal fun Notification.Builder.inLane(lane: NotificationLane): Notification.Builder =
    apply {
        setGroup(lane.groupKey)
        if (lane.standing) setOngoing(true)
    }

/**
 * Marks [builder] as an ordinary event notice in [lane]: tapping it clears
 * it, and the system removes it after the lane's event timeout if the user
 * does not. Only a non-standing lane can hold event notices.
 */
internal fun Notification.Builder.asEventNotice(lane: NotificationLane): Notification.Builder {
    require(!lane.standing) { "$lane is the standing watch lane, not an event lane" }
    return setAutoCancel(true).setTimeoutAfter(lane.eventTimeoutMs)
}
