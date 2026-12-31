package uk.co.gitwork.foundry.functions

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionDeniedException
import androidx.appfunctions.AppFunctionElementNotFoundException
import androidx.appfunctions.AppFunctionException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionManager
import androidx.appfunctions.AppFunctionPermissionRequiredException
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionStringValueConstraint
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionServiceEntryPoint
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.BackstageAbsence
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.shell.AppRequest
import java.time.LocalDate

// Everything Android's AppFunctions need is in this file: the app builds and works the same without it.
// The words here are read by an assistant to choose what to call, so they describe and never instruct.

/** A client of the business. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class FoundryClient(
    /** The client's name, as Foundry has it. */
    val name: String,
    /** The client's page in Foundry. */
    val link: Uri,
)

/** A task on a client's board. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class FoundryTask(
    /** The ID of the task. */
    val id: String,
    /** The title of the task. */
    val title: String,
    /** The name of the client the task is for. */
    val client: String,
    /** Where the task has got to: Backlog, To do, Doing, In review or Done. */
    val status: String,
    /** The day the task is due, when it has one. */
    val dueDate: LocalDate?,
    /** The names of the people the task is given to. */
    val assignees: List<String>,
    /** The task in Foundry. */
    val link: Uri,
)

/** Something waiting on the user in Foundry. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class WaitingItem(
    /** What it is. */
    val title: String,
    /** A line more about it. */
    val detail: String,
    /** The client it's about, when there is one. */
    val client: String?,
    /** Whether it needs dealing with straight away. */
    val isUrgent: Boolean,
    /** Where to deal with it in Foundry. */
    val link: Uri,
)

/** A colleague who is away today, or working from home. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class ColleagueAway(
    /** The colleague's name. */
    val name: String,
    /** Away, or Working from home. */
    val status: String,
    /** The last day of it. */
    val until: LocalDate,
)

/** A request for leave, waiting for someone to approve it. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class LeaveRequested(
    /** The first day. */
    val firstDay: LocalDate,
    /** The last day. */
    val lastDay: LocalDate,
    /** The working days it uses, without weekends and bank holidays. */
    val workingDays: Double,
    /** The kind of leave. */
    val type: String,
)

/** An expense, waiting for someone to review it. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class ExpenseLogged(
    /** How much it was. */
    val amount: Double,
    /** The currency's three-letter code. */
    val currency: String,
    /** The category it's under. */
    val category: String,
    /** The day it was paid. */
    val date: LocalDate,
)

/** Whether clients' websites and services are working. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class ServicesStatus(
    /** One line about all of them. */
    val summary: String,
    /** The outages open now. */
    val outages: List<ServiceOutage>,
    /** The page with all of them. */
    val link: Uri,
)

/** A service that isn't working. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class ServiceOutage(
    /** The service. */
    val service: String,
    /** The client it belongs to. */
    val client: String,
    /** What's wrong. */
    val problem: String,
    /** Whether somebody has said they're on it. */
    val isAcknowledged: Boolean,
)

