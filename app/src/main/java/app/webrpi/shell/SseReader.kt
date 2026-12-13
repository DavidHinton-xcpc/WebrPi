package app.webrpi.shell

import java.io.BufferedReader

/**
 * Reads server-sent events line by line. Pure framing logic, separated from
 * the socket so it is unit-tested without a network.
 *
 * Only what the node emits is understood: `event:` names, `data:` payloads,
 * and `:` comment lines, which it sends every 15 s as a keep-alive. A blank
 * line ends an event. The caller keeps reading while [next] returns
 * [Decision.KeepAlive]; a named event ends the stream so the session list is
 * re-read, which is the only thing the event is used for.
 */
class SseReader(private val lines: Sequence<String>) {
    enum class Decision { KeepAlive, Changed }

    /** Event name and data of the first real event, or null at end of stream. */
    fun next(): Pair<String, String>? {
        var name = ""
        val data = ArrayList<String>()
        for (line in lines) {
            when {
                line.isEmpty() -> if (data.isNotEmpty() || name.isNotEmpty()) return name to data.joinToString("\n")
                line.startsWith(":") -> Unit // keep-alive comment
                line.startsWith("data:") -> data += line.removePrefix("data:").removePrefix(" ")
                line.startsWith("event:") -> name = line.removePrefix("event:").removePrefix(" ")
            }
        }
        return null
    }

    companion object {
        /** Frame reader over a stream, delivering lines without terminators. */
        fun from(reader: BufferedReader) = SseReader(reader.lineSequence())
    }
}
