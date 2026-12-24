package uk.co.gitwork.foundry.work.tasks

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import uk.co.gitwork.foundry.core.model.ClientTask

/**
 * A client task changed or went, told to every screen that shows it: its board, its own page, the
 * Work tab. Nothing is kept, so there is nothing to clear when someone signs out.
 */
object TaskNews {
    /** [from] is whoever made the change, so it doesn't hear its own news. */
    class Item(val id: String, val task: ClientTask?, val from: Any)

    private val sent = MutableSharedFlow<Item>(extraBufferCapacity = 64)
    val items = sent.asSharedFlow()

    fun changed(task: ClientTask, from: Any) { sent.tryEmit(Item(task.id, task, from)) }
    fun removed(id: String, from: Any) { sent.tryEmit(Item(id, null, from)) }
}
