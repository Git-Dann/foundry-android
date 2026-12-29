package uk.co.gitwork.foundry.functions

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.BackstageAbsence
import uk.co.gitwork.foundry.core.model.BackstageApi
import uk.co.gitwork.foundry.core.model.ClientMatch
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.ClientsApi
import uk.co.gitwork.foundry.core.model.ExpenseCategory
import uk.co.gitwork.foundry.core.model.ExpenseDraft
import uk.co.gitwork.foundry.core.model.LeaveDraft
import uk.co.gitwork.foundry.core.model.LeaveType
import uk.co.gitwork.foundry.core.model.MonitorBoard
import uk.co.gitwork.foundry.core.model.MonitorsApi
import uk.co.gitwork.foundry.core.model.NeedsYouApi
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.core.model.SearchApi
import uk.co.gitwork.foundry.core.model.SearchHit
import uk.co.gitwork.foundry.core.model.SearchResults
import uk.co.gitwork.foundry.core.model.TaskDraft
import uk.co.gitwork.foundry.core.model.TaskPatch
import uk.co.gitwork.foundry.core.model.TaskPriority
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.TasksApi
import uk.co.gitwork.foundry.core.model.cachedMe
import uk.co.gitwork.foundry.core.model.me
import java.time.LocalDate
import java.util.Currency
import java.util.Locale

/**
 * What an assistant can do in Foundry for the person signed in, with everything it's given checked:
 * a model wrote it. Foundry still decides what they may do. A person's own to-dos aren't here, and
 * mustn't be: they never reach an AI.
 */
class FoundryTools(private val api: ApiClient) {
    /** Said back to the assistant, in words it can pass on. [isMissing] when something wasn't found, rather than wrong. */
    class Unclear(override val message: String, val isMissing: Boolean = false) : Exception(message)

    suspend fun clients(named: String?): List<ClientSummary> {
        val all = api.send(ClientsApi.list()).clients
        if (named.isNullOrBlank()) return all.take(MOST)
        return when (val match = ClientMatch.find(named, all)) {
            is ClientMatch.One -> listOf(match.client)
            is ClientMatch.Several -> match.clients.take(MOST)
            is ClientMatch.None -> match.near
        }
    }

    suspend fun client(said: String): ClientSummary {
        val all = api.send(ClientsApi.list()).clients
        if (all.isEmpty()) throw Unclear("You\u2019re not on any clients in Foundry, so there\u2019s nowhere to put it.", isMissing = true)
        val names = { some: List<ClientSummary> -> some.take(10).joinToString { it.name } }
        if (said.isBlank()) throw Unclear("A task in Foundry belongs to a client, and none was named. Which client is it for? For example: ${names(all)}.")
        return when (val match = ClientMatch.find(said, all)) {
            is ClientMatch.One -> match.client
            is ClientMatch.Several -> throw Unclear("More than one client matches \u201C$said\u201D: ${names(match.clients)}. Which one is it?")
            is ClientMatch.None -> throw Unclear("There\u2019s no client called \u201C$said\u201D. ${if (match.near.isEmpty()) "The clients are" else "Did you mean one of these"}: ${names(match.near.ifEmpty { all })}${if (match.near.isEmpty()) "." else "?"}", isMissing = true)
        }
    }

    suspend fun createTask(title: String, client: String, details: String?, due: LocalDate?, priority: String?, assignToMe: Boolean): ClientTask {
        if (title.isBlank()) throw Unclear("What\u2019s the task? It needs a title.")
        if (title.length > 200) throw Unclear("The title is too long. Keep it under 200 characters and put the rest in the details.")
        val level = priority?.takeIf { it.isNotBlank() }?.let { said ->
            TaskPriority.entries.firstOrNull { it.name.equals(said.trim(), ignoreCase = true) } ?: throw Unclear("The priority can be high, medium or low.")
        }
        val place = client(client)
        val me = if (assignToMe) listOf((api.cachedMe() ?: api.me()).id) else null
        return api.send(TasksApi.create(TaskDraft(place.id, title.trim(), details?.trim()?.ifEmpty { null }, priority = level, assigneeIds = me, dueDate = due?.toString())))
    }

    /** One client's tasks, the person's own when no client is named, or a search across everything they can see. */
    suspend fun tasks(client: String?, words: String?, status: String?): List<ClientTask> {
        val wanted = status?.takeIf { it.isNotBlank() }?.let(::status)
        val search = words?.let(SearchResults::normalise)
        val found = when {
            !client.isNullOrBlank() -> api.send(TasksApi.tasks(clientId = client(client).id)).filter { search == null || it.title.contains(search, ignoreCase = true) }
            search != null -> coroutineScope {
                val hits = api.send(SearchApi.search(search)).visible(SearchHit.Group.TASKS).mapNotNull { it.taskId }
                hits.map { id -> async { try { api.send(TasksApi.task(id)).task } catch (_: ApiError.NotFound) { null } } }.awaitAll().filterNotNull()
            }
            else -> api.send(TasksApi.tasks(assigneeId = "me"))
        }
        // Finished work only when it's asked for, or searched for by name.
        return found.filter { if (wanted != null) it.status == wanted else search != null || it.status != TaskStatus.DONE }.take(MOST)
    }

