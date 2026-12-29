package uk.co.gitwork.foundry.wiki

import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiInvoices
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.model.WikiUpdates
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.core.text.Markdown
import uk.co.gitwork.foundry.core.text.folded
import uk.co.gitwork.foundry.core.text.looselyContains
import uk.co.gitwork.foundry.core.text.plain
import kotlin.math.abs
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

// The wiki's words and rules, apart from anything drawn, so they can be tested.

/** The sections the app draws itself. The rest open on the web, already signed in. */
val WikiSectionId.isNative: Boolean get() = when (this) {
    WikiSectionId.PAGES, WikiSectionId.DOCS, WikiSectionId.CHANGELOG, WikiSectionId.INTAKE, WikiSectionId.PLATFORMS, WikiSectionId.MONITORS,
    WikiSectionId.TEAM, WikiSectionId.DOCUMENTS, WikiSectionId.METRICS, WikiSectionId.MEETINGS, WikiSectionId.INVOICES, WikiSectionId.DELIVERY,
    WikiSectionId.UPDATES, WikiSectionId.COURSE_REQUESTS, WikiSectionId.LAUNCHPAD, WikiSectionId.BOARD -> true
    else -> false
}

/** The `?section=` the web opens on. The Docs row opens its first page. */
fun WikiSectionId.webId(wiki: ClientWiki): String = if (this == WikiSectionId.DOCS) wiki.visibleDocPages.firstOrNull()?.section ?: "ia" else id

/** Invoices only once the server has let this person read them. The Timeline is part of the Plan when both are on (§205). */
fun ClientWiki.shownSections(invoices: WikiInvoices?): List<WikiSectionId> = sections.let {
    // The client's own copy never lists Invoices: having some is how it's known.
    // A link to one section stays that section.
    if (invoices != null && visibleSections.orEmpty().size > 1 && WikiSectionId.INVOICES !in it) (it + WikiSectionId.INVOICES).sorted() else it
}.filter {
    when (it) {
        WikiSectionId.INVOICES -> invoices != null
        WikiSectionId.TIMELINE -> !isOn(WikiSectionId.BOARD)
        else -> true
    }
}

/** The one thing a section's card says about it: a [figure], and what it counts or what's newest. [spoken] is the figure read aloud, where [words] don't say what it counts. */
data class SectionState(val figure: String? = null, val words: String? = null, val spoken: String? = figure)

fun ClientWiki.stateOf(section: WikiSectionId, invoices: WikiInvoices?): SectionState {
    val none = SectionState()
    fun count(value: Int, words: String) = if (value > 0) SectionState("%,d".format(value), words) else none
    /** Where the title already says what's counted ("Pages 3"), the line under it names what's there. */
    fun naming(value: Int, one: String, line: String?) = if (value > 0) SectionState("%,d".format(value), line, "%,d".format(value) + " " + if (value == 1) one else "${one}s") else none
    return when (section) {
        WikiSectionId.INTAKE -> {
            val waiting = blockers.count { !it.isAnswered }
            if (waiting > 0) count(waiting, if (visibleSections != null) "waiting on you" else "waiting on the client") else count(requests.count { it.isOpen }, "open")
        }
        WikiSectionId.MONITORS -> monitors.monitors.size.let { count(it, if (it == 1) "monitor" else "monitors") }
        WikiSectionId.LAUNCHPAD -> launchpad?.progress?.let { count(it.total - it.settled, "still needed") } ?: none
        WikiSectionId.CHANGELOG -> changelog.maxByOrNull { it.date ?: Instant.MIN }?.let { SectionState(it.version, it.date?.let(Dates::ago)) } ?: none
        WikiSectionId.PAGES -> naming(textPages.pages.size, "page", textPages.pages.maxByOrNull { it.updatedAt ?: Instant.MIN }?.title)
        WikiSectionId.DOCS -> naming(visibleDocPages.size, "document", visibleDocPages.take(3).joinToString(", ") { it.displayTitle })
        WikiSectionId.DOCUMENTS -> documents.documents.size.let { count(it, if (it == 1) "file or link" else "files and links") }
        WikiSectionId.PLATFORMS -> naming(platforms.platforms.size, "platform", platforms.platforms.take(3).joinToString(", ") { it.name })
        WikiSectionId.TEAM -> (team.size + productTeam.size).let { count(it, if (it == 1) "person" else "people") }
        WikiSectionId.MEETINGS -> naming(meetings.meetings.size, "meeting", meetings.meetings.firstOrNull()?.startedAt?.let { "Latest ${day(it)}" })
        WikiSectionId.METRICS -> SectionState(words = monthName(metrics.period))
        WikiSectionId.INVOICES -> naming(invoices?.invoices?.size ?: 0, "invoice", invoices?.invoices?.mapNotNull { it.date }?.maxOrNull()?.let { "Latest ${utcDay(it)}" })
        WikiSectionId.UPDATES -> SectionState(words = updatesSummary?.latest?.weekStart?.let { "Week of ${utcDay(it)}" })
        WikiSectionId.COURSE_REQUESTS -> count(courseRequestCounts?.new ?: 0, "new")
        else -> none
    }
}