/** Everything's off until someone from the team signs in, and then only what their role has ([AssistantFunctions]). */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(serviceName = "FoundryFunctionService", appFunctionXmlFileName = "foundry_functions")
abstract class BaseFoundryFunctionService : AppFunctionService() {
    /**
     * Creates a task in Foundry for one of the user's clients.
     *
     * @param title What needs doing, such as "Fix the checkout button".
     * @param client The name of the client the task is for. Every task belongs to a client.
     * @param details Anything more to know about the task.
     * @param dueDate The day it's due.
     * @param priority How urgent it is.
     * @param assignToMe Whether to give the task to the user. Otherwise nobody has it yet.
     * @return The created task, with a link to it.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun createTask(
        title: String,
        client: String,
        details: String? = null,
        dueDate: LocalDate? = null,
        @AppFunctionStringValueConstraint(enumValues = ["high", "medium", "low"]) priority: String? = null,
        assignToMe: Boolean = false,
    ): FoundryTask = answer { createTask(title, client, details, dueDate, priority, assignToMe).shown(this) }

    /**
     * Finds tasks in Foundry. With a client, that client's tasks; with neither a client nor words, the user's own.
     * Finished tasks are left out unless they're asked for by status or by words.
     *
     * @param client The name of a client.
     * @param searchWords Words in the task.
     * @param status Where the task has got to.
     * @return Up to 20 tasks.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun findTasks(
        client: String? = null,
        searchWords: String? = null,
        @AppFunctionStringValueConstraint(enumValues = ["Backlog", "To do", "Doing", "In review", "Done"]) status: String? = null,
    ): List<FoundryTask> = answer { tasks(client, searchWords, status).map { it.shown(this) } }

    /**
     * Finds the user's clients in Foundry by name, or lists them.
     *
     * @param name All or part of a client's name.
     * @return Up to 20 clients.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun findClients(name: String? = null): List<FoundryClient> =
        answer { clients(name).map { FoundryClient(it.name, link("/app/portal/${it.slug}").toUri()) } }

    /**
     * Adds a comment to a task in Foundry. The team can read it, and the client can't.
     *
     * @param taskId The ID of the task.
     * @param comment What the comment says.
     * @return The task it was added to.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun commentOnTask(taskId: String, comment: String): FoundryTask = answer { comment(taskId, comment).shown(this) }

    /**
     * Moves a task in Foundry to another status, such as marking it done.
     *
     * @param taskId The ID of the task.
     * @param status The status to move it to.
     * @return The task as it is now.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun changeTaskStatus(
        taskId: String,
        @AppFunctionStringValueConstraint(enumValues = ["Backlog", "To do", "Doing", "In review", "Done"]) status: String,
    ): FoundryTask = answer { setStatus(taskId, status).shown(this) }

    /**
     * Lists what's waiting on the user in Foundry: client requests, outages, late work and approvals.
     *
     * @return The items, most urgent first.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun listWhatNeedsMe(): List<WaitingItem> = answer {
        needsMe().map { WaitingItem(it.title, it.detail, it.clientName, it.severity.ordinal == 0, link(it.href).toUri()) }
    }

    /**
     * Lists the user's colleagues who are off or working from home today.
     *
     * @return The colleagues. Empty when everyone is in.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun listWhoIsOffToday(): List<ColleagueAway> = answer {
        // Why somebody is away is theirs: being ill isn't passed to an assistant.
        whoIsOff().map { ColleagueAway(it.userName, if (it.what == BackstageAbsence.Kind.WFH) "Working from home" else "Away", it.end) }
    }

    /**
     * Requests leave from work for the user. Someone else approves it.
     *
     * @param firstDay The first day of the leave.
     * @param lastDay The last day of the leave. The same as the first day when it's left out.
     * @param type The kind of leave. Annual when it's left out.
     * @param reason A note for whoever approves it.
     * @return The request.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun requestLeave(
        firstDay: LocalDate,
        lastDay: LocalDate? = null,
        @AppFunctionStringValueConstraint(enumValues = ["annual", "sick", "unpaid", "other"]) type: String? = null,
        reason: String? = null,
    ): LeaveRequested = answer { requestLeave(firstDay, lastDay, type, reason).let { LeaveRequested(it.startDate, it.endDate, it.workingDays, it.type.label) } }

    /**
     * Logs an expense the user has paid for work. Someone else reviews it, and a receipt can be added in Foundry.
     *
     * @param amount How much it was, such as 24.50.
     * @param currency The currency's three-letter code. GBP when it's left out.
     * @param category What it was for. Other when it's left out.
     * @param vendor Who was paid.
     * @param date The day it was paid. Today when it's left out.
     * @param notes Anything more about it.
     * @return The expense.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun logExpense(
        amount: Double,
        currency: String? = null,
        @AppFunctionStringValueConstraint(enumValues = ["travel", "equipment", "software", "meals", "accommodation", "other"]) category: String? = null,
        vendor: String? = null,
        date: LocalDate? = null,
        notes: String? = null,
    ): ExpenseLogged = answer { logExpense(amount, currency, category, vendor, date, notes).let { ExpenseLogged(it.amount, it.currency, it.category.label, it.occurredOn) } }

    /**
     * Checks whether clients' websites and services are up, and lists the outages open now.
     *
     * @return A summary and the outages.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun checkServices(): ServicesStatus = answer {
        val board = monitors()
        ServicesStatus(board.headline.text, board.incidents.take(FoundryTools.MOST).map { ServiceOutage(it.monitorName, it.clientName, it.title, it.acknowledgedAt != null) }, link("/app/monitors").toUri())
    }

    /**
     * Records a meeting or a voice note in Foundry, which writes it up afterwards.
     *
     * @return Foundry's recording screen, to open. Recording starts as it opens, and the user stops it there.
     */
    @AppFunctionDeclaration(isEnabled = false, isDescribedByKDoc = true)
    suspend fun startRecording(): PendingIntent = answer {
        // Android lets an app use the microphone only while it's on the screen, so this opens it there.
        PendingIntent.getActivity(this@BaseFoundryFunctionService, 0, AppRequest.record(this@BaseFoundryFunctionService), PendingIntent.FLAG_IMMUTABLE)
    }

