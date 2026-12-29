package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.ClientWiki.Metric
import uk.co.gitwork.foundry.core.model.WikiFiles
import uk.co.gitwork.foundry.core.model.WikiInvoices
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.rememberFileOpener

/** The month's figures as the source groups them, with the month still running first when there is one. */
@Composable
fun MetricsPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    val metrics = wiki.metrics
    val (hidden, shown) = metrics.metrics.partition { it.hidden == true }
    val running = metrics.monthToDate?.metrics.orEmpty().filter { it.hidden != true }
    val read = listOfNotNull(metrics.sourceLabel?.ifBlank { null }, metrics.capturedAt?.let { "read ${ago(it)}" }).joinToString(", ").replaceFirstChar(Char::uppercase)
    fun open(metric: Metric) = navigator.open(WikiPageRoute(model.slug, WikiSectionId.METRICS, metric.key))
    DetailPage("Metrics", navigator::back) { padding ->
        WikiList(
            padding, { model.load() },
            empty = when {
                metrics.metrics.isNotEmpty() -> null
                metrics.source == null -> "No figures yet" to "Nothing is connected to Metrics yet. Connect a source on the web."
                else -> "No figures yet" to "Figures appear here after the next read."
            },
        ) {
            if (running.isNotEmpty()) {
                header("${monthName(metrics.monthToDate?.period) ?: "This month"} so far", "running")
                cards(running, "running-figures") { metric, cell -> WikiCard(cell) { MetricWords(metric) } }
                metrics.monthToDate?.capturedAt?.let { at -> item("running-read") { GroupNote("As of ${Dates.dayAndTime(at)}") } }
            }
            shown.groupBy { it.group?.ifBlank { null } }.entries.forEachIndexed { index, (name, figures) ->
                header(name ?: if (index == 0) monthName(metrics.period) ?: "Figures" else "More", "group:$name")
                cards(figures, "figures:$name") { metric, cell -> MetricCard(metric, cell) { open(metric) } }
            }
            if (read.isNotEmpty()) item("read") { GroupNote(read) }
            if (hidden.isNotEmpty()) {
                header("Hidden from ${wiki.clientName}", "hidden")
                cards(hidden, "hidden-figures") { metric, cell -> MetricCard(metric, cell) { open(metric) } }
            }
        }
    }
}

@Composable
private fun Figure(text: String) = Text(text, style = MaterialTheme.typography.titleLargeEmphasized.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurface)

internal fun changeWords(change: Double): String =
    (if (change < 0) "\u2212" else "+") + NumberFormat.getPercentInstance(Locale.UK).apply { maximumFractionDigits = 1 }.format(abs(change))

