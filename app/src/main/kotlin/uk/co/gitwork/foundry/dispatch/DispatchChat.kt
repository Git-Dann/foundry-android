package uk.co.gitwork.foundry.dispatch

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.Dispatch
import uk.co.gitwork.foundry.core.model.DispatchActionCard
import uk.co.gitwork.foundry.core.model.DispatchActionEdits
import uk.co.gitwork.foundry.core.model.DispatchApi
import uk.co.gitwork.foundry.core.model.DispatchBrief
import uk.co.gitwork.foundry.core.model.DispatchCitation
import uk.co.gitwork.foundry.core.model.DispatchEvent
import uk.co.gitwork.foundry.core.model.DispatchQuestion
import uk.co.gitwork.foundry.core.model.DispatchTimelineItem
import uk.co.gitwork.foundry.core.model.ask

@Immutable
sealed interface Turn {
    val id: String

    data class Question(override val id: String, val text: String) : Turn
    data class Answer(override val id: String, val text: String, val sources: List<DispatchCitation> = emptyList(), val finished: Boolean = false) : Turn
    data class Action(val card: DispatchActionCard, val state: ActionState = ActionState.Pending) : Turn {
        override val id: String get() = card.id
    }
    data class Notice(override val id: String, val text: String) : Turn
}

@Immutable
sealed interface ActionState {
    data object Pending : ActionState
    data object Working : ActionState
    /** [status] is done, cancelled or failed. */
    data class Decided(val status: String, val message: String) : ActionState
}

/**
 * One chat with Dispatch: the brief it opens on, what's been said, and the answer arriving. The same
 * assistant as the web panel and Slack; the phone adds which client, and which of their tasks, it
 * was asked from.
 */
