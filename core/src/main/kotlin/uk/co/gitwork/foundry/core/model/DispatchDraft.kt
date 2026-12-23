package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.send

/**
 * A field of a client task Dispatch can write ("Draft with Dispatch" on the web). It only writes when
 * asked and never saves: what comes back goes in the form for the person to check.
 */
@Serializable
enum class DispatchDraftField {
    @SerialName("description") DESCRIPTION,
    @SerialName("acceptanceCriteria") ACCEPTANCE_CRITERIA,
}

/** Either a saved task or one being written, never both. The lengths are the server's own limits. */
@Serializable
class DispatchDraftRequest private constructor(
    val field: DispatchDraftField,
    private val taskId: String? = null,
    private val draft: NewTask? = null,
    /** What's in the field already, which the draft builds on. */
    private val hint: String? = null,
) {
    /** A task that isn't saved yet. */
    @Serializable
    private class NewTask(val clientId: String, val title: String, val otherField: String?)

    companion object {
        fun saved(field: DispatchDraftField, taskId: String, written: String) =
            DispatchDraftRequest(field, taskId = taskId, hint = clean(written, 2_000))

        fun new(field: DispatchDraftField, clientId: String, title: String, written: String, other: String) =
            DispatchDraftRequest(field, draft = NewTask(clientId, title.trim().cutTo(300), clean(other, 4_000)), hint = clean(written, 2_000))

        private fun clean(text: String, limit: Int): String? = text.trim().ifEmpty { null }?.cutTo(limit)
    }
}

@Serializable
data class DispatchDraft(
    /** The field's text, in Markdown; null when there wasn't enough to go on, and [reason] says why. */
    val text: String? = null,
    val reason: String? = null,
    val sources: List<Source>? = null,
) {
    @Serializable data class Source(val kind: String, val id: String, val label: String)
}

/**
 * Whether Dispatch has anything besides the title to write from. No AI is asked, and someone without
 * Dispatch is simply told no.
 */
@Serializable
data class DispatchDraftReadiness(val ready: Boolean)

object DispatchDraftApi {
    /** Waits as long as the route itself does. */
    fun write(request: DispatchDraftRequest): Endpoint<DispatchDraft> =
        send(HttpMethod.POST, "api/dispatch/draft", request, timeoutSeconds = 120)

    fun readinessForTask(taskId: String): Endpoint<DispatchDraftReadiness> = get("api/dispatch/draft", "taskId" to taskId)
    fun readinessForClient(clientId: String): Endpoint<DispatchDraftReadiness> = get("api/dispatch/draft", "clientId" to clientId)
}
