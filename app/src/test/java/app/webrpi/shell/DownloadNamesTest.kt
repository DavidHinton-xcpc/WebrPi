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

    @Test fun `drops the uuid the site stores an upload under`() {
        // The site keeps an upload as .rpi/uploads/<uuid>-<name> and its own
        // page shows the name without the uuid; the saved name matches.
        assertEquals(
            "设备采购报价表.xlsx",
            DownloadNames.resolve(
                "attachment; filename=\"c1b4a118-612e-4188-abcd-2578a76f9f8c-设备采购报价表.xlsx\"",
                "https://workspace.example/api/v1/projects/p/download?path=.rpi%2Fuploads%2Fc1b4a118-612e-4188-abcd-2578a76f9f8c-%E8%AE%BE%E5%A4%87%E9%87%87%E8%B4%AD%E6%8A%A5%E4%BB%B7%E8%A1%A8.xlsx",
            ),
        )
    }

    @Test fun `keeps the uuid when the file is not an upload`() {
        assertEquals(
            "c1b4a118-612e-4188-abcd-2578a76f9f8c-report.pdf",
            DownloadNames.resolve(
                "attachment; filename=\"c1b4a118-612e-4188-abcd-2578a76f9f8c-report.pdf\"",
                "https://workspace.example/api/v1/projects/p/download?path=docs%2Freport.pdf",
            ),
        )
    }

    @Test fun `keeps the uuid when stripping would leave nothing`() {
        assertEquals(
            "c1b4a118-612e-4188-abcd-2578a76f9f8c-",
            DownloadNames.resolve(
                "attachment; filename=\"c1b4a118-612e-4188-abcd-2578a76f9f8c-\"",
                "https://workspace.example/api/v1/projects/p/download?path=.rpi%2Fuploads%2Fc1b4a118-612e-4188-abcd-2578a76f9f8c-",
            ),
        )
    }
}
