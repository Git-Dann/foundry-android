package uk.co.gitwork.foundry.portal

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiPlan
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.PortalCardRoute
import uk.co.gitwork.foundry.shell.PortalChangelogRoute
import uk.co.gitwork.foundry.shell.PortalPlanRoute
import uk.co.gitwork.foundry.shell.PortalRequestsRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.SheetButtons
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.wiki.WikiContents
import uk.co.gitwork.foundry.wiki.WikiModel

/** Something only the client can move on. */
internal data class NeedsYou(val id: String, val title: String, val detail: String, val blocker: ClientWiki.Blocker? = null, val route: Route? = null, val tab: Tab? = null)

private const val MOST = 3

/** What the team is waiting for, what's ready to check, what's changed and what's still to send, in that order. */
internal fun ClientWiki.needsYou(plan: WikiPlan?, sections: List<WikiSectionId>): List<NeedsYou> = buildList {
    if (WikiSectionId.INTAKE in sections) {
        val waiting = blockers.filter { !it.isAnswered }
        waiting.take(MOST).forEach { add(NeedsYou("blocker:${it.id}", it.title, it.blockedReason?.ifBlank { null } ?: "The team is waiting to hear from you", blocker = it)) }
        if (waiting.size > MOST) add(NeedsYou("blockers", "${waiting.size - MOST} more to answer", "In Requests", route = PortalRequestsRoute, tab = Tab.PORTAL_REQUESTS))
    }
    if (WikiSectionId.BOARD in sections) {
        val ready = plan?.cards.orEmpty().filter { it.waitsOnClient }
        ready.take(MOST).forEach { add(NeedsYou("card:${it.id}", it.title, "Ready for you to check", route = PortalCardRoute(it.id))) }
        if (ready.size > MOST) add(NeedsYou("cards", "${ready.size - MOST} more to check", "In the Plan", route = PortalPlanRoute, tab = Tab.PORTAL_PLAN))
    }
    if (WikiSectionId.CHANGELOG in sections) {
        val pending = changelog.filter { it.isPending }
        if (pending.isNotEmpty()) add(NeedsYou(
            "changelog", if (pending.size == 1) "1 change to approve" else "${pending.size} changes to approve",
            pending.map { it.title }.distinct().take(2).joinToString(", "), route = PortalChangelogRoute, tab = Tab.PORTAL_CHANGELOG,
        ))
    }
    if (WikiSectionId.LAUNCHPAD in sections) {
        val left = launchpad?.progress?.let { it.total - it.settled } ?: 0
        if (left > 0) add(NeedsYou(
            "launchpad", if (left == 1) "1 thing still needed" else "$left things still needed", "Files, links and answers for your Launchpad",
            route = WikiPageRoute("", WikiSectionId.LAUNCHPAD),
        ))
    }
}

/** The client's wiki, led by what's waiting on them. What has its own tab isn't listed again. */
@Composable
fun PortalHome(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    var answering by rememberSaveable { mutableStateOf<String?>(null) }
    val waiting = remember(wiki, model.plan, model.sections) { wiki.needsYou(model.plan.valueOrNull, model.sections) }
    WikiContents(model, wiki, leaveOut = remember { Tab.client.mapNotNull { it.section }.toSet() }) {
        if (waiting.isEmpty()) return@WikiContents
        header("Needs you")
        group(waiting, { it.id }) { need, position ->
            GroupRow(need.title, Modifier.animateItem(), position, supporting = need.detail) {
                val route = need.route
                when {
                    need.blocker != null -> answering = need.blocker.id
                    route is WikiPageRoute -> navigator.open(route.copy(slug = model.slug))
                    route != null && need.tab != null -> navigator.open(route, need.tab)
                    route != null -> navigator.open(route)
                }
            }
        }
    }
    answering?.let { id -> wiki.blockers.firstOrNull { it.id == id }?.let { AnswerSheet(model, it) { answering = null } } }
}

/** The client's word on something the team is waiting for: a note, a link, or nothing when it's already done. */
@Composable
fun AnswerSheet(model: WikiModel, blocker: ClientWiki.Blocker, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val was = blocker.blockedResponse.orEmpty()
    var words by rememberSaveable { mutableStateOf(was) }
    var sending by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val tooLong = words.length > MAX_ANSWER
    FoundrySheet(onDismiss, if (blocker.isAnswered) "Your reply" else "Waiting on you", edited = words != was, sending = sending) { close ->
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(blocker.title, style = MaterialTheme.typography.titleMedium)
            blocker.blockedReason?.ifBlank { null }?.let { Text(it, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            OutlinedTextField(
                words, { words = it; failure = null }, Modifier.padding(vertical = 16.dp).fillMaxWidth(), label = { Text("A note or a link") }, minLines = 3,
                isError = tooLong || failure != null,
                supportingText = { Text(failure ?: if (tooLong) "Keep it under 4,000 characters." else "The team is told as soon as you send it. Leave it empty if it\u2019s already sorted.") },
            )
        }
        SheetButtons(if (words.isBlank()) "It\u2019s sorted" else "Send", onPrimary = {
            sending = true
            scope.launch {
                failure = model.answerBlocker(blocker, words)
                sending = false
                if (failure == null) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); close() }
            }
        }, enabled = !sending && !tooLong)
    }
}

private const val MAX_ANSWER = 4_000