@Stable
class DispatchChat(
    private val api: ApiClient,
    private val scope: CoroutineScope,
    clientSlug: String,
    clientName: String,
    private val focusTaskId: String? = null,
    private val onAsk: (slug: String, name: String) -> Unit = { _, _ -> },
) {
    var clientSlug by mutableStateOf(clientSlug)
        private set
    var clientName by mutableStateOf(clientName)
        private set
    var brief by mutableStateOf<DispatchBrief?>(null)
        private set
    /** Why the brief didn't load, in the server's words. */
    var briefFailure by mutableStateOf<String?>(null)
        private set

    val turns = mutableStateListOf<Turn>()
    /** What Dispatch is doing right now, while it answers ("Reading the board…"). */
    var status by mutableStateOf<String?>(null)
        private set
    var isAnswering by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    /** What's in the question box. Kept with the chat, so "Change this" on a card can fill it. */
    val draft = TextFieldState()
    /** Counts up to put the cursor in the question box. */
    var focusRequests by mutableIntStateOf(0)
        private set

    var conversationId: String? = null
        private set
    private var answering: Job? = null
    private var made = 0
    private fun newId() = "turn-${made++}"

    suspend fun loadBrief() {
        if (brief != null || turns.isNotEmpty()) return
        briefFailure = null
        val endpoint = DispatchApi.brief(clientSlug, focusTaskId)
        if (brief == null) brief = api.cached(endpoint)
        try { brief = api.send(endpoint) } catch (error: ApiError) { if (brief == null) briefFailure = error.message }
    }

    suspend fun load(id: String) {
        isLoading = true
        try {
            val found = api.send(DispatchApi.conversation(id))
            conversationId = found.id
            clientSlug = found.client?.slug ?: Dispatch.COMPANY_SLUG
            clientName = found.client?.name ?: DispatchDesk.WHOLE_COMPANY
            turns.clear()
            found.timeline.forEach { item -> put(turn(item)) }
        } catch (error: ApiError) {
            message = error.message
        } finally {
            isLoading = false
        }
    }

    fun ask(question: String) {
        val text = question.trim()
        if (text.isEmpty() || isAnswering) return
        onAsk(clientSlug, clientName)
        val answer = begin(text)
        val request = DispatchQuestion(
            text, conversationId,
            clientSlug = clientSlug.takeIf { conversationId == null },
            focusTaskId = focusTaskId.takeIf { conversationId == null },
        )
        answering = scope.launch {
            try {
                api.ask(request).collect { apply(it, answer) }
            } catch (error: ApiError) {
                turns += Turn.Notice(newId(), error.message)
            } finally {
                finish(answer)
            }
        }
    }

    /** Stops the answer arriving. What came so far stays. */
    fun stop() { answering?.cancel() }

    /** Puts words in the box for the person to finish. */
    fun write(text: String) {
        draft.setTextAndPlaceCursorAtEnd(text)
        focusRequests++
    }

    /** Starts a reply that changes a proposed action, rather than confirming or cancelling it. */
    fun revise(card: DispatchActionCard) = write("Not quite. For \u201C${card.title.filter { it != '\u201C' && it != '\u201D' }}\u201D, ")

    /**
     * Returns null when it went through, or what the server said. The card goes back to waiting then.
     * Runs with the chat, so closing the page halfway can't leave a card working for ever.
     */
    suspend fun decide(card: DispatchActionCard, confirm: Boolean, edits: DispatchActionEdits? = null): String? = scope.async {
        set(card.id, ActionState.Working)
        try {
            val result = api.send(DispatchApi.decide(card.id, confirm, edits))
            set(card.id, ActionState.Decided(result.status, result.message))
            null
        } catch (error: ApiError) {
            set(card.id, ActionState.Pending)
            error.message
        }
    }.await()

    /** The same, straight from the card's buttons. */
    fun settle(card: DispatchActionCard, confirm: Boolean) {
        scope.launch { decide(card, confirm)?.let { message = it } }
    }

    internal fun begin(question: String): String {
        turns += Turn.Question(newId(), question)
        isAnswering = true
        status = null
        return newId()
    }

    internal fun apply(event: DispatchEvent, answer: String) {
        when (event) {
            is DispatchEvent.Conversation -> conversationId = event.id
            is DispatchEvent.Text -> {
                status = null
                val at = turns.indexOfLast { it.id == answer }
                val so = turns.getOrNull(at) as? Turn.Answer
                if (so == null) turns += Turn.Answer(answer, event.delta) else turns[at] = so.copy(text = so.text + event.delta)
            }
            is DispatchEvent.Status -> status = event.text
            is DispatchEvent.Action -> put(Turn.Action(event.card))
            is DispatchEvent.Sources -> change(answer) { it.copy(sources = event.citations) }
            is DispatchEvent.Notice -> turns += Turn.Notice(newId(), event.text)
            is DispatchEvent.Client -> { clientSlug = event.slug; clientName = event.name }
            DispatchEvent.Done, is DispatchEvent.Unknown -> {}
        }
    }

    internal fun finish(answer: String) {
        change(answer) { it.copy(finished = true) }
        isAnswering = false
        status = null
    }

    private fun turn(item: DispatchTimelineItem): Turn = when (item) {
        is DispatchTimelineItem.Question -> Turn.Question(newId(), item.text)
        is DispatchTimelineItem.Answer -> Turn.Answer(newId(), item.text, finished = true)
        is DispatchTimelineItem.Action -> item.record.run {
            Turn.Action(DispatchActionCard(id, kind, title, lines), if (status == "pending") ActionState.Pending else ActionState.Decided(status, message.orEmpty()))
        }
    }

    /** The same action twice is one card: its id is also its place in the list. */
    private fun put(turn: Turn) {
        val at = turns.indexOfFirst { it.id == turn.id }
        if (at < 0) turns += turn else turns[at] = turn
    }

    private fun change(answer: String, edit: (Turn.Answer) -> Turn.Answer) {
        val at = turns.indexOfLast { it.id == answer }
        (turns.getOrNull(at) as? Turn.Answer)?.let { turns[at] = edit(it) }
    }

    private fun set(id: String, state: ActionState) {
        val at = turns.indexOfFirst { it.id == id }
        (turns.getOrNull(at) as? Turn.Action)?.let { turns[at] = it.copy(state = state) }
    }
}
