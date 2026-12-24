package uk.co.gitwork.foundry.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.NoteMessage
import uk.co.gitwork.foundry.core.model.NotesApi
import uk.co.gitwork.foundry.dispatch.AboveKeyboard
import uk.co.gitwork.foundry.dispatch.AnswerActions
import uk.co.gitwork.foundry.dispatch.Question
import uk.co.gitwork.foundry.dispatch.QuestionBox
import uk.co.gitwork.foundry.dispatch.Thinking
import uk.co.gitwork.foundry.dispatch.chatWidth
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.pageBarColours

/** A conversation about one note. It isn't kept: Foundry is sent the whole of it with every question. */
class NoteChat(private val api: ApiClient, private val noteId: String) : ViewModel() {
    val messages = mutableStateListOf<NoteMessage>()
    val draft = TextFieldState()
    var problem by mutableStateOf<String?>(null)
        private set
    var isAnswering by mutableStateOf(false)
        private set
    private var asking: Job? = null

    fun ask(question: String) {
        if (isAnswering) return
        problem = null
        isAnswering = true
        messages += NoteMessage("user", question.trim().take(LONGEST))
        asking = viewModelScope.launch {
            try {
                messages += NoteMessage("assistant", api.send(NotesApi.ask(noteId, toSend(messages))).answer)
            } catch (e: ApiError) {
                // The question goes back in the box, so nothing has to be typed twice.
                putBack()
                problem = e.message
            } finally {
                isAnswering = false
            }
        }
    }

    fun stop() {
        asking?.cancel()
        isAnswering = false
        putBack()
    }

    private fun putBack() {
        val question = messages.lastOrNull()?.takeIf { it.role == "user" } ?: return
        messages.removeAt(messages.lastIndex)
        if (draft.text.isEmpty()) draft.edit { replace(0, length, question.text) }
    }

    companion object {
        private const val LONGEST = 8_000
        private const val MOST = 30

        /** As much of the end of it as Foundry takes, starting with a question. */
        fun toSend(messages: List<NoteMessage>): List<NoteMessage> =
            messages.takeLast(MOST).dropWhile { it.role != "user" }.map { it.copy(text = it.text.take(LONGEST)) }
    }
}

private val openers = listOf("What was agreed?", "What do I need to do?", "Write a follow-up email")

@Composable
internal fun AskNoteScreen(id: String, title: String) {
    val app = LocalApp.current
    AskNoteScreen(viewModel(key = "ask:$id") { NoteChat(app.api, id) }, title)
}

@Composable
internal fun AskNoteScreen(chat: NoteChat, title: String) {
    val navigator = LocalNavigator.current
    val list = rememberLazyListState()
    LaunchedEffect(chat.messages.size, chat.isAnswering) { if (chat.messages.isNotEmpty()) list.animateScrollToItem(list.layoutInfo.totalItemsCount) }

    AboveKeyboard {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Ask about this note") }, subtitle = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { BackButton(navigator::back) }, colors = pageBarColours(),
                )
            },
            bottomBar = {
                Box(Modifier.fillMaxWidth().background(FoundryTheme.page), Alignment.Center) {
                    QuestionBox(chat.draft, "Ask about this note", chat.isAnswering, chat::ask, chat::stop, Modifier.widthIn(max = chatWidth))
                }
            },
            containerColor = FoundryTheme.page, contentWindowInsets = WindowInsets(0),
        ) { padding ->
            Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
                LazyColumn(Modifier.widthIn(max = chatWidth).fillMaxSize(), list, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    if (chat.messages.isEmpty()) item("openers") {
                        Column(Modifier.padding(PageMargin)) {
                            openers.forEach { SuggestionChip({ chat.ask(it) }, { Text(it) }) }
                        }
                    }
                    itemsIndexed(chat.messages) { _, said ->
                        if (said.role == "user") Question(said.text)
                        else Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                            MarkdownText(said.text, Modifier.padding(horizontal = PageMargin + 4.dp))
                            AnswerActions(said.text)
                        }
                    }
                    if (chat.isAnswering) item("working") { Thinking("Reading the note\u2026") }
                    chat.problem?.let { why ->
                        item("problem") {
                            Text(why, Modifier.padding(horizontal = PageMargin + 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