    suspend fun comment(taskId: String, words: String): ClientTask {
        if (words.isBlank()) throw Unclear("What should the comment say?")
        val task = task(taskId)
        api.send(TasksApi.comment(task.id, words.trim().take(5_000)))
        return task
    }

    suspend fun setStatus(taskId: String, status: String): ClientTask {
        val wanted = status(status)
        return api.send(TasksApi.update(task(taskId).id, TaskPatch(status = wanted)))
    }

    /** A model makes ids up, so it's looked up before anything is changed. */
    private suspend fun task(id: String): ClientTask {
        val plain = id.trim()
        // It becomes part of an address, so nothing but an id gets that far.
        if (plain.isEmpty() || !plain.all { it.isLetterOrDigit() || it == '-' || it == '_' }) throw Unclear("Which task? Its ID comes from finding or creating it.")
        return try { api.send(TasksApi.task(plain)).task } catch (_: ApiError.NotFound) { throw Unclear("There\u2019s no task with that ID.", isMissing = true) }
    }

    private fun status(said: String): TaskStatus {
        val plain = said.lowercase().filter { it.isLetter() }
        return TaskStatus.entries.firstOrNull { plain == it.name.lowercase().filter(Char::isLetter) || plain == it.label.lowercase().filter(Char::isLetter) }
            ?: when (plain) {
                "inprogress", "started", "ongoing" -> TaskStatus.DOING
                "review", "readyforreview" -> TaskStatus.IN_REVIEW
                "complete", "completed", "finished", "closed" -> TaskStatus.DONE
                "notstarted", "open" -> TaskStatus.TODO
                else -> throw Unclear("The status can be ${TaskStatus.entries.joinToString { it.label }}.")
            }
    }

    /** Commitments and Slack are read from the person's own messages, so an assistant isn't given them. */
    suspend fun needsMe(): List<NeedsYouItem> = api.send(NeedsYouApi.inbox()).open.filter { it.source != "commitments" && it.source != "slack" }.take(MOST)

    suspend fun whoIsOff(): List<BackstageAbsence> = api.send(BackstageApi.todayAbsences())

    suspend fun requestLeave(from: LocalDate, to: LocalDate?, type: String?, reason: String?, today: LocalDate = LocalDate.now()) = run {
        val end = to ?: from
        if (end < from) throw Unclear("The last day is before the first.")
        if (from < today.minusMonths(3) || end > today.plusYears(2)) throw Unclear("Those dates look wrong: $from to $end. Which days is it?")
        val kind = when (type?.lowercase()?.filter { it.isLetter() }.orEmpty()) {
            "", "annual", "annualleave", "holiday", "vacation" -> LeaveType.ANNUAL
            "sick", "sickleave", "ill", "illness" -> LeaveType.SICK
            "unpaid", "unpaidleave" -> LeaveType.UNPAID
            "other" -> LeaveType.OTHER
            else -> throw Unclear("The kind of leave can be annual, sick, unpaid or other.")
        }
        api.send(BackstageApi.requestLeave(LeaveDraft(kind, from, end, halfDayStart = false, halfDayEnd = false, reason?.trim()?.ifEmpty { null }, kind.countsByDefault)))
    }

    suspend fun logExpense(amount: Double, currency: String?, category: String?, vendor: String?, on: LocalDate?, notes: String?, today: LocalDate = LocalDate.now()) = run {
        if (!amount.isFinite() || amount <= 0 || amount > 100_000) throw Unclear("How much was it? The amount has to be more than nothing.")
        val day = on ?: today
        if (day > today) throw Unclear("An expense can\u2019t be dated in the future.")
        val kind = category?.takeIf { it.isNotBlank() }?.let { said ->
            ExpenseCategory.entries.firstOrNull { it.name.equals(said.trim(), ignoreCase = true) }
                ?: throw Unclear("The category can be ${ExpenseCategory.entries.joinToString { it.label.lowercase() }}.")
        } ?: ExpenseCategory.OTHER
        api.send(BackstageApi.addExpense(ExpenseDraft(amount, money(currency), kind, vendor?.trim()?.ifEmpty { null }, day, notes?.trim()?.ifEmpty { null })))
    }

    private fun money(said: String?): String {
        val plain = said?.trim()?.uppercase(Locale.ROOT).orEmpty()
        val code = when (plain) {
            "", "\u00A3", "POUND", "POUNDS" -> "GBP"
            "$", "DOLLAR", "DOLLARS" -> "USD"
            "\u20AC", "EURO", "EUROS" -> "EUR"
            else -> plain
        }
        return if (Currency.getAvailableCurrencies().any { it.currencyCode == code }) code else throw Unclear("\u201C$said\u201D isn\u2019t a currency code. Use one like GBP, EUR or USD.")
    }

    suspend fun monitors(): MonitorBoard = api.send(MonitorsApi.board())

    /** Where the web, and this app, open a task. */
    fun link(task: ClientTask): String = api.absoluteUrl("/app/portal/${task.client.slug}/tasks?task=${task.id}").orEmpty()
    fun link(path: String): String = api.absoluteUrl(path).orEmpty()

    companion object {
        /** Enough to choose from, and no more of the business than was asked about. */
        const val MOST = 20
    }
}