// Dates. A whole day from the server is midnight UTC, so it is read in UTC whatever the phone's zone.

fun localDate(at: Instant): LocalDate = at.atZone(ZoneId.systemDefault()).toLocalDate()
fun day(at: Instant): String = Dates.short(localDate(at))
/** "Tue 3" */
fun weekday(at: Instant): String = localDate(at).format(DateTimeFormatter.ofPattern("EEE d", Locale.UK))
fun utcDate(at: Instant): LocalDate = at.atZone(ZoneOffset.UTC).toLocalDate()
fun utcDay(at: Instant): String = Dates.short(utcDate(at))

/** "in 5 days", "today", "3 weeks ago": how far off a whole day is. */
fun away(at: Instant, today: LocalDate = LocalDate.now(ZoneOffset.UTC)): String {
    val days = ChronoUnit.DAYS.between(today, utcDate(at))
    val far = abs(days)
    val (count, unit) = if (far < 14) far to "day" else if (far < 60) far / 7 to "week" else far / 30 to "month"
    val words = "$count $unit${if (count == 1L) "" else "s"}"
    return if (days == 0L) "today" else if (days == 1L) "tomorrow" else if (days == -1L) "yesterday" else if (days > 0) "in $words" else "$words ago"
}

/** "3 hr ago", for the middle of a sentence. */
fun ago(at: Instant): String = Dates.ago(at).replaceFirstChar(Char::lowercase)

/** "December" from "2026-12", with the year when it isn't this one. */
fun monthName(period: String?, today: LocalDate = LocalDate.now()): String? {
    val month = period?.let { runCatching { YearMonth.parse(it) }.getOrNull() } ?: return null
    val name = month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.UK)
    return if (month.year == today.year) name else "$name ${month.year}"
}

/** "3 days late", "Due today" or "Due 12 Jan", counted in whole days. */
fun dueWords(due: Instant, today: LocalDate = LocalDate.now(ZoneOffset.UTC)): Pair<String, Boolean> {
    val late = ChronoUnit.DAYS.between(utcDate(due), today)
    return when {
        late == 1L -> "1 day late" to true
        late > 1 -> "$late days late" to true
        late == 0L -> "Due today" to false
        else -> "Due ${Dates.short(utcDate(due), today)}" to false
    }
}

// Links

/** A link as a web address, with https added to a bare domain; null unless it's http or https. */
fun webAddress(text: String?): String? {
    val trimmed = text?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val address = if ("://" in trimmed) trimmed else "https://$trimmed"
    val parsed = runCatching { URI(address) }.getOrNull() ?: return null
    return address.takeIf { parsed.scheme?.lowercase() in setOf("http", "https") && !parsed.host.isNullOrEmpty() }
}

/** "app.example.com" from an address, else the text as it is. */
fun hostOf(link: String): String = webAddress(link)?.let { URI(it).host.removePrefix("www.") } ?: link

// Requests

val ClientWiki.Request.stageTitle: String get() = when (val stage = stage?.uppercase()) {
    null, "NEW" -> "New"
    else -> stage.replace('_', ' ').lowercase().replaceFirstChar(Char::uppercase)
}

val ClientWiki.Request.typeTitle: String? get() = type?.lowercase()?.replaceFirstChar(Char::uppercase)

// Updates

/** A week to show, or a run of quiet ones folded into a line. */
sealed interface UpdatesRow {
    data class Week(val start: String, val week: WikiUpdates.Week?, val update: WikiUpdates.Published?) : UpdatesRow
    data class Quiet(val starts: List<String>) : UpdatesRow
}

