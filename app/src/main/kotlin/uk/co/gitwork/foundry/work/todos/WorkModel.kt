package uk.co.gitwork.foundry.work.todos

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.mywork.MyWorkStore
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.work.tasks.TaskNews

/**
 * The person's own to-dos and the client tasks they're on, one copy for as long as they're signed in.
 * Private to them (playbook, section 0): only this folder and the widgets may read it, and never anything of
 * Dispatch's.
 */
class WorkModel(private val app: AppModel) : ViewModel() {
    var store by mutableStateOf<MyWorkStore?>(null)
        private set
    private var session: CoroutineScope? = null

    init {
        viewModelScope.launch {
            snapshotFlow { app.user?.id to app.isInternal }.distinctUntilChanged().collect { (id, isInternal) ->
                session?.cancel()
                session = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext.job))
                // A guest has the client tasks they're on, and no to-dos: the server refuses them.
                store = if (id == null) null else MyWorkStore(app.api, session!!, isPersonal = isInternal)
            }
        }
        viewModelScope.launch {
            TaskNews.items.collect { news ->
                val task = news.task
                if (news.from !== this@WorkModel) { if (task == null) store?.taskRemoved(news.id) else store?.taskChanged(task, app.user?.id) }
            }
        }
    }

    /** Runs to the end even when the page that asked has gone. */
    fun run(work: suspend (MyWorkStore) -> Unit) {
        val store = store ?: return
        session?.launch { work(store) }
    }

    fun setStatus(task: ClientTask, status: TaskStatus) = run { store ->
        store.setStatus(task, status)
        store.state.value.tasks.firstOrNull { it.id == task.id }?.let { TaskNews.changed(it, from = this) }
    }
}

/** The one [WorkModel], whichever page asks. */
@Composable
fun rememberWork(): WorkModel {
    val app = LocalApp.current
    return viewModel(LocalActivity.current as ComponentActivity, key = "work") { WorkModel(app) }
}
