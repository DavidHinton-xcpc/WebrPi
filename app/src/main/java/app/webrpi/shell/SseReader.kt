package app.webrpi.shell

import java.io.BufferedReader

/**
 * Reads server-sent events line by line. Pure framing logic, separated from
 * the socket so it is unit-tested without a network.
 *
 * Only what the node emits is understood: `event:` names, `data:` payloads,
 * and `:` comment lines, which it sends every 15 s as a keep-alive. A blank
 * line ends an event.
 *
 * [next] returns on the first thing that arrives: a named event, a keep-alive
 * comment, or the end of the stream. Returning on a keep-alive matters. While
 * a stream stays quiet its read timeout never fires, so if keep-alive comments
 * were skipped the watcher would never come back to read the session list — a
 * run that began and ended between two events would go unreported. Each
 * keep-alive is therefore also the cue to re-read the list.
 *
 * A reader is stateful: call [next] repeatedly on the same instance. Partial
 * `event:`/`data:` lines are kept until their blank terminator or until a
 * keep-alive interrupts them.
 */
class SseReader(private val lines: Iterator<String>) {
    constructor(sequence: Sequence<String>) : this(sequence.iterator())

    sealed class Frame {
        /** A complete event: its name (empty when unnamed) and data. */
        data class Event(val name: String, val data: String) : Frame()

        /** A `:` comment line; the node's 15 s keep-alive. */
        data object KeepAlive : Frame()

        /** The stream has ended (or the socket timed out). */
        data object End : Frame()
    }

    private val data = ArrayList<String>()
    private var name = ""

    fun next(): Frame {
        while (lines.hasNext()) {
            val line = lines.next()
            when {
                line.isEmpty() -> if (data.isNotEmpty() || name.isNotEmpty()) {
                    val event = Frame.Event(name, data.joinToString("\n"))
                    name = ""
                    data.clear()
                    return event
                }
                line.startsWith(":") -> return Frame.KeepAlive
                line.startsWith("data:") -> data += line.removePrefix("data:").removePrefix(" ")
                line.startsWith("event:") -> name = line.removePrefix("event:").removePrefix(" ")
            }
        }
        return Frame.End
    }

    companion object {
        /** Frame reader over a stream, delivering lines without terminators. */
        fun from(reader: BufferedReader) = SseReader(reader.lineSequence())
    }
}