/** The weeks and the updates sent, merged and newest first. Two quiet weeks or more in a row fold; the newest never does. */
fun WikiUpdates.rows(): List<UpdatesRow> {
    val sent = published.asReversed().associateBy { it.weekStart }
    val merged = (weeks.map { UpdatesRow.Week(it.start, it, sent[it.start]) } +
        sent.values.filter { update -> weeks.none { it.start == update.weekStart } }.map { UpdatesRow.Week(it.weekStart, null, it) })
        .sortedByDescending { it.start }
    val rows = mutableListOf<UpdatesRow>()
    val quiet = mutableListOf<UpdatesRow.Week>()
    fun flush() {
        if (quiet.size > 1) rows += UpdatesRow.Quiet(quiet.map { it.start }) else rows += quiet
        quiet.clear()
    }
    merged.forEachIndexed { index, row ->
        if (index > 0 && row.update == null && row.week?.items.isNullOrEmpty()) quiet += row
        else { flush(); rows += row }
    }
    flush()
    return rows
}

// Search

data class WikiHit(val group: String, val title: String, val snippet: String?, val section: WikiSectionId, val item: String? = null)

/** Sections by name, and everything in them by its title and words. */
fun ClientWiki.search(words: String, shown: List<WikiSectionId>): List<WikiHit> = buildList {
    fun look(group: String, title: String, body: String?, section: WikiSectionId, item: String?) {
        snippet(words, title, body.orEmpty())?.let { add(WikiHit(group, title.ifBlank { "Untitled" }, it.ifEmpty { null }, section, item)) }
    }
    shown.filter { it.isNative && it.title.looselyContains(words) }.forEach { add(WikiHit("Sections", it.title, null, it)) }
    textPages.pages.forEach { look("Pages", it.title, it.content, WikiSectionId.PAGES, it.id) }
    visibleDocPages.forEach { look("Docs", it.displayTitle, it.markdown ?: it.apiDocs?.description, WikiSectionId.DOCS, it.id) }
    requests.forEach { look("Requests", it.title, it.description, WikiSectionId.INTAKE, it.id) }
    documents.documents.forEach { if (WikiSectionId.DOCUMENTS in shown) look("Files and links", it.title, listOfNotNull(it.fileName, it.host).joinToString(" "), WikiSectionId.DOCUMENTS, null) }
    platforms.platforms.forEach { if (WikiSectionId.PLATFORMS in shown) look("Platforms", it.name, it.platformType, WikiSectionId.PLATFORMS, null) }
    meetings.meetings.forEach { if (WikiSectionId.MEETINGS in shown) look("Meetings", it.title, it.summary, WikiSectionId.MEETINGS, null) }
    (team + productTeam).forEach { if (WikiSectionId.TEAM in shown) look("Team", it.name, it.bio, WikiSectionId.TEAM, null) }
    changelog.forEach { look("Changelog", it.title, listOfNotNull(it.version, it.body).joinToString(" "), WikiSectionId.CHANGELOG, it.id) }
}

/** The words around the match, the first line when only the title matched, or null when neither does. */
fun snippet(words: String, title: String, body: String): String? {
    val text = Markdown.plain(body).lines().joinToString(" ") { it.trim().removePrefix("- ") }.replace(Regex(" {2,}"), " ").trim()
    val at = find(words, text) ?: return if (title.looselyContains(words)) text.take(120) else null
    val from = (at.first - 40).coerceAtLeast(0)
    val to = (at.last + 81).coerceAtMost(text.length)
    return (if (from > 0) "\u2026" else "") + text.substring(from, to).trim() + (if (to < text.length) "\u2026" else "")
}

private fun find(words: String, text: String): IntRange? {
    val exact = text.indexOf(words, ignoreCase = true)
    if (exact >= 0) return exact until exact + words.length
    if (!text.looselyContains(words)) return null
    // Taking the accents off can shorten the text, so each letter remembers where it came from.
    val letters = text.flatMapIndexed { index, letter -> letter.toString().folded().map { it to index } }
    val start = letters.map { it.first }.joinToString("").indexOf(words.folded())
    return if (start < 0) null else letters[start].second..letters[start + words.folded().length - 1].second
}
