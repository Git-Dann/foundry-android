package uk.co.gitwork.foundry.pulse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.PulseCheck
import uk.co.gitwork.foundry.core.model.PulseCheckGroup
import uk.co.gitwork.foundry.core.model.PulseCheckKind
import uk.co.gitwork.foundry.core.model.PulseCheckStatus
import uk.co.gitwork.foundry.core.model.PulseDecisionChoice
import uk.co.gitwork.foundry.core.model.PulseScan
import uk.co.gitwork.foundry.core.model.PulseScanChanges
import uk.co.gitwork.foundry.core.model.PulseScoreBreakdown
import uk.co.gitwork.foundry.core.model.canManagePulse
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.core.text.looselyContains
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.Fact
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SearchPage
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import java.time.ZoneId

/** The scan one of its pages is about, read again if the phone had put the app away. */
@Composable
private fun WithScan(scanId: String, modifier: Modifier, content: @Composable (PulseScan) -> Unit) {
    val desk = pulseDesk()
    val scope = rememberCoroutineScope()
    LaunchedEffect(desk, scanId) { if (desk.report(scanId).valueOrNull == null) desk.load(scanId) }
    LoadableContent(desk.report(scanId), { scope.launch { desk.load(scanId) } }, modifier, content)
}

/** One check in a list. A critical one says so. */
@Composable
internal fun CheckRow(check: PulseCheck, position: RowPosition, showsArea: Boolean, onClick: () -> Unit) {
    val isCritical = check.severity == "CRITICAL" && check.isFinding
    val needsEvidence = check.status == PulseCheckStatus.EVIDENCE_REQUIRED
    GroupRow(
        position = position,
        supporting = when {
            isCritical -> { { Text(if (showsArea) "Critical \u00B7 ${check.category}" else "Critical", color = FoundryTheme.severity.danger) } }
            needsEvidence -> { { Text(check.status.label) } }
            showsArea -> { { Text(check.category) } }
            else -> null
        },
        onClick = onClick,
    ) { Text(check.label) }
}

@Composable
internal fun AreaRow(area: PulseScoreBreakdown.Category, position: RowPosition) {
    val score = area.score
    GroupRow(
        Modifier.semantics(mergeDescendants = true) { stateDescription = "${area.fail} to fix, ${area.warn} worth fixing, ${area.pass} passing" }, position,
        supporting = if (score == null) null else {
            {
                LinearProgressIndicator(
                    { score.coerceIn(0, 100) / 100f }, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp).clearAndSetSemantics {},
                    color = scoreColour(score), drawStopIndicator = {},
                )
            }
        },
        trailing = { Text(score?.toString() ?: "Not scored", style = if (score == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium) },
    ) { Text(area.category) }
}

@Composable
internal fun AreasScreen(scanId: String) = DetailPage("All areas", LocalNavigator.current::back) { padding ->
    WithScan(scanId, Modifier.padding(padding)) { scan ->
        val areas = scan.scoreBreakdown?.byCategory.orEmpty()
        val unscored = areas.filter { it.score == null }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
            group(areas.scored(), key = { it.category }) { area, position -> AreaRow(area, position) }
            if (unscored.isNotEmpty()) {
                header("Not scored")
                group(unscored, key = { it.category }) { area, position -> GroupRow(area.category, position = position) }
                item { GroupNote("Nothing in these could be scored, which isn\u2019t the same as passing.") }
            }
        }
    }
}

/** Every check of one kind, by area. */
@Composable
internal fun ChecksScreen(scanId: String, list: CheckList) {
    val desk = pulseDesk()
    val navigator = LocalNavigator.current
    var search by rememberSaveable { mutableStateOf("") }
    SearchPage("Search \u201C${list.title.lowercase()}\u201D", search, { search = it }, navigator::back) { padding ->
        WithScan(scanId, Modifier.padding(padding)) { scan ->
            val words = search.trim()
            val groups = PulseCheckGroup.groups(desk.checks(scan, list).filter { words.isEmpty() || it.label.looselyContains(words) || it.category.looselyContains(words) })
            val notes = when (list) {
                CheckList.UNCHECKED -> scan.scoreBreakdown?.collectors?.gaps.orEmpty()
                CheckList.SET_ASIDE -> listOf("Your team accepted these risks, or decided they aren\u2019t real issues.")
                else -> emptyList()
            }
            if (groups.isEmpty() && words.isNotEmpty()) EmptyState("No results for \u201C$words\u201D", modifier = Modifier.padding(padding))
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
                if (words.isEmpty() && notes.isNotEmpty()) item("notes") { Column { notes.forEach { GroupNote(it) } } }
                groups.forEach { group ->
                    header(group.category)
                    group(group.checks, key = { it.id }) { check, position -> CheckRow(check, position, showsArea = false) { navigator.open(PulseCheckRoute(scanId, check.id)) } }
                }
            }
        }
    }
}

/** One check: what Pulse found, how to fix it where it says, and what it saw. */
@Composable
internal fun CheckScreen(scanId: String, checkId: String) {
    val desk = pulseDesk()
    val check = desk.report(scanId).valueOrNull?.checks?.firstOrNull { it.id == checkId }
    SnackbarMessage(desk.message) { desk.message = null }
    DetailPage(check?.label ?: "Check", LocalNavigator.current::back) { padding ->
        WithScan(scanId, Modifier.padding(padding)) {
            if (check == null) EmptyState("Couldn\u2019t find that check", modifier = Modifier.padding(padding))
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
                item { CheckDetails(desk, scanId, check) }
            }
        }
    }
}