/** What's counted, the figure, and how it moved. */
@Composable
internal fun MetricWords(metric: Metric, modifier: Modifier = Modifier) = Column(modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text(metric.label, color = quiet, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(metric.display, style = MaterialTheme.typography.titleLargeEmphasized.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
    metric.change?.let { change ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (change >= 0) Icons.AutoMirrored.Rounded.TrendingUp else Icons.AutoMirrored.Rounded.TrendingDown, null, Modifier.padding(end = 4.dp).size(16.dp), quiet)
            Text(changeWords(change), color = quiet, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The shape of its months, when there are two or more. */
@Composable
internal fun MetricLine(metric: Metric, modifier: Modifier) {
    val points = metric.history.orEmpty().filterNotNull()
    if (points.size >= 2) Line(points.mapIndexed { index, value -> index to value }, points.size, modifier, area = false)
}

@Composable
private fun MetricCard(metric: Metric, modifier: Modifier, onClick: () -> Unit) = WikiCard(modifier, onClick) {
    MetricWords(metric)
    Spacer(Modifier.weight(1f))
    MetricLine(metric, Modifier.padding(top = 16.dp).fillMaxWidth().height(48.dp))
}

/** One figure over the months the source has, then each month's value. */
@Composable
fun MetricPage(model: WikiModel, wiki: ClientWiki, key: String) {
    val metric = (wiki.metrics.metrics + wiki.metrics.monthToDate?.metrics.orEmpty()).firstOrNull { it.key == key } ?: return GonePage("Metrics")
    val months = wiki.metrics.historyPeriods.map { runCatching { YearMonth.parse(it) }.getOrNull() }
    val points = metric.history.orEmpty().take(months.size).mapIndexedNotNull { index, value -> if (value == null || months[index] == null) null else index to value }
    DetailPage(metric.label, LocalNavigator.current::back) { padding ->
        WikiList(padding, { model.load() }) {
            item("figure") {
                TextCard {
                    Text(metric.display, style = FoundryTheme.figure)
                    metric.change?.let { Text("${changeWords(it)} on the month before", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (points.size >= 2) {
                        Line(points, months.size, Modifier.padding(top = 24.dp).fillMaxWidth().height(160.dp), area = true)
                        Row(Modifier.padding(top = 8.dp).clearAndSetSemantics {}) {
                            months.forEachIndexed { index, month ->
                                // Every other one, once they'd run into each other.
                                val says = months.size <= 6 || (months.lastIndex - index) % 2 == 0
                                Text(
                                    if (says) month?.format(shortMonth).orEmpty() else "", Modifier.weight(1f), softWrap = false, textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (points.isNotEmpty()) {
                header("By month")
                group(points.reversed(), { it.first }) { (index, value), position ->
                    GroupRow(monthName(wiki.metrics.historyPeriods[index]).orEmpty(), position = position, trailing = { RowValue(metric.copy(value = value).display) })
                }
            }
        }
    }
}

private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.UK)

/** Material has no chart. Each point sits in the middle of its month's share of the width; [area] measures from nothing, a bare line only shows the shape. */
@Composable
private fun Line(points: List<Pair<Int, Double>>, count: Int, modifier: Modifier, area: Boolean) {
    val colour = MaterialTheme.colorScheme.primary
    Canvas(modifier.clearAndSetSemantics {}) {
        val values = points.map { it.second }
        val low = if (area) minOf(0.0, values.min()) else values.min()
        val range = (values.max() - low).takeIf { it > 0 } ?: 1.0
        val edge = 4.dp.toPx()
        val places = points.map { (index, value) ->
            Offset(size.width * (index + 0.5f) / count, size.height - edge - ((value - low) / range).toFloat() * (size.height - edge * 2))
        }
        val line = Path().apply { places.forEachIndexed { index, place -> if (index == 0) moveTo(place.x, place.y) else lineTo(place.x, place.y) } }
        if (area) {
            val under = Path().apply { addPath(line); lineTo(places.last().x, size.height); lineTo(places.first().x, size.height); close() }
            drawPath(under, colour.copy(alpha = 0.12f))
        }
        drawPath(line, colour, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (area) places.forEach { drawCircle(colour, 4.dp.toPx(), it) }
    }
}

/** The client's invoices, read from their folder in Drive. */
@Composable
fun InvoicesPage(model: WikiModel) {
    val opener = rememberFileOpener()
    val found = model.invoices ?: return GonePage("Invoices")
    DetailPage("Invoices", LocalNavigator.current::back) { padding ->
        WikiList(
            padding, { model.load() },
            empty = if (found.invoices.isEmpty()) "No invoices" to (found.message?.ifBlank { null } ?: if (model.isClient) "Your invoices appear here." else "Invoices saved to the client\u2019s invoices folder appear here.") else null,
        ) {
            cards(found.invoices, "invoices") { invoice, cell ->
                val path = WikiFiles.invoice(model.door, invoice.id)
                val number = invoice.number?.ifBlank { null }
                // A file named after its number needn't say it twice.
                val file = if (number == null) invoice.path else invoice.name.takeUnless { number in it }
                WikiCard(cell, { opener.open(path, invoice.name) }) {
                    CardHead(start = { Icon(Icons.AutoMirrored.Rounded.ReceiptLong, null, tint = MaterialTheme.colorScheme.primary) }) {
                        if (opener.busy == path) LoadingIndicator(Modifier.size(24.dp))
                    }
                    invoice.amount?.let { Figure(it.words) }
                    CardWords(number ?: invoice.name, listOfNotNull(invoice.date?.let(::utcDay), file).joinToString(" \u00B7 "), lines = 3)
                }
            }
            if (found.partial == true) item("partial") { GroupNote("Some of the folder couldn\u2019t be read, so this list may be short.") }
        }
    }
}

internal val WikiInvoices.Amount.words: String get() = runCatching {
    NumberFormat.getCurrencyInstance(Locale.UK).apply {
        currency = Currency.getInstance(this@words.currency)
        // Whole pounds need no pence.
        if (minor % 100 == 0L) maximumFractionDigits = 0
    }.format(value)
}.getOrElse { "%,.2f %s".format(value, currency) }