    /** Off the main thread, for someone signed in on an unlocked phone, with failures the assistant can explain. */
    private suspend fun <T> answer(work: suspend FoundryTools.() -> T): T = withContext(Dispatchers.IO) {
        if (foundry.api.credentials.current() == null) throw AppFunctionPermissionRequiredException("Nobody is signed in to Foundry on this phone. Open Foundry and sign in first.")
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked) throw AppFunctionDeniedException("The phone is locked. Unlock it first.")
        try { FoundryTools(foundry.api).work() } catch (error: Exception) { throw error.forAssistant() }
    }
}

private fun ClientTask.shown(tools: FoundryTools) = FoundryTask(
    id, title, client.name, status.label, dueDate?.take(10)?.let { try { LocalDate.parse(it) } catch (_: Exception) { null } },
    assignees.map { it.name }, tools.link(this).toUri(),
)

private fun Exception.forAssistant(): Exception = when (this) {
    is CancellationException, is AppFunctionException -> this
    is FoundryTools.Unclear -> if (isMissing) AppFunctionElementNotFoundException(message) else AppFunctionInvalidArgumentException(message)
    is ApiError.SignedOut -> AppFunctionPermissionRequiredException("The sign-in to Foundry has run out. Open Foundry and sign in again.")
    is ApiError.Forbidden, is ApiError.ReadOnly, is ApiError.TwoFactorSetup -> AppFunctionDeniedException(message)
    is ApiError.NotFound -> AppFunctionElementNotFoundException("That isn\u2019t in Foundry any more.")
    is ApiError.Rejected -> AppFunctionInvalidArgumentException(message)
    is ApiError -> AppFunctionAppUnknownException(message)
    else -> AppFunctionAppUnknownException("Something went wrong in Foundry.")
}

/** Which of Foundry's functions an assistant can see on this phone: what the person's role has, and nothing once they sign out. */
object AssistantFunctions {
    /** What someone may do, as the app itself shows and hides it. */
    data class Access(val clients: Boolean, val backstage: Boolean, val monitors: Boolean, val team: Boolean)

    internal fun allowed(access: Access): Set<String> = buildSet {
        if (access.clients) addAll(listOf("createTask", "findTasks", "findClients", "commentOnTask", "changeTaskStatus"))
        if (access.team) addAll(listOf("listWhatNeedsMe", "startRecording"))
        if (access.backstage) addAll(listOf("listWhoIsOffToday", "requestLeave", "logExpense"))
        if (access.monitors) add("checkServices")
    }

    // Written out, as the list made for Android at build time has it: the class itself is renamed in a release.
    private const val PREFIX = "uk.co.gitwork.foundry.functions.BaseFoundryFunctionService#"

    private val none = Access(clients = false, backstage = false, monitors = false, team = false)
    private val lock = Mutex()
    private val everything = Access(clients = true, backstage = true, monitors = true, team = true)

    /** Null [access] turns all of it off. */
    suspend fun set(context: Context, access: Access?) = lock.withLock {
        // Signing in and out can overlap here, so whoever is signed in now has the last word.
        val on = allowed(access?.takeIf { context.foundry.api.credentials.current() != null } ?: none)
        val manager = AppFunctionManager.getInstance(context) ?: return@withLock
        allowed(everything).forEach { name ->
            // Android may still be reading the app's list just after it's installed; it's set again each time the app opens.
            try { manager.setAppFunctionEnabled(PREFIX + name, if (name in on) AppFunctionManager.APP_FUNCTION_STATE_ENABLED else AppFunctionManager.APP_FUNCTION_STATE_DISABLED) }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { }
        }
    }
}
