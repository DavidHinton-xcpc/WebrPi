package app.webrpi.shell

/**
 * Decides which session runs deserve a notification and whether they ended
 * normally. Pure logic so the rules are unit-tested on the JVM instead of by
 * installing builds on a phone.
 *
 * A run is announced when both of these hold:
 *
 *  1. The run ended after the watcher started: the session was seen on a run
 *     (active, or with an older end time), and its end time is new since.
 *  2. That end has not been announced yet.
 *
 * The node's `latestSettlement.outcome` describes how the run ended, not
 * whether the task succeeded. A drawing task, for instance, can finish
 * normally while the harness settles its run as `aborted` or `interrupted`
 * (including when the user stops a run or a host is retired). Treating every
 * such outcome as a failure produced "任务中断" for normal completions.
 * Only explicit error evidence — `failed`, `error`, `pendingResume`, or a
 * non-empty `error` string — counts as an abnormal interruption. A user
 * cancel with no error is a normal ending, matching the front end's
 * `sessionIssue` badge rule. `awaiting_input` is a separate, non-terminal
 * "needs attention" pause.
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
        /**
         * Explicit error evidence only. `aborted`, `stopped`, `declined` and
         * similar run-end codes can accompany a normal completion (a user
         * stopping a finished drawing, a harness closing a host); they are
         * not failures without `failed`/`error`, `pendingResume`, or an error
         * message.
         */
        val failed: Boolean get() = awaitingInput || pendingResume ||
            outcome in FAILED_OUTCOMES || error.isNotBlank()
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
    /**
     * Wall-clock time of the first successful list read. A session absent
     * from that baseline and later appearing already settled is a run that
     * started and ended while this watcher was running (or frozen) only if
     * its end time is not older than the baseline. The five-minute grace
     * absorbs ordinary clock skew between the phone and the node without
     * replaying yesterday's sessions after a fresh install.
     */
    private var primedAt = 0L

    /** True once one list has been read; before that the next read is the baseline. */
    val isPrimed: Boolean get() = primed

    /** The watcher restarted or the node changed: forget everything. */
    fun reset() {
        seen.clear()
        primed = false
        primedAt = 0L
    }

    /**
     * Everything remembered, as JSON, so a watch that is restarted by the
     * system can pick up where it left off. The first successful read after
     * that restart is then a catch-up read (runs that ended while the process
     * was gone are reported) rather than a fresh baseline.
     */
    fun snapshot(): String {
        val out = StringBuilder("{\"primed\":").append(primed)
            .append(",\"primedAt\":").append(primedAt).append(",\"sessions\":[")
        var first = true
        for ((id, entry) in seen) {
            if (!first) out.append(',')
            first = false
            out.append("{\"id\":").append(quote(id))
            out.append(",\"active\":").append(entry.active)
            out.append(",\"awaiting\":").append(entry.awaitingInput)
            out.append(",\"endedAt\":").append(entry.endedAt ?: "null")
            out.append(",\"waiting\":").append(entry.waitingAnnounced)
            out.append(",\"ended\":").append(entry.endedAnnounced)
            out.append('}')
        }
        out.append("]}")
        return out.toString()
    }

    /**
     * Replaces all remembered state with [snapshot]. Returns false, changing
     * nothing, when the text is not a snapshot this class wrote.
     */
    fun restore(snapshot: String): Boolean {
        val root = Json.parse(snapshot)?.takeIf { it.isObject } ?: return false
        val wasPrimed = root.bool("primed") ?: return false
        // Snapshots from 0.2.39 and earlier lack primedAt. Keep the restored
        // baseline, mark the time unknown, and fill it in on the next update
        // so very old sessions are still not replayed.
        val restoredPrimedAt = root.number("primedAt")?.toLong() ?: -1L
        val rows = root.get("sessions")?.takeIf { it.isArray } ?: return false
        val restored = HashMap<String, Observed>()
        for (row in rows.elements()) {
            val id = row.string("id") ?: return false
            val entry = Observed(
                active = row.bool("active") ?: return false,
                awaitingInput = row.bool("awaiting") ?: return false,
                endedAt = row.number("endedAt")?.toLong(),
                waitingAnnounced = row.bool("waiting") ?: return false,
                endedAnnounced = row.bool("ended") ?: return false,
            )
            restored[id] = entry
        }
        seen.clear()
        seen.putAll(restored)
        primed = wasPrimed
        primedAt = if (wasPrimed) restoredPrimedAt else 0L
        return true
    }

    private fun quote(raw: String): String {
        val out = StringBuilder("\"")
        for (c in raw) when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c == '\n' -> out.append("\\n")
            c == '\r' -> out.append("\\r")
            c == '\t' -> out.append("\\t")
            c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> out.append(c)
        }
        return out.append('"').toString()
    }

    /**
     * Feeds one `/api/v1/sessions` document (an object with a `sessions`
     * array). Returns the settlements to announce. The first successful read
     * only records the baseline and returns nothing, so runs that ended while
     * nothing was watching are not replayed.
     */
    fun update(sessionsJson: String, now: Long = System.currentTimeMillis()): List<Settlement> {
        val sessions = SessionList.parse(sessionsJson) ?: return emptyList()
        if (primed && primedAt < 0L) primedAt = now
        val out = ArrayList<Settlement>()
        for ((id, row) in sessions) {
            val before = seen[id]
            val waiting = row.status == AWAITING_INPUT
            val active = row.status in ACTIVE_STATUSES
            val endedAt = row.endedAt
            // A session absent from the baseline that now appears already
            // carrying a turn-end time after the baseline began is a run that
            // started and ended between reads, or while the watcher was
            // frozen. The old code treated every first sighting as existing
            // before the watch and silently lost these short runs.
            val appearedAfterBaseline = primed && before == null && endedAt != null &&
                primedAt >= 0L && endedAt >= primedAt - CLOCK_SKEW_MS
            // A new end time is how a run's end shows up. It also means the
            // next run, if one has already started, is a fresh one to report.
            val newEnd = primed && before != null && endedAt != null && endedAt != before.endedAt
            val fresh = before == null || !before.active || newEnd
            var waitingAnnounced = if (fresh) false else before.waitingAnnounced
            var endedAnnounced = if (fresh) false else before.endedAnnounced
            // Also an ending when seen directly: the session was on a run and
            // no longer is, even if the node left the end time as it was.
            val ended = primed && !endedAnnounced && (
                appearedAfterBaseline ||
                (before != null && (newEnd || (before.active && !active)))
            )
            // A brand-new session that is already waiting for the user after
            // the baseline is also worth surfacing; one present in the first
            // baseline is old news and stays silent. A session first seen
            // already settled is an ended run (counted above), not a pause.
            val paused = primed && waiting && !waitingAnnounced &&
                ((before != null && !before.awaitingInput) || (before == null && !ended))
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
        if (!primed) primedAt = now
        primed = true
        return out
    }

    companion object {
        const val AWAITING_INPUT = "awaiting_input"
        val ACTIVE_STATUSES = setOf("running", "starting", AWAITING_INPUT)
        val FAILED_OUTCOMES = setOf("failed", "error")
        /** Tolerance for clock differences between the phone and the node. */
        private const val CLOCK_SKEW_MS = 5 * 60_000L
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
