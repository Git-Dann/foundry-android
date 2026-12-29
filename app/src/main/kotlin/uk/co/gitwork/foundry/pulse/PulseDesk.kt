package uk.co.gitwork.foundry.pulse

import android.app.Application
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.PulseApi
import uk.co.gitwork.foundry.core.model.PulseCheck
import uk.co.gitwork.foundry.core.model.PulseCheckKind
import uk.co.gitwork.foundry.core.model.PulseDecisionChoice
import uk.co.gitwork.foundry.core.model.PulseDecisions
import uk.co.gitwork.foundry.core.model.PulseRescan
import uk.co.gitwork.foundry.core.model.PulseScan
import uk.co.gitwork.foundry.core.model.PulseScanChanges
import uk.co.gitwork.foundry.core.model.PulseScanDraft
import uk.co.gitwork.foundry.core.model.PulseScanProgress
import uk.co.gitwork.foundry.core.model.PulseScanState
import uk.co.gitwork.foundry.core.model.PulseScanSummary
import uk.co.gitwork.foundry.core.model.cachedPulseScan
import uk.co.gitwork.foundry.core.model.pulseReportUrl
import uk.co.gitwork.foundry.core.model.pulseScan
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Files
import uk.co.gitwork.foundry.ui.Loadable
import java.time.Duration
import java.time.Instant

/** Which of a report's checks a page lists. */
enum class CheckList(val title: String) {
    FIX("Fix"), WORTH_FIXING("Worth fixing"), UNCHECKED("Couldn\u2019t check"), SET_ASIDE("Set aside"), PASSING("Passing"), NOT_APPLICABLE("Doesn\u2019t apply"),
}

/** The scans this person may see, and each one's report once it's opened. One for every Pulse page. */
class PulseDesk(app: Application) : ViewModel() {
    private val api = app.foundry.api
    var scans by mutableStateOf<Loadable<List<PulseScanSummary>>>(Loadable.Loading)
        private set
    var search by mutableStateOf("")
    var message by mutableStateOf<String?>(null)
    private val reports = mutableStateMapOf<String, Loadable<PulseScan>>()
    private val decisions = mutableStateMapOf<String, PulseDecisions>()
    private val progress = mutableStateMapOf<String, PulseScanProgress.Checking>()
    private val changes = mutableStateMapOf<String, PulseScanChanges>()
    private val loadedAt = mutableMapOf<String, Instant>()

    // The list

    /** [asked] is a pull to refresh, so a failure is said even with the list on show. */
    suspend fun refresh(asked: Boolean = false) {
        if (scans !is Loadable.Ready) api.cached(PulseApi.scans())?.let { scans = Loadable.Ready(it.scans) }
        try {
            scans = Loadable.Ready(api.send(PulseApi.scans()).scans)
        } catch (error: ApiError) {
            if (scans !is Loadable.Ready) scans = Loadable.Failed(error) else if (asked) message = error.message
        }
    }

    /** Reads the list, and while something is running looks again every ten seconds. */
    suspend fun watch() {
        refresh()
        while (scans.valueOrNull.orEmpty().any { it.status == PulseScanState.RUNNING }) {
            delay(10_000)
            refresh()
        }
    }

    // One report

    fun report(id: String): Loadable<PulseScan> = reports[id] ?: Loadable.Loading
    fun progress(id: String): PulseScanProgress.Checking? = progress[id]
    fun decision(scanId: String, check: PulseCheck): PulseDecisions.State? = decisions[scanId]?.decision(check)
    fun isOnBoard(scanId: String, check: PulseCheck): Boolean = decisions[scanId]?.isOnBoard(check) == true
    /** What moved since the last scan of the same thing. Null for a first scan, or when nothing did. */
    fun changes(scanId: String): PulseScanChanges? = changes[scanId]?.takeUnless { it.isEmpty }
    /** A finding can go on a board once the scan is linked to a client. Null until the server has said. */
    fun hasBoard(scanId: String): Boolean? = decisions[scanId]?.let { it.clientId != null }
    fun publicLink(scan: PulseScan): String? = scan.shareToken?.takeIf { scan.isShared }?.let { api.baseUrl.pulseReportUrl(it).toString() }

    fun checks(scan: PulseScan, list: CheckList): List<PulseCheck> = when (list) {
        CheckList.FIX -> scan.checks(PulseCheckKind.FIX).filter { decision(scan.id, it) == null }
        CheckList.WORTH_FIXING -> scan.checks(PulseCheckKind.WORTH_FIXING).filter { decision(scan.id, it) == null }
        CheckList.SET_ASIDE -> (scan.checks(PulseCheckKind.FIX) + scan.checks(PulseCheckKind.WORTH_FIXING)).filter { decision(scan.id, it) != null }
        CheckList.UNCHECKED -> scan.checks(PulseCheckKind.UNCHECKED)
        CheckList.PASSING -> scan.checks(PulseCheckKind.PASSING)
        CheckList.NOT_APPLICABLE -> scan.checks(PulseCheckKind.NOT_APPLICABLE)
    }

