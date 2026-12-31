package uk.co.gitwork.foundry.atlas

import kotlin.math.abs
import uk.co.gitwork.foundry.home.HomeCard
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.AtlasYear
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.core.text.looselyContains
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.AtlasClientRoute
import uk.co.gitwork.foundry.shell.AtlasMapRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.EitherButtons
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.SearchPage
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Atlas on Home: whether the work is keeping up with what's asked for. */
@Composable
fun AtlasCard(model: AtlasModel, modifier: Modifier = Modifier, onClick: () -> Unit) = HomeCard(modifier.fillMaxWidth(), onClick) {
    val directory = model.directory.valueOrNull
    val gap = directory?.let { it.created - it.done } ?: 0
    val busy = directory?.clients?.isNotEmpty() == true
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AtlasMark(size = 52.dp, isOnline = model.status.isLit)
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    directory == null -> if (model.failure == null) "Connecting to Atlas" else "Couldn\u2019t reach Atlas"
                    !busy -> "Ask Atlas"
                    gap > 0 -> "Work is arriving faster than it\u2019s finished"
                    gap < 0 -> "You\u2019re getting ahead"
                    else -> "Keeping pace"
                },
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            Text(
                when {
                    directory != null && !model.status.isLit -> title(model)
                    !busy || gap == 0 -> "Ask about any client"
                    else -> "${abs(gap)} more ${if (abs(gap) == 1) "task" else "tasks"} ${if (gap > 0) "in than out" else "finished than added"} in four weeks"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Green while the Work Mac is there; the words beside it say so too. */
@Composable
internal fun Dot(model: AtlasModel) =
    // As tall as the title's line, so it sits beside it however large the text is.
    Box(Modifier.height(with(LocalDensity.current) { 24.sp.toDp() }), Alignment.Center) {
        Box(Modifier.size(10.dp).background(if (model.status == AtlasStatus.CONNECTED) FoundryTheme.severity.success else MaterialTheme.colorScheme.outline, CircleShape))
    }

/**
 * The whole business through Atlas: is it connected, is work arriving faster than it leaves, and
 * which clients that's about. A client opens to ask about it.
 */
@Composable
fun AtlasScreen() {
    val navigator = LocalNavigator.current
    val model = sessionModel { AtlasModel(it.api) }
    val scope = rememberCoroutineScope()
    var search by rememberSaveable { mutableStateOf("") }
    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.load() }
        onPauseOrDispose { reading.cancel() }
    }
    SearchPage(
        "Find a client to ask about", search, { search = it }, navigator::back,
        actions = { IconButton({ navigator.open(AtlasMapRoute) }) { AtlasMark(Modifier.semantics { contentDescription = "Everything Atlas is connected to" }, 28.dp, isOnline = model.status.isLit) } },
    ) { padding ->
        Refreshable({ model.load() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                if (search.isBlank()) {
                    item("status") { Status(model, Modifier.animateItem()) }
                    header("Last 12 months")
                    when (val year = model.year) {
                        Loadable.Loading -> item("year") { Panel(Modifier.animateItem()) { LoadingState(Modifier.height(200.dp)) } }
                        is Loadable.Failed -> item("year") { GroupRow("Couldn\u2019t load this", supporting = year.error.message, onClick = { scope.launch { model.load() } }) }
                        is Loadable.Ready -> {
                            item("year") { Panel(Modifier.animateItem()) { Activity(year.value) } }
                            year.value.comparison?.let { (before, latest) ->
                                header("${latest.name} against ${before.name}", key = "comparison")
                                val rows = listOfNotNull(
                                    Triple("Tasks in", before.created, latest.created), Triple("Tasks done", before.done, latest.done),
                                    Triple("Active clients", before.clients, latest.clients),
                                    before.mail?.let { old -> latest.mail?.let { Triple("Emails", old, it) } },
                                )
                                group(rows, { it.first }) { (title, old, new), position -> GroupRow(title, Modifier.animateItem(), position, supporting = change(old, new), trailing = { Text("%,d".format(new)) }) }
                            }
                        }
                    }
                }
                val directory = model.directory.valueOrNull ?: return@LazyColumn
                val shown = directory.byPressure.filter { search.isBlank() || it.name.looselyContains(search.trim()) }
                if (shown.isNotEmpty()) {
                    header("Your clients")
                    group(shown, { it.slug }) { client, position ->
                        GroupRow(client.name, Modifier.animateItem(), position, supporting = "${client.created} in, ${client.done} done", trailing = { Text("${client.open} open") }) {
                            navigator.open(AtlasClientRoute(client.slug, client.name))
                        }
                    }
                    item("foot") { GroupNote("The last 4 weeks, falling behind first." + if (directory.limited) " Showing the first 200 clients." else "") }
                } else if (search.isNotBlank()) item("none") { EmptyState("Nothing found", "No client matches \u201C$search\u201D.", Modifier.fillParentMaxHeight(0.6f)) }
            }
        }
    }
}

