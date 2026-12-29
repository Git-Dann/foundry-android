package uk.co.gitwork.foundry.messages

import androidx.compose.material3.SnackbarHostState
import uk.co.gitwork.foundry.ui.offersUndo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.TeamMessage
import uk.co.gitwork.foundry.core.model.TeamMessagePage
import uk.co.gitwork.foundry.core.model.TeamMessagesApi
import uk.co.gitwork.foundry.ui.Loadable
import java.time.Instant

/** Messages between people on the team: what came to you, and what you sent. */
class MessagesModel(private val api: ApiClient) : ViewModel() {
    private val boxes = mutableStateMapOf<Boolean, Loadable<TeamMessagePage>>()
    var error by mutableStateOf<ApiError?>(null)
    private var loadingMore = false
    /** Removed here, though Foundry may not have heard yet: a read in the meantime doesn't bring them back. */
    private val leaving = mutableSetOf<String>()

    fun box(sent: Boolean): Loadable<TeamMessagePage> = boxes[sent] ?: Loadable.Loading

    /** The message if a list already has it, so its page opens with something on it. */
    fun known(id: String): TeamMessage? = boxes.values.firstNotNullOfOrNull { box -> box.valueOrNull?.messages?.firstOrNull { it.id == id } }

    suspend fun load(sent: Boolean): ApiError? {
        val request = TeamMessagesApi.list(sent)
        if (boxes[sent]?.valueOrNull == null) api.cached(request)?.let { boxes[sent] = Loadable.Ready(it) }
        try {
            val fresh = api.send(request)
            boxes[sent] = Loadable.Ready(fresh.copy(messages = fresh.messages.filter { it.id !in leaving }))
            return null
        } catch (failure: ApiError) {
            if (boxes[sent]?.valueOrNull == null) boxes[sent] = Loadable.Failed(failure)
            return failure
        }
    }

    suspend fun loadMore(sent: Boolean) {
        val page = box(sent).valueOrNull ?: return
        val cursor = page.nextCursor ?: return
        if (loadingMore) return
        loadingMore = true
        try {
            val next = api.send(TeamMessagesApi.list(sent, cursor))
            val have = page.messages.map { it.id }.toSet()
            boxes[sent] = Loadable.Ready(next.copy(messages = page.messages + next.messages.filter { it.id !in have && it.id !in leaving }))
        } catch (failure: ApiError) {
            error = failure
        } finally { loadingMore = false }
    }

    /** One message, read by opening it. */
    suspend fun open(id: String): TeamMessage {
        val message = api.send(TeamMessagesApi.message(id)).message
        if (!message.isAuthor && message.readAt == null) setRead(message, true)
        return message
    }

    fun setRead(message: TeamMessage, read: Boolean) =
        change(false, TeamMessagesApi.setRead(message.id, read)) { list -> list.map { if (it.id == message.id) it.copy(readAt = if (read) Instant.now() else null) else it } }

    fun dismiss(message: TeamMessage, snackbar: SnackbarHostState) {
        leaving += message.id
        change(false, TeamMessagesApi.dismiss(message.id), { snackbar.offersUndo("Removed").also { if (it) leaving -= message.id } }) { list -> list.filter { it.id != message.id } }
    }
    fun delete(message: TeamMessage) = change(true, TeamMessagesApi.delete(message.id)) { list -> list.filter { it.id != message.id } }

    suspend fun send(subject: String, body: String, to: List<String>) {
        api.send(TeamMessagesApi.send(subject, body, to))
        load(sent = true)
    }

    private fun change(sent: Boolean, endpoint: Endpoint<*>, undone: suspend () -> Boolean = { false }, apply: (List<TeamMessage>) -> List<TeamMessage>) {
        val before = boxes[sent]
        before?.valueOrNull?.let { boxes[sent] = Loadable.Ready(it.copy(messages = apply(it.messages))) }
        viewModelScope.launch {
            if (undone()) { if (before != null) boxes[sent] = before; return@launch }
            try {
                api.send(endpoint)
            } catch (failure: ApiError) {
                if (before != null) boxes[sent] = before
                error = failure
            }
        }
    }
}
