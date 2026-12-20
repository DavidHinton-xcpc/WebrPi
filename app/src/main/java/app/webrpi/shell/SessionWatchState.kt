package app.webrpi.shell

import android.content.Context

/**
 * What survives the watcher's process: the node it follows, the settlement
 * state it last persisted, and the wall-clock time of the last successful
 * check.
 *
 * The settlement snapshot is what lets a restarted watcher catch up on runs
 * that ended while the process was gone. Without it the first read after a
 * restart is a fresh baseline and those runs are never reported. The node is
 * kept in the same file the foreground service used before, so an install
 * that updates over an older version keeps watching the same site.
 *
 * The check time is kept here, not only in memory, so the app can tell the
 * user when the watch was last alive after the system froze or killed it,
 * and can decide on resume whether a gap was long enough that runs may have
 * settled unseen.
 *
 * Uses the application context only: the watcher outlives every activity.
 */
internal class SessionWatchState(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    /** The node the watch follows; empty when the watch was stopped. */
    fun origin(): String = preferences.getString(KEY_ORIGIN, "") ?: ""

    /**
     * Stores the node. Changing it drops the previous node's snapshot: its
     * session ids mean nothing on the new one. Blocks so the cleared snapshot
     * is on disk before a restart can read it.
     */
    fun setOrigin(origin: String) {
        if (origin() == origin) return
        preferences.edit().putString(KEY_ORIGIN, origin).remove(KEY_TRACKER).remove(KEY_LAST_CHECK).commit()
    }

    fun tracker(): String? = preferences.getString(KEY_TRACKER, null)

    /**
     * Saves the tracker snapshot synchronously: the snapshot must be on disk
     * before the notification is posted or a one-shot watchdog run ends, or a
     * restarted process could report the same run again.
     */
    fun saveTracker(snapshot: String) {
        if (preferences.getString(KEY_TRACKER, null) == snapshot) return
        preferences.edit().putString(KEY_TRACKER, snapshot).commit()
    }

    /** Wall-clock time of the last successful session-list read, or 0. */
    fun lastCheckedAt(): Long = preferences.getLong(KEY_LAST_CHECK, 0L)

    /** Records a successful read. Applied asynchronously; status only. */
    fun setLastCheckedAt(wallClockMillis: Long) {
        if (preferences.getLong(KEY_LAST_CHECK, 0L) == wallClockMillis) return
        preferences.edit().putLong(KEY_LAST_CHECK, wallClockMillis).apply()
    }

    /**
     * How many times a watchdog one-shot check ran, and when the last one
     * did. Exposed in the settings sheet so a user can see that fallback
     * checks are happening while the screen is off.
     */
    fun watchdogCount(): Int = preferences.getInt(KEY_WATCHDOG_COUNT, 0)

    fun watchdogLastAt(): Long = preferences.getLong(KEY_WATCHDOG_LAST, 0L)

    fun noteWatchdog(wallClockMillis: Long) {
        preferences.edit()
            .putInt(KEY_WATCHDOG_COUNT, watchdogCount() + 1)
            .putLong(KEY_WATCHDOG_LAST, wallClockMillis)
            .apply()
    }

    /**
     * Saves the moment the process last tried to enter the foreground, and
     * the service type that succeeded. A frozen process cannot update this
     * while frozen, so a large gap is evidence the container held it back.
     */
    fun setForegroundType(type: Int) {
        if (preferences.getInt(KEY_FGS_TYPE, 0) == type) return
        preferences.edit().putInt(KEY_FGS_TYPE, type).apply()
    }

    fun foregroundType(): Int = preferences.getInt(KEY_FGS_TYPE, 0)

    /** Forgets the watch entirely: used only when the user removes the watch. */
    fun clear() {
        preferences.edit().clear().apply()
    }

    companion object {
        const val PREFERENCES = "session_watch"
        private const val KEY_ORIGIN = "origin"
        private const val KEY_TRACKER = "tracker"
        private const val KEY_LAST_CHECK = "last_check"
        private const val KEY_WATCHDOG_COUNT = "watchdog_count"
        private const val KEY_WATCHDOG_LAST = "watchdog_last"
        private const val KEY_FGS_TYPE = "fgs_type"
    }
}
