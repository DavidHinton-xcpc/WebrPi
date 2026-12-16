package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNamesTest {
    @Test fun `prefers the extended file name over the plain one`() {
        assertEquals(
            "预算 2026.txt",
            DownloadNames.resolve(
                "attachment; filename=\"__ 2026.txt\"; filename*=UTF-8''%E9%A2%84%E7%AE%97%202026.txt",
                "https://workspace.example/api/v1/projects/p/download?path=budget.txt",
            ),
        )
    }

    @Test fun `reads the plain file name the server sends`() {
        assertEquals(
            "plain text.txt",
            DownloadNames.resolve(
                "attachment; filename=\"plain text.txt\"",
                "https://workspace.example/api/v1/projects/p/download?path=other.txt",
            ),
        )
    }

    @Test fun `keeps only the last path component of the disposition name`() {
        assertEquals(
            "safe.txt",
            DownloadNames.resolve("attachment; filename=\"../../safe.txt\"", "https://workspace.example/download"),
        )
        assertEquals(
            "safe.txt",
            DownloadNames.resolve("attachment; filename=\"C:\\\\temp\\\\safe.txt\"", "https://workspace.example/download"),
        )
    }

    @Test fun `replaces characters a file system cannot take`() {
        assertEquals(
            "line_break.txt",
            DownloadNames.resolve("attachment; filename=\"line\nbreak.txt\"", "https://workspace.example/download"),
        )
        assertEquals(
            "a_b_c.txt",
            DownloadNames.resolve("attachment; filename=\"a:b*c.txt\"", "https://workspace.example/download"),
        )
    }

    @Test fun `falls back to the download url's path parameter`() {
        assertEquals(
            "manual.bin",
            DownloadNames.resolve(null, "https://workspace.example/api/v1/projects/p/download?path=assets%2Fmanual.bin"),
        )
        assertEquals(
            "预算 2026.txt",
            DownloadNames.resolve(null, "https://workspace.example/api/v1/projects/p/download?path=%E9%A2%84%E7%AE%97+2026.txt"),
        )
    }

    @Test fun `falls back to the last url segment, else download`() {
        assertEquals(
            "report.pdf",
            DownloadNames.resolve(null, "https://workspace.example/files/report.pdf"),
        )
        assertEquals("download", DownloadNames.resolve(null, "https://workspace.example/"))
        assertEquals("download", DownloadNames.resolve(null, "https://workspace.example"))
        assertEquals("download", DownloadNames.resolve("attachment; filename=\"\"", "https://workspace.example/"))
        assertEquals("download", DownloadNames.resolve(null, "https://workspace.example/.."))
    }

    @Test fun `ignores a header that is not an attachment`() {
        assertEquals(
            "path.txt",
            DownloadNames.resolve("inline", "https://workspace.example/download?path=path.txt"),
        )
        assertEquals(
            "file.txt",
            DownloadNames.resolve("attachment", "https://workspace.example/download?path=file.txt"),
        )
    }

    @Test fun `handles a semicolon inside the quoted name`() {
        assertEquals(
            "a;b.txt",
            DownloadNames.resolve("attachment; filename=\"a;b.txt\"", "https://workspace.example/download"),
        )
    }

    @Test fun `keeps the extension when shortening a long name`() {
        val long = "x".repeat(200) + ".docx"
        val resolved = DownloadNames.resolve("attachment; filename=\"$long\"", "https://workspace.example/download")
        assertTrue(resolved.length <= 128)
        assertTrue(resolved.endsWith(".docx"))
    }

    @Test fun `a name that cleans away to nothing falls back to download`() {
        assertEquals("download", DownloadNames.resolve(null, "https://workspace.example/.."))
        assertEquals("download", DownloadNames.resolve("attachment; filename=\"/\"", "https://workspace.example/"))
    }

    @Test fun `decodes a legacy charset in an extended name`() {
        // GBK for 中文 is %D6%D0%CE%C4.
        assertEquals(
            "中文.txt",
            DownloadNames.resolve(
                "attachment; filename=\"__.txt\"; filename*=GBK''%D6%D0%CE%C4.txt",
                "https://workspace.example/download",
            ),
        )
    }
}
