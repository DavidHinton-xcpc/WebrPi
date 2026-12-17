package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class MimeTypesTest {
    @Test fun `a known extension decides the type`() {
        assertEquals("application/pdf", MimeTypes.forName("report.pdf"))
        assertEquals("image/png", MimeTypes.forName("shot.png"))
        assertEquals("text/markdown", MimeTypes.forName("notes.md"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            MimeTypes.forName("设备采购报价表.xlsx"),
        )
    }

    @Test fun `an unknown or missing extension keeps the catch-all`() {
        assertEquals("application/octet-stream", MimeTypes.forName("blob"))
        assertEquals("application/octet-stream", MimeTypes.forName("archive.weird"))
        assertEquals("application/octet-stream", MimeTypes.forName("trailing."))
    }

    @Test fun `the site's octet-stream is replaced by the name's type`() {
        // The download route always answers octet-stream so the page cannot
        // render the bytes; the app has to name the file's real type.
        assertEquals("application/pdf", MimeTypes.resolve("report.pdf", "application/octet-stream"))
        assertEquals("text/markdown", MimeTypes.resolve("notes.md", "application/octet-stream; charset=binary"))
        assertEquals("application/pdf", MimeTypes.resolve("report.pdf", null))
    }

    @Test fun `a specific header type wins over the name`() {
        assertEquals("image/webp", MimeTypes.resolve("download", "image/webp"))
        assertEquals("text/plain", MimeTypes.resolve("notes.md", "text/plain; charset=utf-8"))
    }

    @Test fun `the catch-all reads as opaque in its usual spellings`() {
        assertEquals(true, MimeTypes.isOpaque(null))
        assertEquals(true, MimeTypes.isOpaque(""))
        assertEquals(true, MimeTypes.isOpaque("application/octet-stream"))
        assertEquals(true, MimeTypes.isOpaque("binary/octet-stream"))
        assertEquals(false, MimeTypes.isOpaque("application/pdf"))
        assertEquals(false, MimeTypes.isOpaque("text/plain"))
    }
}
