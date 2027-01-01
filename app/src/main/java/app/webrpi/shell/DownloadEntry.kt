package app.webrpi.shell

import java.util.Locale

/** Where one download stands. */
enum class DownloadState(val key: String) {
    QUEUED("queued"),
    RUNNING("running"),
    DONE("done"),
    FAILED("failed"),
    CANCELLED("cancelled");

    companion object {
        fun of(key: String?): DownloadState = entries.firstOrNull { it.key == key } ?: FAILED
    }
}

/**
 * One attachment download, as the shell keeps it.
 *
 * [error] is a code, not a sentence: the list survives a language switch and
 * the sheet turns the code into text each time it draws. Codes are `auth`
 * (the site refused the session), `http:<status>`, `network`, `storage`, and
 * `interrupted` (the app went away mid-download).
 */
data class DownloadEntry(
    val id: String,
    val url: String,
    val name: String,
    val mimeType: String,
    val totalBytes: Long,
    val bytes: Long,
    val state: DownloadState,
    val error: String,
    val createdAt: Long,
    /** The `Content-Disposition` the WebView reported, kept until the response replaces it. */
    val disposition: String = "",
    val userAgent: String = "",
    /** The trusted origin this download belongs to; checked again before the request. */
    val origin: String = "",
) {
    val isActive: Boolean get() = state == DownloadState.QUEUED || state == DownloadState.RUNNING
}

/** Bytes as the shell prints them: coarse, one decimal, no locale-dependent comma. */
fun formatDownloadSize(bytes: Long): String {
    if (bytes < 0) return "0 B"
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(Locale.ROOT, "%.1f %s", value, units[unit])
}

/**
 * The download list as one small JSON document in the app's private files.
 *
 * The reader is [Json], the same one the session watcher uses; this writer
 * matches it exactly and nothing else. A document that cannot be read comes
 * back empty rather than as a guess: a lost list is better than a wrong one.
 */
internal object DownloadStore {
    fun encode(entries: List<DownloadEntry>): String = buildString {
        append("{\"entries\":[")
        entries.forEachIndexed { index, entry ->
            if (index > 0) append(',')
            append('{')
            append("\"id\":").append(quote(entry.id)).append(',')
            append("\"url\":").append(quote(entry.url)).append(',')
            append("\"name\":").append(quote(entry.name)).append(',')
            append("\"mime\":").append(quote(entry.mimeType)).append(',')
            append("\"total\":").append(entry.totalBytes).append(',')
            append("\"bytes\":").append(entry.bytes).append(',')
            append("\"state\":").append(quote(entry.state.key)).append(',')
            append("\"error\":").append(quote(entry.error)).append(',')
            append("\"origin\":").append(quote(entry.origin)).append(',')
            append("\"disposition\":").append(quote(entry.disposition)).append(',')
            append("\"userAgent\":").append(quote(entry.userAgent)).append(',')
            append("\"createdAt\":").append(entry.createdAt)
            append('}')
        }
        append("]}")
    }

    fun decode(text: String): List<DownloadEntry> {
        val root = Json.parse(text) ?: return emptyList()
        return root.get("entries")?.elements()?.mapNotNull { element ->
            val id = element.string("id") ?: return@mapNotNull null
            val url = element.string("url") ?: return@mapNotNull null
            val name = element.string("name") ?: return@mapNotNull null
            DownloadEntry(
                id = id,
                url = url,
                name = name,
                mimeType = element.string("mime").orEmpty(),
                totalBytes = element.number("total")?.toLong() ?: -1L,
                bytes = element.number("bytes")?.toLong() ?: 0L,
                state = DownloadState.of(element.string("state")),
                error = element.string("error").orEmpty(),
                createdAt = element.number("createdAt")?.toLong() ?: 0L,
                origin = element.string("origin").orEmpty(),
                disposition = element.string("disposition").orEmpty(),
                userAgent = element.string("userAgent").orEmpty(),
            )
        } ?: emptyList()
    }

    private fun quote(value: String): String = buildString(value.length + 2) {
        append('"')
        for (character in value) when (character) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (character.code < 0x20) append("\\u%04x".format(character.code)) else append(character)
        }
        append('"')
    }
}
