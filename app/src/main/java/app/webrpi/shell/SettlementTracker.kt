package app.webrpi.shell

/**
 * Decides which session runs deserve a notification. Pure logic so the rules
 * are unit-tested on the JVM instead of by installing builds on a phone.
 *
 * The node lists every session with a `status`, the time its last turn ended
 * (`lastTurnEndedAt`, a millisecond timestamp, absent until one has), and the
 * last `agent_settled` event in `latestSettlement` once a run has settled.
 *
 * A run's end is announced when both of these hold:
 *
 *  1. The run ended after the watcher started: the session was seen on a run
 *     (active, or with an older end time), and its end time is new since.
 *  2. That end has not been announced yet.
 *
 * Relying on the end time rather than on catching the session in the act of
 * being `running` is what makes short runs and sleeps safe: a run that begins
 * and ends between two reads still shows a new end time, and so does one that
 * ended while the phone was asleep. Runs that had already ended before the
 * watcher started are never replayed: the first successful read is the
 * baseline.
 *
 * What the node sends, learned from watching it rather than from its source:
 *  - a session going back to `running` keeps the settlement and end time of
 *     the run before;
 *  - nearly every session reads `offline` once its agent process has exited,
 *     which is the normal end of a run and not a failure;
 *  - a session can be missing from one list and present in the next.
 *
 * A run that stops in `awaiting_input` has not ended: it is waiting for the
 * user, and is announced the first time it is seen in that state so it can be
 * surfaced as "needs attention" rather than as finished.
 */
class SettlementTracker {
    class Settlement(
        val sessionId: String,
        val title: String,
        val outcome: String,
        val error: String,
        val finalText: String,
        val pendingResume: Boolean,
        /** The run is paused on a question or approval, not ended. */
        val awaitingInput: Boolean,
    ) {
        /** Same outcomes the front end treats as a failed run. */
        val failed: Boolean get() = awaitingInput || pendingResume || outcome in FAILED_OUTCOMES
    }

    /** What is remembered about a session between two reads. */
    private class Observed(
        val active: Boolean,
        val awaitingInput: Boolean,
        /** `lastTurnEndedAt` as last seen, or null when there was none. */
        val endedAt: Long?,
        /** Set once the run in progress has been announced as paused. */
        val waitingAnnounced: Boolean,
        /** Set once an end at [endedAt] has been announced. */
        val endedAnnounced: Boolean,
    )

    // Keyed by session id. Entries are only replaced, never dropped: a session
    // missing from one read is still remembered, so the run it was on is still
    // reported when it ends.
    private val seen = HashMap<String, Observed>()
    private var primed = false

    /** The watcher restarted or the node changed: forget everything. */
    fun reset() {
        seen.clear()
        primed = false
    }

    /**
     * Feeds one `/api/v1/sessions` document (an object with a `sessions`
     * array). Returns the settlements to announce. The first successful read
     * only records the baseline and returns nothing, so runs that ended while
     * nothing was watching are not replayed.
     */
    fun update(sessionsJson: String): List<Settlement> {
        val sessions = SessionList.parse(sessionsJson) ?: return emptyList()
        val out = ArrayList<Settlement>()
        for ((id, row) in sessions) {
            val before = seen[id]
            val waiting = row.status == AWAITING_INPUT
            val active = row.status in ACTIVE_STATUSES
            val endedAt = row.endedAt
            // A new end time is how a run's end shows up. It also means the
            // next run, if one has already started, is a fresh one to report.
            val newEnd = primed && before != null && endedAt != null && endedAt != before.endedAt
            val fresh = before == null || !before.active || newEnd
            var waitingAnnounced = if (fresh) false else before.waitingAnnounced
            var endedAnnounced = if (fresh) false else before.endedAnnounced
            // Also an ending when seen directly: the session was on a run and
            // no longer is, even if the node left the end time as it was.
            val ended = primed && before != null && !endedAnnounced &&
                (newEnd || (before.active && !active))
            val paused = primed && before != null && !before.awaitingInput && waiting && !waitingAnnounced
            if (ended) endedAnnounced = true
            if (paused) waitingAnnounced = true
            seen[id] = Observed(active, waiting, endedAt, waitingAnnounced, endedAnnounced)
            if (!ended && !paused) continue
            out += Settlement(
                sessionId = id,
                title = row.title,
                outcome = row.outcome,
                error = row.error,
                finalText = row.finalText,
                pendingResume = row.pendingResume,
                awaitingInput = paused,
            )
        }
        primed = true
        return out
    }

    companion object {
        const val AWAITING_INPUT = "awaiting_input"
        val ACTIVE_STATUSES = setOf("running", "starting", AWAITING_INPUT)
        val FAILED_OUTCOMES = setOf("failed", "error", "interrupted", "aborted", "stopped")
    }
}

/** One session row, reduced to the fields the notifier needs. */
internal class SessionRow(
    val status: String,
    val title: String,
    val outcome: String,
    val error: String,
    val finalText: String,
    val pendingResume: Boolean,
    /** When the session's last turn ended, in milliseconds; null until one has. */
    val endedAt: Long?,
)

internal object SessionList {
    fun parse(json: String): LinkedHashMap<String, SessionRow>? {
        val array = Json.parse(json)?.get("sessions")?.takeIf { it.isArray } ?: return null
        val out = LinkedHashMap<String, SessionRow>()
        array.elements().forEach { item ->
            val id = item.string("sessionId") ?: return@forEach
            val settled = item.obj("latestSettlement")
            out[id] = SessionRow(
                status = item.string("status") ?: "",
                title = item.string("title") ?: "",
                // A session that left the active list without a settlement
                // record still ended; report it as completed rather than drop it.
                outcome = settled?.string("outcome") ?: "completed",
                error = settled?.string("error") ?: "",
                finalText = settled?.string("finalText") ?: "",
                pendingResume = settled?.bool("pendingResume") ?: false,
                endedAt = item.number("lastTurnEndedAt")?.toLong(),
            )
        }
        return out
    }
}
