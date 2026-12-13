package app.webrpi.shell

/**
 * Minimal read-only JSON reader for the two small documents the notifier
 * consumes: the session list and a streamed event. `org.json` is an
 * unimplemented stub in host-side unit tests, so these documents are read
 * directly instead. It is deliberately not a general parser: anything it
 * cannot read comes back as null, never as a guess.
 */
internal class Json private constructor(private val src: String, private val start: Int, private val end: Int) {
    val isObject = src[start] == '{'
    val isArray = src[start] == '['

    /** Object member, or null when this is not an object or the key is absent. */
    fun get(key: String): Json? {
        if (!isObject) return null
        var found: Json? = null
        forEachMember { name, value ->
            if (name == key) found = value
            found == null // stop at the first match
        }
        return found
    }

    fun string(key: String): String? = get(key)?.takeIf { it.isString }?.text
    fun number(key: String): Double? = get(key)?.number()
    fun bool(key: String): Boolean? = get(key)?.takeIf { it.isLiteral }?.let { it.text.toBooleanStrictOrNull() }
    fun obj(key: String) = get(key)?.takeIf { it.isObject }

    /** Elements of an array, in order; empty for anything that is not an array. */
    fun elements(): List<Json> {
        if (!isArray) return emptyList()
        val out = ArrayList<Json>()
        forEachElement { out += it; true }
        return out
    }

    private inline fun forEachMember(visit: (String, Json) -> Boolean) {
        var cursor = skipSpace(start + 1)
        if (peek(cursor) == '}') return
        while (cursor < end) {
            if (peek(cursor) != '"') return
            val nameStart = cursor
            cursor = skipString(cursor) ?: return
            val name = unescape(src.substring(nameStart + 1, cursor - 1))
            cursor = skipSpace(cursor)
            if (peek(cursor) != ':') return
            cursor = skipSpace(cursor + 1)
            val value = valueAt(cursor) ?: return
            if (!visit(name, value)) return
            cursor = skipSpace(value.end)
            if (peek(cursor) != ',') return
            cursor = skipSpace(cursor + 1)
        }
    }

    private inline fun forEachElement(visit: (Json) -> Boolean) {
        var cursor = skipSpace(start + 1)
        if (peek(cursor) == ']') return
        while (cursor < end) {
            val value = valueAt(cursor) ?: return
            if (!visit(value)) return
            cursor = skipSpace(value.end)
            if (peek(cursor) != ',') return
            cursor = skipSpace(cursor + 1)
        }
    }

    private fun valueAt(from: Int): Json? {
        val stop = skipValue(from) ?: return null
        return Json(src, from, stop)
    }

    /** Index just past the value at [from], or null on malformed input. */
    private fun skipValue(from: Int): Int? {
        return when (peek(from)) {
            '"' -> skipString(from)
            '{', '[' -> skipNested(from)
            't', 'f', 'n', '-', in '0'..'9' -> {
                var cursor = from
                while (cursor < end && src[cursor] !in ",]} \t\r\n") cursor++
                cursor
            }
            else -> null
        }
    }

    /** Index just past the object or array at [from], or null if unbalanced. */
    private fun skipNested(from: Int): Int? {
        var depth = 0
        var cursor = from
        var inString = false
        while (cursor < end) {
            val c = src[cursor]
            if (inString) {
                if (c == '\\') cursor++ else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '{', '[' -> depth++
                '}', ']' -> if (--depth == 0) return cursor + 1
            }
            cursor++
        }
        return null
    }

    /** Index just past the string literal at [from], or null if unterminated. */
    private fun skipString(from: Int): Int? {
        var cursor = from + 1
        while (cursor < end) {
            when (src[cursor]) {
                '\\' -> cursor++
                '"' -> return cursor + 1
            }
            cursor++
        }
        return null
    }

    private fun peek(at: Int): Char = if (at < end) src[at] else '\u0000'

    private fun skipSpace(from: Int): Int {
        var cursor = from
        while (cursor < end && src[cursor].isWhitespace()) cursor++
        return cursor
    }

    private val isString get() = peek(start) == '"'
    private val isLiteral get() = peek(start) == 't' || peek(start) == 'f'
    private val text: String
        get() = if (isString) unescape(src.substring(start + 1, end - 1)) else src.substring(start, end)

    private fun number(): Double? = if (isString || isObject || isArray) null else text.toDoubleOrNull()

    companion object {
        /** Parses one complete document, or returns null. */
        fun parse(text: String): Json? {
            val start = text.indexOfFirst { !it.isWhitespace() }
            if (start < 0) return null
            val node = Json(text, start, text.length)
            val stop = node.skipValue(start) ?: return null
            // Trailing content other than whitespace means this is not one document.
            var cursor = stop
            while (cursor < text.length && text[cursor].isWhitespace()) cursor++
            return if (cursor == text.length) Json(text, start, stop) else null
        }

        private fun unescape(raw: String): String {
            if ('\\' !in raw) return raw
            val out = StringBuilder(raw.length)
            var index = 0
            while (index < raw.length) {
                val c = raw[index]
                if (c != '\\' || index + 1 >= raw.length) { out.append(c); index++; continue }
                when (val e = raw[index + 1]) {
                    'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r')
                    'b' -> out.append('\b'); 'f' -> out.append('\u000C')
                    'u' -> if (index + 6 <= raw.length) {
                        raw.substring(index + 2, index + 6).toIntOrNull(16)?.let { out.append(it.toChar()) }
                        index += 4
                    }
                    else -> out.append(e)
                }
                index += 2
            }
            return out.toString()
        }
    }
}
