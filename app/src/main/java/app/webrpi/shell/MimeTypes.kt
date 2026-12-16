package app.webrpi.shell

import java.util.Locale

/**
 * The type a downloaded file is offered to other apps as.
 *
 * The site's download route answers every file as
 * `Content-Type: application/octet-stream`, because it must never render the
 * bytes in the page. A file handed to another app with that type gets a
 * generic icon and no viewer, so the name's extension decides instead — the
 * header's type wins only when it is something more specific.
 *
 * Pure Kotlin tables rather than `MimeTypeMap`, which the host-side unit tests
 * stub out; it also keeps the answer independent of whichever system image is
 * installed.
 */
object MimeTypes {
    private const val FALLBACK = "application/octet-stream"

    /** Extensions the shell names itself; covers the site's previewable kinds and common downloads. */
    private val TABLE = mapOf(
        "txt" to "text/plain",
        "log" to "text/plain",
        "md" to "text/markdown",
        "markdown" to "text/markdown",
        "csv" to "text/csv",
        "json" to "application/json",
        "yaml" to "application/yaml",
        "yml" to "application/yaml",
        "xml" to "application/xml",
        "htm" to "text/html",
        "html" to "text/html",
        "css" to "text/css",
        "js" to "text/javascript",
        "mjs" to "text/javascript",
        "ts" to "text/plain",
        "pdf" to "application/pdf",
        "zip" to "application/zip",
        "gz" to "application/gzip",
        "tar" to "application/x-tar",
        "7z" to "application/x-7z-compressed",
        "rar" to "application/vnd.rar",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
        "svg" to "image/svg+xml",
        "ico" to "image/x-icon",
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "m4a" to "audio/mp4",
        "mp4" to "video/mp4",
        "webm" to "video/webm",
        "mov" to "video/quicktime",
        "mkv" to "video/x-matroska",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "apk" to "application/vnd.android.package-archive",
        "epub" to "application/epub+zip",
    )

    /** True when [type] is the catch-all the site's download route answers with. */
    fun isOpaque(type: String?): Boolean {
        val value = type?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return value.isEmpty() || value == FALLBACK || value == "binary/octet-stream"
    }

    /**
     * The type for a file called [name], or [FALLBACK] when its extension is
     * unknown. A name with no extension keeps the catch-all, as nothing else
     * can be inferred from it.
     */
    fun forName(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return TABLE[extension] ?: FALLBACK
    }

    /**
     * The type to record for a download: [headerType] when the site sent a
     * specific one, else the type [name] implies, else the catch-all.
     */
    fun resolve(name: String, headerType: String?): String {
        if (!isOpaque(headerType)) return headerType!!.substringBefore(';').trim()
        return forName(name)
    }
}
