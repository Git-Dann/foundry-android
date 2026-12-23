package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.NullsLeftOut
import uk.co.gitwork.foundry.core.api.SkippingBadItems
import uk.co.gitwork.foundry.core.api.get

/** Search across Foundry's records (`GET /api/search?q=`, the web's command menu, src/lib/global-search.ts). */
@Serializable
data class SearchHit(
    val id: String,
    val group: Group,
    val title: String,
    /** A short second line: the client, the status, the date. */
    val hint: String,
    /** Where the web opens it, relative (`/app/portal/<slug>/tasks?task=<id>`). */
    val href: String,
) {
    @Serializable
    enum class Group(val title: String) {
        @SerialName("Tasks") TASKS("Tasks"),
        @SerialName("Requests") REQUESTS("Requests"),
        @SerialName("Meetings") MEETINGS("Meetings"),
        @SerialName("Care") CARE("Care"),
        @SerialName("People") PEOPLE("People"),
    }

    /**
     * The client a hit belongs to, read from its link, so a task or request can open on its client's
     * page in the app.
     */
    val clientSlug: String? get() {
        val parts = WebLink(href).parts
        val portal = parts.indexOf("portal")
        return if (portal < 0) null else parts.getOrNull(portal + 1)
    }

    /** A task's id, when the hit is one. */
    val taskId: String? get() = if (group == Group.TASKS) WebLink(href).query("task") else null
}

/** Unknown groups (one the web adds later) are dropped, not a failure to decode. */
@OptIn(ExperimentalSerializationApi::class)
@KeepGeneratedSerializer
@Serializable(with = SearchResultsReader::class)
data class SearchResults(
    val query: String = "",
    @Serializable(with = SkippingBadItems::class) val hits: List<SearchHit> = emptyList(),
    /** Groups the server couldn't search just now. Never shown as "no results". */
    @Serializable(with = SkippingBadItems::class) val failed: List<SearchHit.Group> = emptyList(),
) {
    /** What the app shows, in the web's order. Care is gone from the app, so its hits are too. */
    fun visible(group: SearchHit.Group): List<SearchHit> =
        if (group == SearchHit.Group.CARE) emptyList() else hits.filter { it.group == group }.take(5)

    companion object {
        private val spaces = Regex("[\\s\\p{Z}]+")

        /**
         * The query as the server will search it, or null when it's too short (the web's rule: two
         * letters, spaces squeezed, at most 80 characters).
         */
        fun normalise(raw: String): String? = raw.replace(spaces, " ").trim().cutTo(80).takeIf { it.length >= 2 }
    }
}

@OptIn(ExperimentalSerializationApi::class)
internal object SearchResultsReader : NullsLeftOut<SearchResults>(SearchResults.generatedSerializer())

object SearchApi {
    fun search(query: String): Endpoint<SearchResults> = get("api/search", "q" to query)
}
