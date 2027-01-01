package app.webrpi.shell

import org.junit.Assert.*
import org.junit.Test

class SettlementTrackerTest {
    /** Encodes text the way the node does, so test data is always valid JSON. */
    private fun json(raw: String): String {
        val out = StringBuilder("\"")
        for (c in raw) when (c) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            else -> if (c < ' ') out.append("\\u%04x".format(c.code)) else out.append(c)
        }
        return out.append('"').toString()
    }

    private fun session(
        id: String,
        status: String,
        settlement: String? = null,
        title: String = "Title $id",
        lastSeq: Int = 1,
        endedAt: Long? = null,
    ) = """{"sessionId":"$id","title":${json(title)},"status":"$status","lastSeq":$lastSeq""" +
        (settlement?.let { ""","latestSettlement":$it""" } ?: "") +
        (endedAt?.let { ""","lastTurnEndedAt":$it""" } ?: "") + "}"

    private fun settled(outcome: String, run: String, finalText: String, extra: String = "") =
        """{"outcome":"$outcome","runId":"$run","finalText":${json(finalText)}$extra}"""

    private fun list(vararg sessions: String) = """{"sessions":[${sessions.joinToString(",")}]}"""

    private fun completed(run: String, finalText: String = "done") = settled("completed", run, finalText)

    private fun completedRaw(run: String) =
        """{"type":"agent_settled","outcome":"completed","runId":"$run","finalText":"done"}"""

    @Test fun firstPollOnlyRecordsABaseline() {
        val tracker = SettlementTracker()
        // A run that finished before the watcher started, and one still going.
        val first = list(
            session("old", "ready", completed("run-old")),
            session("live", "running"),
        )
        assertTrue(tracker.update(first).isEmpty())
    }

    @Test fun announcesARunThatFinishedWhileWatching() {
        val tracker = SettlementTracker()
        tracker.update(list(session("live", "running")))
        val events = tracker.update(list(session("live", "ready", completed("run-1", "shipped"))))
        assertEquals(1, events.size)
        val event = events.single()
        assertEquals("live", event.sessionId)
        assertEquals("completed", event.outcome)
        assertEquals("shipped", event.finalText)
        assertFalse(event.failed)
        assertFalse(event.awaitingInput)
    }

    @Test fun neverReplaysRunsThatEndedBeforeTheWatcherStarted() {
        val tracker = SettlementTracker()
        // The first poll fails to read; the session is already settled on the next one.
        tracker.update(list(session("old", "ready", completed("run-old"))))
        assertTrue(tracker.update(list(session("old", "ready", completed("run-old")))).isEmpty())
        assertTrue(tracker.update(list(session("old", "offline", completed("run-old")))).isEmpty())
    }

    @Test fun announcesEachRunOfTheSameSessionOnce() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        assertEquals(1, tracker.update(list(session("s", "ready", completed("run-1")))).size)
        // The settled row stays in the list; it must not be announced again.
        assertTrue(tracker.update(list(session("s", "ready", completed("run-1")))).isEmpty())
        assertTrue(tracker.update(list(session("s", "offline", completed("run-1")))).isEmpty())
        // A second run in the same session is a new settlement.
        tracker.update(list(session("s", "running")))
        assertEquals(1, tracker.update(list(session("s", "ready", completed("run-2")))).size)
    }

    @Test fun classifiesExplicitErrorsAsFailedButNotEveryStoppedRun() {
        val tracker = SettlementTracker()
        for (outcome in listOf("failed", "error")) {
            tracker.reset()
            tracker.update(list(session("s", "running")))
            val settled = """{"outcome":"$outcome","runId":"r-$outcome","error":"boom"}"""
            val event = tracker.update(list(session("s", "ready", settled))).single()
            assertTrue(outcome, event.failed)
            assertEquals("boom", event.error)
        }
        // A normal completion: an interrupted/aborted/stopped/declined run-end
        // code with no error is a finished task, not a notification failure.
        for (outcome in listOf("completed", "interrupted", "aborted", "stopped", "declined", "settled")) {
            tracker.reset()
            tracker.update(list(session("s", "running")))
            val settled = """{"outcome":"$outcome","runId":"r-$outcome","error":null}"""
            val event = tracker.update(list(session("s", "ready", settled))).single()
            assertFalse(outcome, event.failed)
        }
        // Even an aborted outcome with an explicit error is an abnormal end.
        tracker.reset()
        tracker.update(list(session("s", "running")))
        val errored = """{"outcome":"aborted","runId":"r-err","error":"provider crashed"}"""
        assertTrue(tracker.update(list(session("s", "ready", errored))).single().failed)
        // And an outcome with a blank error still counts as finished.
        tracker.reset()
        tracker.update(list(session("s", "running")))
        val blankError = """{"outcome":"interrupted","runId":"r-blank","error":"  "}"""
        assertFalse(tracker.update(list(session("s", "ready", blankError))).single().failed)
    }

    @Test fun aRunPausedOnAQuestionIsAttentionNotCompletion() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        val paused = tracker.update(list(session("s", "awaiting_input"))).single()
        assertTrue(paused.awaitingInput)
        assertTrue(paused.failed)
        // Still waiting on the next poll: not reported twice.
        assertTrue(tracker.update(list(session("s", "awaiting_input"))).isEmpty())
        // Answering resumes the run; the eventual end is one new event.
        assertTrue(tracker.update(list(session("s", "running"))).isEmpty())
        val done = tracker.update(list(session("s", "ready", completed("run-1")))).single()
        assertFalse(done.awaitingInput)
        assertFalse(done.failed)
    }

    @Test fun aSessionThatWasAlreadyWaitingWhenFirstSeenIsNotAnnounced() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "awaiting_input")))
        assertTrue(tracker.update(list(session("s", "awaiting_input"))).isEmpty())
    }

    @Test fun aRunWithPendingResumeIsStillAnAbnormalInterruption() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        val settled = """{"outcome":"interrupted","pendingResume":true,"runId":"r"}"""
        val event = tracker.update(list(session("s", "ready", settled))).single()
        assertTrue(event.failed)
        assertTrue(event.pendingResume)
    }

    @Test fun ignoresSessionsThatNeverRanWhileWatching() {
        val tracker = SettlementTracker()
        tracker.update(list(session("idle", "ready")))
        // An idle session reappearing, or changing without having been active, stays silent.
        assertTrue(tracker.update(list(session("idle", "offline", completed("x")))).isEmpty())
        assertTrue(tracker.update(list(session("brand-new", "ready", completed("y")))).isEmpty())
    }

    @Test fun aRowThatDropsOutOfTheListIsNotAnEndingInItself() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        // The row drops out of the list: nothing is known about its run, so
        // this alone is not an ending and nothing is reported.
        assertTrue(tracker.update(list(session("other", "offline"))).isEmpty())
        // Back and still going: it was a hiccup, and the run is still watched.
        assertTrue(tracker.update(list(session("s", "running"))).isEmpty())
        assertEquals(1, tracker.update(list(session("s", "ready", completed("run-1")))).size)
    }

    // The three cases below are transcripts of what the node really sends.
    // Each one lost a notification in the first release of the watcher.

    @Test fun announcesTheNextRunOfASessionThatKeepsItsPreviousSettlement() {
        val tracker = SettlementTracker()
        // Observed: a session goes back to `running` while `latestSettlement`
        // still describes the run before, with that run's id.
        tracker.update(list(session("s", "ready", completed("run-1", "first"))))
        assertTrue(tracker.update(list(session("s", "running", completed("run-1", "first")))).isEmpty())
        val events = tracker.update(list(session("s", "ready", completed("run-2", "second"))))
        assertEquals(1, events.size)
        assertEquals("second", events.single().finalText)
    }

    @Test fun announcesARunThatEndsBecauseTheAgentWentOffline() {
        val tracker = SettlementTracker()
        // Observed: 327 of 329 sessions read `offline`. The agent process
        // leaves when its run ends, so this is the common ending, not an error.
        tracker.update(list(session("s", "running")))
        val events = tracker.update(list(session("s", "offline", completed("run-1"))))
        assertEquals(1, events.size)
        assertFalse(events.single().failed)
    }

    @Test fun announcesASecondRunEvenIfTheNodeReusesTheSettlementIdentity() {
        val tracker = SettlementTracker()
        // One id for two separate runs: the session stopped being active in
        // between, so they are two runs whatever the id says.
        tracker.update(list(session("s", "running", completed("run-1", "first"))))
        assertEquals(1, tracker.update(list(session("s", "ready", completed("run-1", "first")))).size)
        assertTrue(tracker.update(list(session("s", "running", completed("run-1", "first")))).isEmpty())
        val events = tracker.update(list(session("s", "ready", completed("run-1", "second"))))
        assertEquals(1, events.size)
        assertEquals("second", events.single().finalText)
    }

    @Test fun announcesARunThatEndedWhileItsSessionLeftTheListAndCameBack() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        // The agent process exits when its run ends, so the row can be gone
        // for the poll in between. Coming back settled is still that run's end.
        assertTrue(tracker.update(list()).isEmpty())
        assertEquals(1, tracker.update(list(session("s", "offline", completed("run-1")))).size)
    }

    @Test fun announcesARunThatBeganAndEndedBetweenTwoReads() {
        val tracker = SettlementTracker()
        // Never once seen `running`: too short for that, or the phone was
        // asleep. It is still a run that ended while the watcher was on.
        tracker.update(list(session("s", "ready", completed("run-1", "first"), endedAt = 1_000)))
        val events = tracker.update(list(session("s", "ready", completed("run-2", "second"), endedAt = 2_000)))
        assertEquals(1, events.size)
        assertEquals("second", events.single().finalText)
        // Read again without anything happening: not reported twice.
        assertTrue(tracker.update(list(session("s", "ready", completed("run-2", "second"), endedAt = 2_000))).isEmpty())
    }

    @Test fun doesNotReplayAnEndThatOnlyBecameVisibleLater() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "ready", completed("run-1", "first"), endedAt = 1_000)))
        // Same end time, the settlement object merely filled in afterwards.
        assertTrue(tracker.update(list(session("s", "offline", completed("run-1", "first"), endedAt = 1_000))).isEmpty())
        // A settled run whose node reported a non-error wrong-API outcome
        // (e.g. a drawing that completed with `outcome="interrupted"`) is
        // still an ended task, not an announcement of a new run.
        tracker.reset()
        tracker.update(list(session("t", "ready", """{"outcome":"interrupted","runId":"r-old"}""", endedAt = 5_000)))
        assertTrue(tracker.update(list(session("t", "ready", """{"outcome":"interrupted","runId":"r-old"}""", endedAt = 5_000))).isEmpty())
    }

    @Test fun aRunSeenForTheFirstTimeAlreadyEndedIsNotReplayed() {
        val tracker = SettlementTracker()
        tracker.update(list())
        // First appearance is already settled: before the watcher, as far as
        // can be known, so it is only recorded.
        assertTrue(tracker.update(list(session("s", "offline", completed("run-1"), endedAt = 1_000))).isEmpty())
    }

    @Test fun reportsRunsThatEndedWhileTheWatcherWasFrozen() {
        // Observed on a phone: the watcher was not polling for 53% of two
        // hours, in stretches of up to 12 minutes, with the process still
        // alive. The first read after such a stretch has to catch up.
        val tracker = SettlementTracker()
        tracker.update(list(
            session("a", "running"),
            session("b", "running"),
            session("c", "ready", completed("run-old", "old"), endedAt = 1_000),
        ))
        // One read, after a long silence: two runs ended, one started later
        // and is still going, the old one is unchanged.
        val events = tracker.update(list(
            session("a", "offline", completed("run-a", "a done"), endedAt = 5_000),
            session("b", "ready", completed("run-b", "b done"), endedAt = 6_000),
            session("d", "running"),
            session("c", "ready", completed("run-old", "old"), endedAt = 1_000),
        ))
        assertEquals(setOf("a", "b"), events.map { it.sessionId }.toSet())
        assertTrue(events.none { it.failed })
    }

    @Test fun resetForgetsTheBaseline() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "ready", completed("run-1"))))
        tracker.reset()
        assertTrue(tracker.update(list(session("s", "ready", completed("run-1")))).isEmpty())
    }

    @Test fun unreadableDocumentsAreIgnored() {
        val tracker = SettlementTracker()
        assertTrue(tracker.update("").isEmpty())
        assertTrue(tracker.update("{\"error\":\"unauthorized\"}").isEmpty())
        assertTrue(tracker.update("{\"sessions\":{}}").isEmpty())
        assertTrue(tracker.update("not json").isEmpty())
        // A failed read does not establish a baseline either.
        assertTrue(tracker.update(list(session("s", "running"))).isEmpty())
        assertEquals(1, tracker.update(list(session("s", "ready", completed("run-1")))).size)
    }

    @Test fun readsTitlesAndEscapedText() {
        val tracker = SettlementTracker()
        val title = "fix \"quote\" and \\ backslash\nnewline"
        val text = "line1\nline2 你好 \"ok\""
        tracker.update(list(session("s", "running", title = title)))
        val event = tracker.update(list(session("s", "ready", completed("r", text), title = title))).single()
        assertEquals(title, event.title)
        assertEquals(text, event.finalText)
    }

    @Test fun readsUnicodeEscapesWrittenByTheNode() {
        // The node may escape non-ASCII characters instead of emitting them raw.
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        val raw = """{"outcome":"completed","runId":"r","finalText":"\u4f60\u597d \ud83d\ude42"}"""
        assertEquals("你好 🙂", tracker.update(list(session("s", "ready", raw))).single().finalText)
    }

    @Test fun settlementIdentityFallsBackWhenNoRunIdIsPresent() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        val byExecution = """{"outcome":"completed","executionId":"e1"}"""
        assertEquals(1, tracker.update(list(session("s", "ready", byExecution))).size)
        // Same end, now without any id and a different lastSeq: still the same run
        // only if it was active again, which it was not.
        val bySeq = """{"outcome":"completed","seq":7}"""
        assertTrue(tracker.update(list(session("s", "offline", bySeq))).isEmpty())
    }

    @Test fun unicodeAndBracesInsideStringsDoNotBreakParsing() {
        val tracker = SettlementTracker()
        val text = "{\"not\":\"json\"} [brackets], a comma, a ] and } 你好 🙂 end"
        tracker.update(list(session("s", "running")))
        assertEquals(text, tracker.update(list(session("s", "ready", completed("r", text)))).single().finalText)
    }

    @Test fun acceptsASettlementExactlyAsTheNodeWritesIt() {
        // Captured verbatim from a real run (a prompt answered with "pong").
        // Keys that the node sends as JSON null must read as "absent".
        val settled = "{\"type\":\"agent_settled\",\"requestId\":\"5a48360c-6dce-4ff7-b46b-016ef183c5f5\"," +
            "\"executionId\":\"47d554c3-e207-4cd8-b7f8-49b03d39ebda\",\"lane\":\"main\",\"finalText\":\"pong\"," +
            "\"runId\":\"01a26a0d-25d9-7563-8ba5-835a2a3bc0b4\",\"outcome\":\"completed\",\"aborted\":false," +
            "\"error\":null,\"summary\":null,\"pendingResume\":false,\"reclaimed\":null}"
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        val event = tracker.update(list(session("s", "ready", settled))).single()
        assertEquals("completed", event.outcome)
        assertEquals("pong", event.finalText)
        assertEquals("", event.error)
        assertFalse(event.failed)
        assertFalse(event.pendingResume)
    }

    @Test fun blankDocumentsAndBrokenListsAreRejected() {
        // A session row that is not an object, or a list that is cut off mid-way.
        assertTrue(SettlementTracker().update("{\"sessions\":[{\"sessionId\":\"a\",\"status\":\"ready\"},{\"sessionId\":").isEmpty())
        assertTrue(SettlementTracker().update("{\"sessions\":[{\"sessionId\":\"a\",\"status\":\"ready\"},42]}").isEmpty())
    }

    // ---- Persisted snapshot: restarts, watchdogs and catch-up ---------------

    @Test fun snapshotRestoresTheBaselineSoARunEndingAfterARestartIsReported() {
        val before = SettlementTracker()
        before.update(list(session("a", "running"), session("b", "ready", completed("old"), endedAt = 1_000)))
        val snapshot = before.snapshot()

        // A new tracker, as after the process was killed and restarted.
        val after = SettlementTracker()
        assertTrue(after.restore(snapshot))
        // The first read after the restart is not a fresh baseline: the run
        // that ended while the watcher was gone is reported.
        val events = after.update(list(
            session("a", "offline", completed("run-a", "done"), endedAt = 5_000),
            session("b", "ready", completed("old"), endedAt = 1_000),
        ))
        assertEquals(1, events.size)
        assertEquals("a", events.single().sessionId)
        assertFalse(events.single().failed)
    }

    @Test fun snapshotDoesNotReplayAlreadyAnnouncedRuns() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        assertEquals(1, tracker.update(list(session("s", "ready", completed("run-1"), endedAt = 2_000))).size)
        val snapshot = tracker.snapshot()

        val restored = SettlementTracker()
        assertTrue(restored.restore(snapshot))
        assertTrue(restored.update(list(session("s", "ready", completed("run-1"), endedAt = 2_000))).isEmpty())
        // A new run in the same session still announces after the restore.
        assertTrue(restored.update(list(session("s", "running"))).isEmpty())
        assertEquals(1, restored.update(list(session("s", "ready", completed("run-2"), endedAt = 3_000))).size)
    }

    @Test fun waitingAnnouncementIsAlsoRememberedAcrossARestart() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        assertEquals(1, tracker.update(list(session("s", "awaiting_input"))).size)
        val restored = SettlementTracker()
        assertTrue(restored.restore(tracker.snapshot()))
        // Still waiting after the restart: not announced a second time.
        assertTrue(restored.update(list(session("s", "awaiting_input"))).isEmpty())
    }

    @Test fun snapshotOfAnUnprimedTrackerStaysUnprimed() {
        val restored = SettlementTracker()
        assertTrue(restored.restore(SettlementTracker().snapshot()))
        // Nothing was watched yet: the next read is still the baseline.
        assertTrue(restored.update(list(session("s", "running"))).isEmpty())
        assertEquals(1, restored.update(list(session("s", "ready", completed("r1")))).size)
    }

    @Test fun malformedSnapshotsAreRejectedWithoutChangingState() {
        val tracker = SettlementTracker()
        tracker.update(list(session("s", "running")))
        for (bad in listOf("", "not json", "{}", "{\"primed\":true}", "{\"primed\":true,\"sessions\":{}}",
            "{\"primed\":true,\"sessions\":[{}]}",
            "{\"primed\":true,\"sessions\":[{\"id\":\"x\"}]}",
            "{\"primed\":\"yes\",\"sessions\":[]}")) {
            assertFalse(bad, tracker.restore(bad))
        }
        // The original state survived the rejected restores.
        val events = tracker.update(list(session("s", "ready", completed("run-1"))))
        assertEquals(1, events.size)
    }

    @Test fun snapshotRoundTripsSessionIdsWithAwkwardCharacters() {
        // Escaped quotes and backslashes in the id, as a node could send them.
        val rawJson = list("""{"sessionId":"id \"q\" \\ slash","status":"running"}""")
        val tracker = SettlementTracker()
        tracker.update(rawJson)
        val restored = SettlementTracker()
        assertTrue(restored.restore(tracker.snapshot()))
        val ended = list("""{"sessionId":"id \"q\" \\ slash","status":"ready","lastTurnEndedAt":5}""")
        assertEquals(1, restored.update(ended).size)
    }


    // ---- Runs that never appeared in an active state -------------------------

    @Test fun aNewSessionThatAppearsAlreadySettledAfterTheBaselineIsReported() {
        val tracker = SettlementTracker()
        tracker.update(list(session("old", "ready", completed("run-old"), endedAt = 5_000)), now = 10_000)
        // A brand-new session is created and finishes between two reads, so
        // the watcher never once sees it `running`; its end time is after
        // the baseline began.
        val events = tracker.update(
            list(
                session("old", "ready", completed("run-old"), endedAt = 5_000),
                session("short", "offline", completed("run-short", "quick"), endedAt = 12_000),
            ),
            now = 13_000,
        )
        assertEquals(1, events.size)
        assertEquals("short", events.single().sessionId)
        assertEquals("quick", events.single().finalText)
        assertFalse(events.single().failed)
        // Read again: the same new row is not replayed.
        assertTrue(tracker.update(
            list(
                session("old", "ready", completed("run-old"), endedAt = 5_000),
                session("short", "offline", completed("run-short", "quick"), endedAt = 12_000),
            ),
            now = 14_000,
        ).isEmpty())
    }

    @Test fun aNewSessionThatEndedBeforeTheBaselineBeganIsNotReplayed() {
        val tracker = SettlementTracker()
        tracker.update(list(), now = 10_000)
        // The node reports a settlement from well before the baseline began
        // (an old session listed only now) — not one that ended while watching.
        val before = 10_000 - 6 * 60_000L
        assertTrue(tracker.update(
            list(session("old", "ready", completed("run-old"), endedAt = before)),
            now = 11_000,
        ).isEmpty())
    }

    @Test fun aNewSessionIsReportedWithinClockSkewGrace() {
        val tracker = SettlementTracker()
        tracker.update(list(), now = 10_000)
        // A node clock a few minutes behind the phone must not hide a run.
        val events = tracker.update(
            list(session("short", "ready", completed("r"), endedAt = 9_000 - 4 * 60_000)),
            now = 12_000,
        )
        assertEquals(1, events.size)
        assertEquals("short", events.single().sessionId)
    }

    @Test fun aNewSessionAlreadyWaitingAfterTheBaselineIsReportedAsWaiting() {
        val tracker = SettlementTracker()
        tracker.update(list(), now = 10_000)
        val events = tracker.update(list(session("q", "awaiting_input")), now = 12_000)
        assertEquals(1, events.size)
        assertTrue(events.single().awaitingInput)
        assertTrue(tracker.update(list(session("q", "awaiting_input")), now = 13_000).isEmpty())
    }

    @Test fun aNewSessionThatAppearsAsRunningStaysQuietUntilItEnds() {
        val tracker = SettlementTracker()
        tracker.update(list(), now = 10_000)
        assertTrue(tracker.update(list(session("new", "running")), now = 11_000).isEmpty())
        val events = tracker.update(list(session("new", "ready", completed("r", "done"), endedAt = 12_000)), now = 12_500)
        assertEquals(1, events.size)
        assertFalse(events.single().awaitingInput)
    }

    @Test fun snapshotRestoresPrimedTimeForNewSessions() {
        val before = SettlementTracker()
        before.update(list(), now = 10_000)
        val restored = SettlementTracker()
        assertTrue(restored.restore(before.snapshot()))
        // A session that ended while the watcher was gone appears after the
        // restore and is reported even though it was never seen before.
        val events = restored.update(
            list(session("short", "offline", completed("r", "done"), endedAt = 15_000)),
            now = 20_000,
        )
        assertEquals(1, events.size)
        assertEquals("short", events.single().sessionId)
    }

    @Test fun anOldSnapshotWithoutPrimedTimeStillReportsNewSessionsAfterRestore() {
        val old = "{\"primed\":true,\"sessions\":[{\"id\":\"a\",\"active\":true,\"awaiting\":false," +
            "\"endedAt\":null,\"waiting\":false,\"ended\":false}]}"
        val tracker = SettlementTracker()
        assertTrue(tracker.restore(old))
        // The first read after restoring an old snapshot adopts now=50_000,
        // still reports the tracked run ending, and does not replay an old
        // settlement that ended before that.
        val events = tracker.update(
            list(
                session("a", "offline", completed("ra", "done"), endedAt = 20_000),
                session("old", "ready", completed("old"), endedAt = 50_000 - 6 * 60_000L),
            ),
            now = 50_000,
        )
        assertEquals(listOf("a"), events.map { it.sessionId })
        assertEquals(1, tracker.update(
            list(session("fresh", "ready", completed("rf"), endedAt = 60_000)),
            now = 61_000,
        ).size)
    }

}
