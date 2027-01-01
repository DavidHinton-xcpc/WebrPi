package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStoreTest {
    private val sample = listOf(
        DownloadEntry(
            id = "a".repeat(32),
            url = "https://workspace.example/api/v1/projects/p/download?path=report.pdf",
            name = "report.pdf",
            mimeType = "application/pdf",
            totalBytes = 1024,
            bytes = 512,
            state = DownloadState.RUNNING,
            error = "",
            createdAt = 1_700_000_000_000L,
            disposition = "attachment; filename=\"report-zh.pdf\"",
            userAgent = "WebrPi/0.2.50 (Linux; Android 14)",
            origin = "https://workspace.example",
        ),
        DownloadEntry(
            id = "b".repeat(32),
            url = "https://workspace.example/api/v1/projects/p/download?path=%E9%A2%84%E7%AE%97.txt",
            name = "预算 \"2026\".txt",
            mimeType = "text/plain",
            totalBytes = 7,
            bytes = 7,
            state = DownloadState.DONE,
            error = "",
            createdAt = 1_700_000_000_500L,
            disposition = "attachment; filename*=UTF-8''%E9%A2%84%E7%AE%97.txt",
            userAgent = "Mozilla/5.0 (Linux; Android 14)",
            origin = "https://workspace.example/local",
        ),
    )

    @Test fun `round-trips every field`() {
        assertEquals(sample, DownloadStore.decode(DownloadStore.encode(sample)))
    }

    @Test fun `round-trips failure codes and the cancelled state`() {
        val entries = listOf(
            sample[0].copy(state = DownloadState.FAILED, error = "auth"),
            sample[0].copy(state = DownloadState.FAILED, error = "http:404"),
            sample[0].copy(state = DownloadState.CANCELLED),
        )
        assertEquals(entries, DownloadStore.decode(DownloadStore.encode(entries)))
    }

    @Test fun `escapes quotes, backslashes and newlines`() {
        val tricky = sample[1].copy(name = "a\\b\nc\td\"e.txt")
        assertEquals(tricky, DownloadStore.decode(DownloadStore.encode(listOf(tricky))).single())
    }

    @Test fun `an unreadable document comes back empty instead of guessing`() {
        assertEquals(emptyList<DownloadEntry>(), DownloadStore.decode(""))
        assertEquals(emptyList<DownloadEntry>(), DownloadStore.decode("not json"))
        assertEquals(emptyList<DownloadEntry>(), DownloadStore.decode("{\"entries\":[]"))
        assertEquals(emptyList<DownloadEntry>(), DownloadStore.decode("{\"other\":1}"))
    }

    @Test fun `an entry without an id, url or name is dropped`() {
        val decoded = DownloadStore.decode(
            "{\"entries\":[{\"id\":\"x\"},{\"url\":\"https://x/\"},{\"id\":\"y\",\"url\":\"https://x/\"},{\"id\":\"z\",\"url\":\"https://x/\",\"name\":\"n\"}]}",
        )
        assertEquals(listOf("z"), decoded.map { it.id })
    }

    @Test fun `an unknown state reads as failed, never as done`() {
        val decoded = DownloadStore.decode(
            "{\"entries\":[{\"id\":\"x\",\"url\":\"https://x/\",\"name\":\"n\",\"state\":\"weird\",\"createdAt\":1}]}",
        ).single()
        assertEquals(DownloadState.FAILED, decoded.state)
    }

    @Test fun `sizes are printed coarsely without a locale comma`() {
        assertEquals("0 B", formatDownloadSize(-1))
        assertEquals("512 B", formatDownloadSize(512))
        assertEquals("1.0 KB", formatDownloadSize(1024))
        assertEquals("1.5 MB", formatDownloadSize(1024 * 1024 + 512 * 1024))
        assertEquals("2.0 GB", formatDownloadSize(2L * 1024 * 1024 * 1024))
    }

    @Test fun `the entry is active only while it is queued or running`() {
        val base = sample[0]
        assertTrue(base.copy(state = DownloadState.QUEUED).isActive)
        assertTrue(base.copy(state = DownloadState.RUNNING).isActive)
        listOf(DownloadState.DONE, DownloadState.FAILED, DownloadState.CANCELLED).forEach {
            assertTrue(!base.copy(state = it).isActive)
        }
    }

    @Test fun `every failure code has its own sentence in both languages`() {
        val codes = listOf("auth", "network", "tls", "storage", "interrupted", "origin", "http:404")
        for (language in listOf("zh", "en")) {
            val texts = codes.map { DownloadError.text(language, it) }
            assertEquals(codes.size, texts.toSet().size)
            assertTrue(texts.none { it.contains('%') || it.isBlank() })
        }
    }

    @Test fun `an unknown failure code still reads as a network failure`() {
        assertEquals(DownloadError.text("en", "network"), DownloadError.text("en", "something-else"))
        assertEquals(DownloadError.text("zh", "network"), DownloadError.text("zh", ""))
    }
}