    /** The report, and while the scan runs, how far it's got until it's done. Cancel it to stop looking. */
    suspend fun open(id: String) {
        val scan = report(id).valueOrNull
        // Back from one of its own pages: a finished report hasn't changed since.
        val isFresh = loadedAt[id]?.let { Duration.between(it, Instant.now()).seconds < 60 } == true
        if (isFresh && scan != null && scan.status != PulseScanState.RUNNING) return
        if (scan == null) api.cachedPulseScan(id)?.let { reports[id] = Loadable.Ready(it) }
        load(id)
        follow(id)
    }

    /** [asked] is a pull to refresh, so a failure is said even with the report on show. */
    suspend fun load(id: String, asked: Boolean = false) {
        if (reports[id] is Loadable.Failed) reports[id] = Loadable.Loading
        val scan = try {
            api.pulseScan(id)
        } catch (error: ApiError) {
            if (report(id) !is Loadable.Ready) reports[id] = Loadable.Failed(error) else if (asked) message = error.message
            return
        }
        loadedAt[id] = Instant.now()
        val isDone = scan.status == PulseScanState.COMPLETED
        // Without these every finding is listed as open, which is the safe way round.
        if (isDone) try { decisions[id] = api.send(PulseApi.decisions(id)) } catch (_: ApiError) { }
        put(scan)
        if (isDone && scan.previousHealthScore != null) try { api.send(PulseApi.changes(id)).diff?.let { changes[id] = it } } catch (_: ApiError) { }
    }

    /** The server closes its stream after a while, so it's opened again until the scan is done. */
    private suspend fun follow(id: String) {
        while (report(id).valueOrNull?.status == PulseScanState.RUNNING) {
            try {
                api.events(PulseApi.stream(id)).mapNotNull(PulseScanProgress::of).takeWhile { it != PulseScanProgress.Finished }
                    .collect { if (it is PulseScanProgress.Checking) progress[id] = it }
            } catch (error: ApiError) {
                if (error == ApiError.SignedOut || error == ApiError.NotFound) return
            }
            load(id)
            if (report(id).valueOrNull?.status == PulseScanState.RUNNING) delay(5_000)
        }
        progress -= id
    }

    /** A report as it is now, on its page and in the list. */
    private fun put(scan: PulseScan) {
        reports[scan.id] = Loadable.Ready(scan)
        val all = scans.valueOrNull ?: return
        scans = Loadable.Ready(all.map {
            if (it.id == scan.id) it.copy(projectName = scan.projectName, status = scan.status, healthScore = scan.healthScore, isShared = scan.isShared) else it
        })
    }

    // Acting

    /** The new scan's id, to open it. */
    suspend fun start(draft: PulseScanDraft): String = api.send(PulseApi.start(draft)).scan.id.also { refresh() }

    suspend fun rescan(scan: PulseScan): String? = trying { api.send(PulseApi.rescan(PulseRescan(scan))).scan.id.also { refresh() } }

    /** True when it's running again. */
    suspend fun retry(id: String): Boolean = trying { api.send(PulseApi.retry(id)); load(id); refresh() } != null

    fun stop(id: String) = viewModelScope.launch {
        trying { api.send(PulseApi.cancel(id)) }
        load(id)
    }

    suspend fun rename(id: String, name: String): String? = try {
        api.send(PulseApi.rename(id, name))
        report(id).valueOrNull?.let { put(it.copy(projectName = name)) }
        null
    } catch (error: ApiError) {
        error.message
    }

    suspend fun delete(id: String): Boolean = trying {
        api.send(PulseApi.delete(id))
        scans = Loadable.Ready(scans.valueOrNull.orEmpty().filter { it.id != id })
    } != null

    suspend fun setShared(scan: PulseScan, on: Boolean) {
        trying { api.send(PulseApi.share(scan.id, on)) }?.let { put(scan.copy(isShared = it.isShared, shareToken = it.shareToken)) }
    }

    /** The server draws it from the public page, so only a shared report has one. */
    suspend fun openPdf(context: Context, scan: PulseScan) {
        trying { Files.open(context, Files.save(context, api.download("api/pulse/scans/${scan.id}/pdf").data, "${scan.projectName} Pulse report", "pdf"), Files.PDF) }
    }

    suspend fun sendToBoard(scanId: String, check: PulseCheck) {
        trying { api.send(PulseApi.sendFinding(scanId, check.checkKey)) }?.let { decisions[scanId] = it }
    }

    suspend fun reopen(scanId: String, check: PulseCheck) {
        decide(scanId, check, null, null)?.let { message = it }
    }

    /** Null when it's saved, or what went wrong. */
    suspend fun decide(scanId: String, check: PulseCheck, choice: PulseDecisionChoice?, note: String?): String? = try {
        decisions[scanId] = api.send(PulseApi.decideFinding(scanId, check.checkKey, choice, note))
        null
    } catch (error: ApiError) {
        error.message
    }

    /** Says what went wrong at the foot of the screen, and gives null. */
    private suspend fun <T : Any> trying(work: suspend () -> T): T? = try {
        work()
    } catch (error: ApiError) {
        message = error.message
        null
    }
}

/** Kept with the activity rather than a page, and by person, so signing in as someone else starts afresh. */
@Composable
internal fun pulseDesk(): PulseDesk {
    val app = LocalApp.current
    return viewModel(LocalActivity.current as ViewModelStoreOwner, key = "pulse ${app.user?.id}") { PulseDesk(app.getApplication()) }
}
