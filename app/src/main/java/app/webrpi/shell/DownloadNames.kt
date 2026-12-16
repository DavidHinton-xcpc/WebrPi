package app.webrpi.shell

import java.net.URI
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Picks the file name a downloaded attachment is saved under.
 *
 * The site sends `Content-Disposition: attachment; filename="…"; filename*=UTF-8''…`
 * and puts the original path in the URL's `path` query parameter. Both are
 * hints from the server, so everything is reduced to one safe name: no
 * directory part, no control characters, no separators, and short enough for
 * the filesystem. Pure Kotlin so the rules can be tested without a device.
 */
object DownloadNames {
    /** Kept under the 255-byte name limit of the filesystems the app writes to. */
    private const val MAX_LENGTH = 128

    private const val FALLBACK = "download"

    /** A browser upload's stored name: a dashed UUID and a hyphen before the original name. */
    private val UPLOAD_PREFIX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}-")

    fun resolve(contentDisposition: String?, url: String): String {
        val raw = contentDisposition?.let(::dispositionFileName)
            ?: urlFileName(url)
            ?: FALLBACK
        return stripUploadPrefix(raw, url)
    }

    /**
     * The site stores an attachment as `.rpi/uploads/<uuid>-<name>` and its
     * page shows the original name by dropping the UUID. The download URL's
     * `path` says whether this file is such an upload, so the saved name
     * matches what the page called the file instead of carrying the UUID.
     */
    private fun stripUploadPrefix(name: String, url: String): String {
        if (!isUploadPath(url)) return name
        val stripped = UPLOAD_PREFIX.replaceFirst(name, "")
        return stripped.takeIf { it.isNotBlank() && it != "." && it != ".." } ?: name
    }

    private fun isUploadPath(url: String): Boolean {
        val parsed = try {
            URI(url)
        } catch (_: Exception) {
            return false
        }
        val path = parsed.rawQuery
            ?.split('&')
            ?.firstOrNull { it.startsWith("path=", ignoreCase = true) }
            ?.substringAfter('=', "")
            ?.let { percentDecode(it, StandardCharsets.UTF_8, plusAsSpace = true) }
            ?: return false
        return path.startsWith(".rpi/uploads/", ignoreCase = true)
    }

    /** `filename*` (RFC 5987) wins over `filename`; the header may be a full `attachment` header. */
    private fun dispositionFileName(header: String): String? {
        var plain: String? = null
        var extended: String? = null
        for (parameter in splitParameters(header).drop(1)) {
            val separator = parameter.indexOf('=')
            if (separator <= 0) continue
            val key = parameter.substring(0, separator).trim().lowercase(Locale.ROOT)
            val value = parameter.substring(separator + 1).trim()
            when (key) {
                "filename" -> plain = unquote(value)
                "filename*" -> extended = decodeExtended(value)
            }
        }
        return clean(extended) ?: clean(plain)
    }

    /** Splits on `;` outside quoted strings, so a name may contain one. */
    private fun splitParameters(header: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var quoted = false
        var escaped = false
        for (character in header) {
            when {
                escaped -> {
                    current.append(character)
                    escaped = false
                }
                quoted && character == '\\' -> {
                    current.append(character)
                    escaped = true
                }
                character == '"' -> {
                    quoted = !quoted
                    current.append(character)
                }
                character == ';' && !quoted -> {
                    parts.add(current.toString().trim())
                    current.setLength(0)
                }
                else -> current.append(character)
            }
        }
        parts.add(current.toString().trim())
        return parts
    }

    private fun unquote(value: String): String {
        if (value.length < 2 || !value.startsWith('"') || !value.endsWith('"')) return value
        val inner = value.substring(1, value.length - 1)
        val result = StringBuilder(inner.length)
        var escaped = false
        for (character in inner) {
            when {
                escaped -> {
                    result.append(character)
                    escaped = false
                }
                character == '\\' -> escaped = true
                else -> result.append(character)
            }
        }
        return result.toString()
    }

    /** `charset'language'percent-encoded`, e.g. `UTF-8''%E9%A2%84%E7%AE%97.txt`. */
    private fun decodeExtended(value: String): String? {
        val pieces = value.split('\'', limit = 3)
        if (pieces.size != 3) return null
        val charset = try {
            Charset.forName(pieces[0].ifBlank { "UTF-8" })
        } catch (_: Exception) {
            return null
        }
        return percentDecode(pieces[2], charset, plusAsSpace = false)
    }

    private fun percentDecode(value: String, charset: Charset, plusAsSpace: Boolean): String? {
        val bytes = ArrayList<Byte>(value.length)
        var index = 0
        while (index < value.length) {
            val character = value[index]
            when {
                character == '%' && index + 2 < value.length -> {
                    val high = hexValue(value[index + 1])
                    val low = hexValue(value[index + 2])
                    if (high == null || low == null) return null
                    bytes.add(((high shl 4) or low).toByte())
                    index += 3
                }
                character == '+' && plusAsSpace -> {
                    bytes.add(' '.code.toByte())
                    index += 1
                }
                else -> {
                    bytes.addAll(character.toString().toByteArray(StandardCharsets.UTF_8).asList())
                    index += 1
                }
            }
        }
        return String(bytes.toByteArray(), charset)
    }

    private fun hexValue(character: Char): Int? = when (character) {
        in '0'..'9' -> character - '0'
        in 'a'..'f' -> character - 'a' + 10
        in 'A'..'F' -> character - 'A' + 10
        else -> null
    }

    /** The `path` query parameter the site's download URL carries, else its last segment. */
    private fun urlFileName(url: String): String? {
        val parsed = try {
            URI(url)
        } catch (_: Exception) {
            return null
        }
        val fromQuery = parsed.rawQuery
            ?.split('&')
            ?.firstOrNull { it.startsWith("path=", ignoreCase = true) }
            ?.substringAfter('=', "")
            ?.let { percentDecode(it, StandardCharsets.UTF_8, plusAsSpace = true) }
        clean(fromQuery)?.let { return it }
        val last = parsed.rawPath.orEmpty().substringAfterLast('/')
        return clean(percentDecode(last, StandardCharsets.UTF_8, plusAsSpace = false))
    }

    /** One path component, printable, no filesystem separators, within [MAX_LENGTH]. */
    private fun clean(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val base = value.split('/', '\\')
            .lastOrNull { it.isNotBlank() && it != "." && it != ".." }
            ?: return null
        val sanitized = buildString(base.length) {
            for (character in base) {
                append(
                    if (character.code < 0x20 || character.code == 0x7f ||
                        character in "\"\\/:*?<>|") '_' else character,
                )
            }
        }.trim().trimEnd('.')
        if (sanitized.isEmpty() || sanitized == "." || sanitized == "..") return null
        if (sanitized.length <= MAX_LENGTH) return sanitized
        val dot = sanitized.lastIndexOf('.')
        val extension = if (dot > 0 && sanitized.length - dot <= 16) sanitized.substring(dot) else ""
        return sanitized.take(MAX_LENGTH - extension.length) + extension
    }
}