@Composable
private fun Status(model: AtlasModel, modifier: Modifier) {
    val directory = model.directory.valueOrNull
    GroupRow(
        title(model),
        modifier.padding(top = 8.dp),
        supporting = when {
            model.failure != null -> model.failure?.message
            model.status == AtlasStatus.CONNECTING -> "Asking Foundry"
            model.status == AtlasStatus.CONNECTED -> "Ask about any client below."
            else -> "The Work Mac hasn\u2019t checked in. These figures are Foundry\u2019s own."
        },
        leading = { Dot(model) },
    )
}

@Composable
private fun Panel(modifier: Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxWidth().padding(horizontal = PageMargin).background(FoundryTheme.card, MaterialTheme.shapes.large).padding(vertical = 16.dp)) { content() }

private fun change(old: Int, new: Int) = if (old == new) "No change" else "%+,d".format(new - old)
private fun AtlasYear.Month.said(pattern: String) = date?.format(DateTimeFormatter.ofPattern(pattern, Locale.UK)).orEmpty()
private val AtlasYear.Month.name: String get() = said("MMMM")

/** Tasks in and out by month, or email received. Touch a month to read it. */
@Composable
private fun Activity(year: AtlasYear) {
    var isMail by rememberSaveable { mutableStateOf(false) }
    var touched by remember(isMail) { mutableStateOf<Int?>(null) }
    val showsMail = isMail && year.hasMail
    val months = if (showsMail) year.months.filter { it.mail != null } else year.recorded
    val month = touched?.let(months::getOrNull)
    val incoming = FoundryTheme.severity.warning
    val done = FoundryTheme.severity.success
    val mail = MaterialTheme.colorScheme.primary

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (year.hasMail) EitherButtons("Tasks", "Email", isMail) { isMail = it }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(headline(year, months, month, showsMail), style = MaterialTheme.typography.titleMediumEmphasized)
            Text(
                month?.date?.let(Dates::month) ?: if (showsMail) "The Work mailbox, by month" else year.comparison?.let { "In ${it.second.name}" } ?: "By month",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (months.isEmpty()) Text("Nothing recorded yet.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            val bars = if (showsMail) listOf(mail to months.map { it.mail ?: 0 }) else listOf(incoming to months.map { it.created }, done to months.map { it.done })
            Bars(bars, months.size, touched) { touched = it }
            Row(Modifier.padding(horizontal = 16.dp).clearAndSetSemantics {}) {
                months.forEachIndexed { index, each ->
                    // Every other one, once they'd run into each other.
                    val says = months.size <= 7 || (months.lastIndex - index) % 2 == 0
                    Text(if (says) each.said("MMM") else "", Modifier.weight(1f), softWrap = false, overflow = TextOverflow.Visible, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!showsMail) Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) { Key("In", incoming); Key("Done", done) }
        }
    }
}

private fun headline(year: AtlasYear, months: List<AtlasYear.Month>, month: AtlasYear.Month?, isMail: Boolean): String {
    if (isMail) return if (month != null) "%,d emails".format(month.mail ?: 0) else "%,d emails received".format(months.sumOf { it.mail ?: 0 })
    if (month != null) return "%,d in, %,d done".format(month.created, month.done)
    val latest = year.comparison?.second ?: return "Tasks in and done"
    val gap = latest.created - latest.done
    return if (gap == 0) "Keeping pace" else if (gap > 0) "%,d more in than done".format(gap) else "%,d more done than in".format(-gap)
}

@Composable
private fun Key(label: String, colour: Color) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(10.dp).background(colour, CircleShape))
    Text(label, style = MaterialTheme.typography.labelMedium)
}

/** Material has no chart. The months share the width equally; a finger picks the one it's over, and a second tap lets go. */
@Composable
private fun Bars(series: List<Pair<Color, List<Int>>>, count: Int, touched: Int?, onTouch: (Int?) -> Unit) {
    val haptics = LocalHapticFeedback.current
    fun pick(index: Int?) { if (index != touched) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onTouch(index) } }
    val current = rememberUpdatedState<(Float, Float, Boolean) -> Unit> { x, width, isTap ->
        val index = (x / width * count).toInt().coerceIn(0, count - 1)
        pick(index.takeUnless { isTap && it == touched })
    }
    Canvas(
        Modifier.fillMaxWidth().height(180.dp).padding(horizontal = 16.dp).clearAndSetSemantics {}
            .pointerInput(count) { detectTapGestures { current.value(it.x, size.width.toFloat(), true) } }
            .pointerInput(count) { detectHorizontalDragGestures { change, _ -> current.value(change.position.x, size.width.toFloat(), false) } },
    ) {
        val most = maxOf(1, series.maxOf { it.second.max() })
        val slot = size.width / count
        val gap = 2.dp.toPx()
        val bar = minOf(18.dp.toPx(), (slot * 0.76f - gap * (series.size - 1)) / series.size)
        val group = bar * series.size + gap * (series.size - 1)
        series.forEachIndexed { which, (colour, values) ->
            values.forEachIndexed { index, value ->
                val height = size.height * value / most
                drawRoundRect(
                    colour.copy(alpha = if (touched == null || touched == index) 1f else 0.3f),
                    Offset(slot * index + (slot - group) / 2 + which * (bar + gap), size.height - height), Size(bar, height), CornerRadius(minOf(4.dp.toPx(), bar / 2)),
                )
            }
        }
    }
}