@Composable
private fun CheckDetails(desk: PulseDesk, scanId: String, check: PulseCheck) = Column {
    val app = LocalApp.current
    val words = check.explanation
    val severity = FoundryTheme.severity
    Facts(listOf(
        Fact("Result", check.status.label, when (check.status.kind) {
            PulseCheckKind.FIX -> severity.danger
            PulseCheckKind.WORTH_FIXING -> severity.warning
            PulseCheckKind.PASSING -> severity.success
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }),
        Fact("Area", check.category),
        check.severity?.takeIf { check.isFinding }?.let { Fact("Severity", sentence(it)) },
        check.confidence?.let { Fact("Confidence", sentence(it)) },
    ))
    check.confidenceReason?.trim()?.ifEmpty { null }?.let { GroupNote(it) }

    desk.decision(scanId, check)?.let { decision ->
        SectionHeader("Your team\u2019s decision")
        GroupRow(decision.label, supporting = decision.note?.trim()?.ifEmpty { null })
    }
    SectionHeader(if (check.status.kind == PulseCheckKind.UNCHECKED) "Why it couldn\u2019t be checked" else "What Pulse found")
    Words(words.found, "Pulse didn\u2019t record any more about this check.")
    if (check.isFinding) {
        SectionHeader("How to fix it")
        Words(words.fix, "This check doesn\u2019t come with separate steps. What Pulse found says what\u2019s missing.")
        if (app.me?.canManagePulse == true) WhatToDo(desk, scanId, check)
    }
    check.evidence?.trim()?.ifEmpty { null }?.let { evidence ->
        SectionHeader("Evidence")
        Card { SelectionContainer { Text(evidence, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)) } }
    }
}

private fun sentence(word: String) = word.lowercase().replaceFirstChar(Char::uppercase)

/** A task on the client's board, or a decision that it can stay. */
@Composable
private fun WhatToDo(desk: PulseDesk, scanId: String, check: PulseCheck) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var isSaving by remember { mutableStateOf(false) }
    var deciding by rememberSaveable { mutableStateOf<PulseDecisionChoice?>(null) }
    fun run(work: suspend () -> Unit) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        isSaving = true
        scope.launch { try { work() } finally { isSaving = false } }
    }
    val rows = buildList<Pair<String, (() -> Unit)?>> {
        if (desk.isOnBoard(scanId, check)) add("On the board" to null)
        else if (desk.hasBoard(scanId) == true) add("Add to board" to { run { desk.sendToBoard(scanId, check) } })
        if (desk.decision(scanId, check) != null) add("Open again" to { run { desk.reopen(scanId, check) } })
        else {
            add("Accept the risk" to { deciding = PulseDecisionChoice.ACCEPTED_RISK })
            add("Not a real issue" to { deciding = PulseDecisionChoice.FALSE_POSITIVE })
        }
    }
    SectionHeader("What to do")
    rows.forEachIndexed { index, (label, action) -> GroupRow(label, position = RowPosition(index, rows.size), enabled = !isSaving, onClick = action) }
    if (desk.hasBoard(scanId) == false) GroupNote("Link this scan to a client on the web to add its findings to their board.")
    deciding?.let { DecisionForm(desk, scanId, check, it) { deciding = null } }
}

private const val LONGEST_NOTE = 1000

/** Why a finding can stay as it is. The team sees the reason on the next scans of the project too. */
@Composable
private fun DecisionForm(desk: PulseDesk, scanId: String, check: PulseCheck, choice: PulseDecisionChoice, onDismiss: () -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    val isRisk = choice == PulseDecisionChoice.ACCEPTED_RISK
    val words = note.trim()
    FormScreen(
        if (isRisk) "Accept the risk" else "Not a real issue", "Save", onDismiss, edited = words.isNotEmpty(), canSave = words.length <= LONGEST_NOTE,
        onSave = { desk.decide(scanId, check, choice, words.ifEmpty { null }) },
    ) {
        GroupNote(check.label + ". " + if (isRisk) "It comes off the list of things to fix, and comes back if it gets worse." else "It\u2019s set aside until Pulse finds something different.")
        TextFieldRow(
            if (isRisk) "Why it\u2019s acceptable" else "What Pulse got wrong", note, { note = it }, singleLine = false, minLines = 4,
            isError = words.length > LONGEST_NOTE, supporting = "${words.length} of $LONGEST_NOTE".takeIf { words.length > LONGEST_NOTE },
        )
    }
}

/** What moved since the last scan of the same thing. What this scan couldn't check again is never listed as fixed. */
@Composable
internal fun ChangesScreen(scanId: String) {
    val desk = pulseDesk()
    val changes = desk.changes(scanId)
    val since = changes?.previousCompletedAt?.let { "Since ${Dates.short(it.atZone(ZoneId.systemDefault()).toLocalDate())}" }
    DetailPage(since ?: "Since last time", LocalNavigator.current::back) { padding ->
        WithScan(scanId, Modifier.padding(padding)) {
            if (changes == null) EmptyState("Nothing has changed", modifier = Modifier.padding(padding))
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp)) {
                fun section(title: String, items: List<PulseScanChanges.Item>) {
                    if (items.isEmpty()) return
                    header(title)
                    group(items, key = { "$title ${it.checkKey}" }) { item, position -> GroupRow(item.label, position = position, supporting = item.detail ?: item.category) }
                }
                section("New", changes.newIssues)
                section("Got worse", changes.regressed)
                section("Fixed", changes.fixed)
                section("Couldn\u2019t be checked again", changes.unverified)
            }
        }
    }
}
