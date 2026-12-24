package uk.co.gitwork.foundry.clients

import uk.co.gitwork.foundry.core.model.ClientDetail
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.core.text.looselyContains
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Currency

/** A day the server keeps as midnight UTC (a project's dates, a client's end), whatever zone the phone is in. */
internal fun Instant.serverDay(): LocalDate = atZone(ZoneOffset.UTC).toLocalDate()
internal fun Instant.localDay(): LocalDate = atZone(ZoneId.systemDefault()).toLocalDate()

/** Joined as the app joins short facts: "Retainer · Leeds". */
internal fun line(vararg parts: String?): String = parts.filter { !it.isNullOrBlank() }.joinToString(" \u00B7 ")

/** Pounds and pence only when there are any pence. */
internal fun money(amount: Double, currency: String, pence: Boolean = false): String =
    NumberFormat.getCurrencyInstance().apply {
        val _ = runCatching { this.currency = Currency.getInstance(currency) }
        val digits = if (pence && amount % 1 != 0.0) 2 else 0
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(amount)

private fun days(value: Double): String = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

/** The groups the list is split into: active first, then whatever else there is. */
internal enum class Stage(val label: String) { ACTIVE("Active"), LEAD("Leads"), PAUSED("Paused"), OTHER("Other") }

internal val ClientSummary.stage: Stage
    get() = when (status.uppercase()) {
        "ACTIVE" -> Stage.ACTIVE
        "LEAD" -> Stage.LEAD
        "PAUSED", "INACTIVE" -> Stage.PAUSED
        else -> Stage.OTHER
    }

/** What the client is when it isn't simply active, else how we work with them. */
internal val ClientSummary.standing: String?
    get() = when (status.uppercase()) {
        "LEAD" -> "Lead"
        "PAUSED", "INACTIVE" -> "Paused"
        "PENDING_REVIEW" -> "Waiting for review"
        "ARCHIVED" -> "Archived"
        else -> engagementLabel
    }

/** The one line under a client's name on their card. */
internal val ClientSummary.cardLine: String
    get() = if (stage != Stage.ACTIVE) standing ?: "Client"
    else line(engagementLabel, endDate?.let { "ends ${Dates.short(it.serverDay())}" }).ifEmpty { "Client" }.replaceFirstChar(Char::uppercase)

/** [share] is how much of it has gone, 0 to 1, for one that runs out. */
internal data class Figure(val label: String, val value: String, val share: Float? = null)

/**
 * Only the figures that are set. [showMoney] is the business's own switch for prices; the server has
 * already left them out for anyone who may not see them.
 */
internal fun ClientSummary.figures(showMoney: Boolean): List<Figure> = buildList {
    devCount?.takeIf { it > 0 }?.let { add(Figure(if (it == 1) "Developer" else "Developers", "$it")) }
    if (showMoney) {
        monthlyCost?.let { add(Figure("A month", money(it.amount, it.currency))) }
        retainerDays?.takeIf { it > 0 }?.let { add(Figure("Retainer days", "${days(retainerDaysUsed ?: 0.0)} of ${days(it)}", ((retainerDaysUsed ?: 0.0) / it).coerceIn(0.0, 1.0).toFloat())) }
    }
    pulseHealthScore?.let { add(Figure("Pulse", "$it")) }
    launchpad?.takeIf { it.needed > 0 }?.let { add(Figure("Launchpad", "${it.percent}%")) }
}.let { all ->
    // On its own, how many developers there are is what the faces already say.
    if (all.size == 1 && (devCount ?: 0) > 0) emptyList() else all
}

/** Someone on a client's team, from their placement (a developer) or from the client's people. */
internal data class TeamMember(
    val id: String,
    val name: String,
    val avatar: String?,
    /** Their Staff record; only someone placed on the client has one here. */
    val developerId: String? = null,
    val role: String? = null,
    val stack: List<String> = emptyList(),
    val project: String? = null,
    val since: Instant? = null,
    val ends: Instant? = null,
    val allocation: Int? = null,
    val notes: String? = null,
    val offBench: Boolean = false,
) {
    val firstName: String get() = name.substringBefore(' ')

    /** Whether a row that names people as text ("Priya", "Priya Nair") means this person. */
    fun isNamed(names: List<String>) = names.any { it.equals(name, ignoreCase = true) || it.equals(firstName, ignoreCase = true) }

    companion object {
        /** People on the work first; Off Bench last. */
        fun all(placements: List<ClientDetail.Placement>, people: List<ClientSummary.Person>): List<TeamMember> {
            val placed = placements.map(::of)
            val named = placed.map { it.name.lowercase() }.toSet()
            return (placed + people.filter { it.name.lowercase() !in named }.map { TeamMember(it.id, it.name, it.avatarUrl) }).sortedBy { it.offBench }
        }

        private fun of(p: ClientDetail.Placement) = TeamMember(
            id = p.id, name = p.candidateName, avatar = p.candidateAvatarUrl, developerId = p.candidateId,
            role = p.candidateJobTitle ?: p.candidateStack.firstOrNull(), stack = p.candidateStack,
            project = p.projectName.ifEmpty { null }, since = p.startDate, ends = p.endDate,
            allocation = p.allocationPercent, notes = p.notes?.takeIf { it.isNotBlank() }, offBench = p.offBench == true,
        )
    }
}

/** "for a year and 2 months" */
internal fun tenure(since: LocalDate, today: LocalDate = LocalDate.now()): String {
    val months = ChronoUnit.MONTHS.between(since, today).toInt()
    if (months < 1) return "this month"
    val years = months / 12
    val rest = months % 12
    val restText = if (rest == 1) "a month" else "$rest months"
    if (years == 0) return "for $restText"
    val yearText = if (years == 1) "a year" else "$years years"
    return if (rest == 0) "for $yearText" else "for $yearText and $restText"
}

internal fun matches(words: String, vararg texts: String?) = words.isBlank() || texts.any { it?.looselyContains(words.trim()) == true }
