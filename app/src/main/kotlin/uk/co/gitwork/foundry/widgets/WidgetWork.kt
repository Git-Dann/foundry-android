package uk.co.gitwork.foundry.widgets

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.ToggleableStateKey
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import uk.co.gitwork.foundry.FoundryApp
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.AgendaApi
import uk.co.gitwork.foundry.core.model.Agenda
import uk.co.gitwork.foundry.core.model.MonitorsApi
import uk.co.gitwork.foundry.core.model.NeedsYouApi
import uk.co.gitwork.foundry.core.model.me
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.mywork.CalendarDay
import uk.co.gitwork.foundry.mywork.MyWorkApi
import uk.co.gitwork.foundry.mywork.MyWorkPatch
import uk.co.gitwork.foundry.mywork.MyWorkStatus
import java.time.LocalDate
import java.time.ZoneId

/** All of today, so the same question is asked, and its answer found, all day. */
internal fun todaysMeetings(day: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Endpoint<Agenda> =
    AgendaApi.events(day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant())

private fun WidgetKind.reads(): List<Endpoint<*>> = when (this) {
    WidgetKind.NEEDS_YOU -> listOf(NeedsYouApi.inbox())
    WidgetKind.TODAY -> listOf(todaysMeetings(), MyWorkApi.snapshot())
    WidgetKind.MONITORS -> listOf(MonitorsApi.board())
}

/** Reads what the widgets on the home screen show. The app keeps each answer, and the widgets draw from there. */
class WidgetRefresh(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val foundry = applicationContext.foundry
        Widgets.forgetFailures()
        val failure = try {
            val me = foundry.api.me()
            foundry.readAll(Widgets.placed(applicationContext).filter { it.isFor(me) })
        } catch (error: ApiError) { error }
        Widgets.failed(failure?.message)
        Widgets.draw(applicationContext)
        return Result.success() // Android asks again in half an hour.
    }
}

/** One that fails doesn't stop the others. */
private suspend fun FoundryApp.readAll(kinds: List<WidgetKind>): ApiError? {
    var failure: ApiError? = null
    for (endpoint in kinds.flatMap { it.reads() }) try { api.send(endpoint) } catch (error: ApiError) { failure = error }
    return failure
}

/** Does what was pressed on a widget, as the person signed in. */
class WidgetAct(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val foundry = applicationContext.foundry
        val key = inputData.getString(ID) ?: return Result.success()
        val kind = WidgetKind.entries.firstOrNull { it.name == inputData.getString(KIND) } ?: return Result.success()
        val request = when (kind) {
            // The button is read from what was on show, so nothing about the work is kept in the job.
            WidgetKind.NEEDS_YOU -> foundry.api.cached(NeedsYouApi.inbox())?.items?.firstOrNull { it.id == key }?.widgetAction?.let { NeedsYouApi.run(it) }
            WidgetKind.TODAY -> MyWorkApi.updateItem(key, MyWorkPatch(status = if (inputData.getBoolean(DONE, true)) MyWorkStatus.DONE else MyWorkStatus.TODO, today = CalendarDay.today()))
            WidgetKind.MONITORS -> null
        }
        val failure = try {
            if (request != null) foundry.api.send(request)
            null
        } catch (error: ApiError) { error }
        if (failure == ApiError.Offline && runAttemptCount < 3) return Result.retry()
        if (failure == null) foundry.readAll(listOf(kind))
        Widgets.settle(key, failure?.message)
        Widgets.draw(applicationContext)
        return Result.success()
    }

    internal companion object {
        const val KIND = "kind"
        const val ID = "id"
        const val DONE = "done"
    }
}

internal val pressed = ActionParameters.Key<String>("id")

/** The button on something that needs you. */
class NeedsYouPressed : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[pressed] ?: return
        if (Widgets.steps.value[id] is WidgetStep.Working) return
        Widgets.act(context, id, WidgetStep.Working(), workDataOf(WidgetAct.KIND to WidgetKind.NEEDS_YOU.name, WidgetAct.ID to id))
        Widgets.draw(context)
    }
}

/** A to-do ticked, or unticked. */
class ToDoTicked : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[pressed] ?: return
        val done = parameters[ToggleableStateKey] ?: true
        Widgets.act(context, id, WidgetStep.Working(done), workDataOf(WidgetAct.KIND to WidgetKind.TODAY.name, WidgetAct.ID to id, WidgetAct.DONE to done))
        Widgets.draw(context)
    }
}

class RefreshPressed : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = Widgets.refresh(context)
}
