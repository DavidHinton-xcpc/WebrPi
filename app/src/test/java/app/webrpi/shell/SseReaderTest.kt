package app.webrpi.shell

import org.junit.Assert.*
import org.junit.Test

class SseReaderTest {
    private fun read(vararg lines: String) = SseReader(lines.asSequence()).next()

    @Test fun theKeepAliveCommentIsNotAnEvent() {
        // Exactly what the node sends every 15 s: an empty comment line.
        assertNull(read(":"))
        assertNull(read(":", ""))
        assertNull(read(": ping", ": ping", ""))
    }

    @Test fun readsANamedEventWithItsData() {
        val event = read("event: sessions_changed", "data: {\"sessions\":[]}", "")
        assertEquals("sessions_changed" to "{\"sessions\":[]}", event)
    }

    @Test fun dataMaySpanSeveralLines() {
        val event = read("data: first", "data: second", "")
        assertEquals("" to "first\nsecond", event)
    }

    @Test fun ignoresUnknownFields() {
        val event = read("id: 12", "retry: 3000", "event: sessions_changed", "data: {}", "")
        assertEquals("sessions_changed" to "{}", event)
    }

    @Test fun emptyStreamEndsQuietly() {
        assertNull(read())
    }
}
