package app.webrpi.shell

import android.content.Context

/**
 * What survives the watcher's process: the node it follows and the
 * settlement state it last persisted.
 *
 * The settlement snapshot is what lets a restarted watcher catch up on runs
 * that ended while the process was gone. Without it the first read after a
 * restart is a fresh baseline and those runs are never reported. The node is
 * kept in the same file the foreground service used before, so an install
 * that updates over an older version keeps watching the same site.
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
        preferences.edit().putString(KEY_ORIGIN, origin).remove(KEY_TRACKER).commit()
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

    /** Forgets the watch entirely: used only when the user removes the watch. */
    fun clear() {
        preferences.edit().clear().apply()
    }

    companion object {
        const val PREFERENCES = "session_watch"
        private const val KEY_ORIGIN = "origin"
        private const val KEY_TRACKER = "tracker"
    }
}
