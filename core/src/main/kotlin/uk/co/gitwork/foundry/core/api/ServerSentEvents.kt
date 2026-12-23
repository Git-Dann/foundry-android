package uk.co.gitwork.foundry.core.api

/** One server-sent event: Dispatch answers as a stream of these (`/api/dispatch/chat`). */
data class ServerSentEvent(val event: String = "message", val data: String)

/** Reads the `text/event-stream` format one line at a time, as the WHATWG spec describes it. */
class ServerSentEventParser {
    private var event = ""
    private val data = mutableListOf<String>()

    /** Feed one line without its ending; returns an event when a blank line completes one. */
    fun feed(line: String): ServerSentEvent? {
        if (line.isEmpty()) {
            val finished = if (data.isEmpty()) null else ServerSentEvent(event.ifEmpty { "message" }, data.joinToString("\n"))
            event = ""
            data.clear()
            return finished
        }
        if (line.startsWith(":")) return null // a comment, used as a keep-alive
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        val value = if (colon < 0) "" else line.substring(colon + 1).removePrefix(" ")
        when (field) {
            "event" -> event = value
            "data" -> data += value
        }
        return null
    }

    /** A last event the server didn't close with a blank line. */
    fun finish(): ServerSentEvent? = feed("")
}
