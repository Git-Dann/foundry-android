package uk.co.gitwork.foundry.dispatch

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.Dispatch
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.CompanyMark
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.PageMargin

/** The box for a question to Dispatch, with who it's about in it. */
@Composable
internal fun Composer(chat: DispatchChat, onPickClient: () -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(chat.focusRequests) { if (chat.focusRequests > 0) focus.requestFocus() }
    QuestionBox(chat.draft, "Ask Dispatch", chat.isAnswering, chat::ask, chat::stop, modifier, focus) { Scope(chat, onPickClient, it) }
}

/** One box for the question, whatever belongs beside it, and the button that sends it or stops the answer. */
@Composable
internal fun QuestionBox(
    draft: TextFieldState,
    placeholder: String,
    isAnswering: Boolean,
    onAsk: (String) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    focus: FocusRequester = remember { FocusRequester() },
    beside: @Composable (Modifier) -> Unit = { Spacer(it) },
) {
    val haptics = LocalHapticFeedback.current
    val isEmpty by remember(draft) { derivedStateOf { draft.text.isBlank() } }

    fun send() {
        if (isEmpty || isAnswering) return
        val question = draft.text.toString()
        draft.clearText()
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        onAsk(question)
    }

    Surface(
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp),
        MaterialTheme.shapes.extraLarge, FoundryTheme.card,
    ) {
        Column {
            TextField(
                draft, Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text(placeholder) },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                onKeyboardAction = { send() },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                beside(Modifier.weight(1f, fill = false))
                FilledIconButton(
                    { if (isAnswering) onStop() else send() }, IconButtonDefaults.shapes(), Modifier.padding(start = 8.dp),
                    enabled = isAnswering || !isEmpty,
                ) {
                    AnimatedContent(isAnswering) { answering ->
                        if (answering) Icon(Icons.Rounded.Stop, "Stop") else Icon(Icons.Rounded.ArrowUpward, "Send")
                    }
                }
            }
        }
    }
}

/** Who the chat is about. Picking someone else starts a new one. */
@Composable
private fun Scope(chat: DispatchChat, onClick: () -> Unit, modifier: Modifier) {
    val app = LocalApp.current
    AssistChip(
        onClick,
        label = { Text(chat.clientName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier.semantics { contentDescription = "Asking about ${chat.clientName}. Change" },
        leadingIcon = {
            if (chat.clientSlug == Dispatch.COMPANY_SLUG) CompanyMark(24.dp)
            else app.clientBook.find(chat.clientSlug).let { ClientMark(chat.clientName, app.api.absoluteUrl(it?.logoUrl), it?.brandColour, size = 24.dp) }
        },
        trailingIcon = { Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(AssistChipDefaults.IconSize)) },
        border = null,
        colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, trailingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant),
    )
}
