package uk.co.gitwork.foundry.core.model

import java.net.URLDecoder

/**
 * Where tapping a Foundry notification goes. The server sends `kind: "notification"` and a `path`
 * (`/app/portal/<client>/...`); what the app has a screen for opens in the app, anything else opens
 * on the web, and an unusable path just opens the app.
 */
sealed interface NotificationRoute {
    data class Client(val slug: String) : NotificationRoute
    /** A client's wiki, at a section when the link names one (`#intake`). */
    data class Wiki(val slug: String, val section: String?) : NotificationRoute
    data class Task(val id: String, val clientSlug: String) : NotificationRoute
    data class Message(val id: String) : NotificationRoute
    data object Backstage : NotificationRoute
    data object Monitors : NotificationRoute
    data object Documents : NotificationRoute
    data class Document(val id: String) : NotificationRoute
    data object Pulse : NotificationRoute
    data class PulseReport(val scanId: String) : NotificationRoute
    /** Someone's card, by their Staff record. */
    data class Person(val recordId: String) : NotificationRoute
    data class Web(val path: String) : NotificationRoute

    /** The app has a screen for it. */
    val isNative: Boolean get() = this !is Web

    companion object {
        /** From a push message's data. */
        fun of(payload: Map<String, String>): NotificationRoute? = payload["path"]?.let { of(it) }

        fun of(path: String): NotificationRoute? {
            // Only a path on Foundry itself: never a full URL a payload could point anywhere.
            if (!path.startsWith("/") || path.startsWith("//")) return null
            return native(WebLink(path)) ?: Web(path)
        }

        private fun native(link: WebLink): NotificationRoute? {
            val parts = link.parts
            if (parts.firstOrNull() != "app") return null
            val third = parts.getOrNull(2).orEmpty()
            val fourth = parts.getOrNull(3).orEmpty()
            return when (parts.getOrNull(1) to parts.size) {
                "portal" to 3, "clients" to 3 -> Client(third)
                "portal" to 4, "clients" to 4 -> when (fourth) {
                    "wiki" -> Wiki(third, link.fragment?.takeIf { it.isNotEmpty() })
                    "tasks" -> link.query("task")?.takeIf { it.isNotEmpty() }?.let { Task(it, clientSlug = third) }
                    else -> null
                }
                "messages" to 3 -> Message(third)
                "messages" to 2 -> link.query("open")?.takeIf { it.isNotEmpty() }?.let { Message(it) }
                "staff" to 3 -> if (third == "developers" || third == "hiring") null else Person(third)
                "docs" to 2 -> Documents
                "docs" to 3 -> if (isRecordId(third)) Document(third) else null
                "docs" to 4 -> if (third == "press" && isRecordId(fourth)) Document(fourth) else null
                "pulse" to 2 -> Pulse
                "pulse" to 3 -> if (isRecordId(third)) PulseReport(third) else null
                "pulse" to 4 -> if (fourth == "report" && isRecordId(third)) PulseReport(third) else null
                "monitors" to 2 -> Monitors
                "backstage" to 2 -> Backstage
                else -> null
            }
        }

        /**
         * A record's id, never the name of a page beside it ("analytics", "projects"): the server's
         * ids are 25 letters and digits.
         */
        private fun isRecordId(part: String) = part.length >= 20 && part.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
    }
}

/** A relative link from the server, in parts. */
internal class WebLink(link: String) {
    private val address = link.substringBefore('#')
    val fragment: String? = if ('#' in link) decode(link.substringAfter('#')) else null
    val parts: List<String> = decode(address.substringBefore('?')).split("/").filter { it.isNotEmpty() }

    fun query(name: String): String? = address.substringAfter('?', "").split("&")
        .firstOrNull { it.substringBefore('=') == name && '=' in it }?.let { decode(it.substringAfter('=')) }

    // A plus is a plus here, not a space.
    private fun decode(text: String) = runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)
}
