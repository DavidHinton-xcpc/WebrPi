package app.webrpi.shell

import org.junit.Assert.*
import org.junit.Test

class SseReaderTest {
    private fun reader(vararg lines: String) = SseReader(lines.asSequence())

    private fun read(vararg lines: String) = reader(*lines).next()

    @Test fun keepAliveCommentIsAFrameOfItsOwn() {
        // Exactly what the node sends every 15 s: an empty comment line. It
        // wakes the caller to re-read the session list instead of being skipped.
        assertEquals(SseReader.Frame.KeepAlive, read(":"))
        assertEquals(SseReader.Frame.KeepAlive, read(": ping"))
    }

    @Test fun readsANamedEventWithItsData() {
        val event = read("event: sessions_changed", "data: {\"sessions\":[]}", "")
        assertEquals(SseReader.Frame.Event("sessions_changed", "{\"sessions\":[]}"), event)
    }

    @Test fun dataMaySpanSeveralLines() {
        val event = read("data: first", "data: second", "")
        assertEquals(SseReader.Frame.Event("", "first\nsecond"), event)
    }

    @Test fun ignoresUnknownFields() {
        val event = read("id: 12", "retry: 3000", "event: sessions_changed", "data: {}", "")
        assertEquals(SseReader.Frame.Event("sessions_changed", "{}"), event)
    }

    @Test fun emptyStreamEndsQuietly() {
        assertEquals(SseReader.Frame.End, read())
    }

    @Test fun aKeepAliveBetweenFramesIsReportedThenReadingContinues() {
        val sse = reader(":", "event: sessions_changed", "data: {}", "", ":", ":")
        assertEquals(SseReader.Frame.KeepAlive, sse.next())
        assertEquals(SseReader.Frame.Event("sessions_changed", "{}"), sse.next())
        assertEquals(SseReader.Frame.KeepAlive, sse.next())
        assertEquals(SseReader.Frame.KeepAlive, sse.next())
        assertEquals(SseReader.Frame.End, sse.next())
        // Reading past the end keeps reporting the end.
        assertEquals(SseReader.Frame.End, sse.next())
    }

    @Test fun aBlankLineAfterAKeepAliveDoesNotEndAnything() {
        // Keep-alives may be followed by a blank line; the next event still reads.
        val sse = reader(": ping", "", "event: sessions_changed", "data: {}", "")
        assertEquals(SseReader.Frame.KeepAlive, sse.next())
        assertEquals(SseReader.Frame.Event("sessions_changed", "{}"), sse.next())
        assertEquals(SseReader.Frame.End, sse.next())
    }
}
