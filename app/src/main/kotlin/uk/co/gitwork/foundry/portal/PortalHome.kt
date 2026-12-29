package uk.co.gitwork.foundry.portal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import uk.co.gitwork.foundry.core.text.Dates
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.automirrored.rounded.ContactSupport
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.RocketLaunch
import java.time.Instant
import uk.co.gitwork.foundry.home.HomeCard
import uk.co.gitwork.foundry.home.HomeShelf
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
import uk.co.gitwork.foundry.ui.SheetButtons
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.wiki.WikiContents
import uk.co.gitwork.foundry.wiki.WikiModel

/** Something only the client can move on. */
internal data class NeedsYou(
    val id: String, val kind: Need, val title: String, val detail: String, val action: String = kind.action,
    val since: Instant? = null, val blocker: ClientWiki.Blocker? = null, val route: Route? = null, val tab: Tab? = null,
)

internal enum class Need(val label: String, val icon: ImageVector, val action: String) {
    QUESTION("Question", Icons.AutoMirrored.Rounded.ContactSupport, "Reply"),
    CHECK("Ready to check", Icons.Rounded.Visibility, "Check it"),
    CHANGELOG("Changelog", Icons.Rounded.NewReleases, "Read and approve"),
    LAUNCHPAD("Launchpad", Icons.Rounded.RocketLaunch, "Add them"),
}

private const val MOST = 3

/** What the team is waiting for, what's ready to check, what's changed and what's still to send, in that order. */
internal fun ClientWiki.needsYou(plan: WikiPlan?, sections: List<WikiSectionId>): List<NeedsYou> = buildList {
    if (WikiSectionId.INTAKE in sections) {
        val waiting = blockers.filter { !it.isAnswered }
        waiting.take(MOST).forEach { add(NeedsYou("blocker:${it.id}", Need.QUESTION, it.title, it.blockedReason?.ifBlank { null } ?: "The team is waiting to hear from you", since = it.blockedAt, blocker = it)) }
        if (waiting.size > MOST) add(NeedsYou("blockers", Need.QUESTION, "${waiting.size - MOST} more to answer", "In Requests", "See all", route = PortalRequestsRoute, tab = Tab.PORTAL_REQUESTS))
    }
    if (WikiSectionId.BOARD in sections) {
        val ready = plan?.cards.orEmpty().filter { it.waitsOnClient }
        ready.take(MOST).forEach { add(NeedsYou("card:${it.id}", Need.CHECK, it.title, "The team has finished this and wants your say.", route = PortalCardRoute(it.id))) }
        if (ready.size > MOST) add(NeedsYou("cards", Need.CHECK, "${ready.size - MOST} more to check", "In the Plan", "See all", route = PortalPlanRoute, tab = Tab.PORTAL_PLAN))
    }
    if (WikiSectionId.CHANGELOG in sections) {
        val pending = changelog.filter { it.isPending }
        if (pending.isNotEmpty()) add(NeedsYou(
            "changelog", Need.CHANGELOG, if (pending.size == 1) "1 change to approve" else "${pending.size} changes to approve",
            pending.map { it.title }.distinct().take(2).joinToString(", "), route = PortalChangelogRoute, tab = Tab.PORTAL_CHANGELOG,
        ))
    }
    if (WikiSectionId.LAUNCHPAD in sections) {
        val left = launchpad?.progress?.let { it.total - it.settled } ?: 0
        if (left > 0) add(NeedsYou(
            "launchpad", Need.LAUNCHPAD, if (left == 1) "1 thing still needed" else "$left things still needed", "Files, links and answers so the team can start.",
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
        item("needs") {
            HomeShelf(waiting, { it.id }) { need, size ->
                NeedCard(need, size) {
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
    }
    answering?.let { id -> wiki.blockers.firstOrNull { it.id == id }?.let { AnswerSheet(model, it) { answering = null } } }
}

/** One thing only the client can move on, and the button that does it: the same card the team gets on their own Home. */
@Composable
private fun NeedCard(need: NeedsYou, modifier: Modifier, onOpen: () -> Unit) = HomeCard(modifier, onOpen) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) { Icon(need.kind.icon, null, Modifier.padding(8.dp)) }
        Column {
            Text(need.kind.label, style = MaterialTheme.typography.titleSmall)
            need.since?.let { Text(Dates.ago(it), color = quiet, style = MaterialTheme.typography.bodySmall) }
        }
    }
    Column(Modifier.weight(1f)) {
        Text(need.title, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(need.detail, color = quiet, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    Button(onOpen) { Text(need.action) }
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
