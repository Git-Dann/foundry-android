package uk.co.gitwork.foundry.mywork

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ResponseCache
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.TaskUserRef

/** Client tasks in My work. */
class ClientTaskTests {
    @get:Rule val folder = TemporaryFolder()
    private val client = TaskClientRef("c1", "Harbour & Pine", "harbour-and-pine")
    private val me = TaskUserRef("me", "Alex")

    private fun TestScope.store(items: List<MyWorkItem> = emptyList(), tasks: List<ClientTask> = emptyList(), api: ApiClient? = null) =
        MyWorkStore(api, this, items = items, tasks = tasks)

    @Test fun `a task you are taken off leaves your list`() = runTest {
        val task = ClientTask("t", client, "T", assignees = listOf(me))
        val store = store(tasks = listOf(task))
        store.taskChanged(task.copy(assignees = emptyList()), me = "me")
        assertTrue(store.state.value.tasks.isEmpty())
        store.taskChanged(task, me = "me")
        assertEquals(listOf("t"), store.state.value.tasks.map { it.id })
        store.taskChanged(task.copy(archivedAt = "2026-12-23T00:00:00.000Z"), me = "me")
        assertTrue(store.state.value.tasks.isEmpty())
    }

    @Test fun `a to-do becomes a client task and leaves the list`() = runTest {
        val item = MyWorkItem("i", "Call the printer", note = "Ask about the proofs", dueDate = "2026-12-24")
        val store = store(listOf(item))
        assertNull(store.makeClientTask(item, client, me))
        assertTrue(store.state.value.items.isEmpty())
        assertEquals("Call the printer", store.state.value.tasks.first().title)
    }

    @Test fun `a to-do goes to the board with the words as they read now`() = runTest {
        val store = store(listOf(MyWorkItem("i", "Call", note = "Old")))
        assertNull(store.makeClientTask(MyWorkItem("i", "Call the printer", note = "Ask about the proofs"), client, me))
        val task = store.state.value.tasks.single()
        assertEquals("Call the printer" to "Ask about the proofs", task.title to task.description)
    }

    @Test fun `a title too long for a task is kept whole in the description`() {
        val title = "a".repeat(300)
        val draft = MyWorkStore.clientTaskDraft(MyWorkItem("i", title, note = "n"), clientId = "c1", me = "me")
        assertTrue(draft.title.length <= 200)
        assertEquals("$title\n\nn", draft.description)
        assertEquals(listOf("me"), draft.assigneeIds)
    }

    /** Signed out, so every request is refused before it leaves: each change must be put back. */
    @Test fun `a refused change is put back and says why`() = runTest {
        val api = ApiClient("https://foundry.test/".toHttpUrl(), CredentialStore(InMemorySecretStore()), ResponseCache(folder.newFolder("cache")))
        val task = ClientTask("t", client, "T", TaskStatus.IN_REVIEW, listOf(me), boardColumnId = "col_qa000001")
        val item = MyWorkItem("i", "Call")
        val store = store(listOf(item), listOf(task), api)

        store.setStatus(task, TaskStatus.DONE)
        assertEquals(listOf(task), store.state.value.tasks)
        assertNotNull(store.state.value.failure)

        store.clearFailure()
        store.toggle(item)
        assertEquals(listOf(item), store.state.value.items)
        assertNotNull(store.state.value.failure)

        store.clearFailure()
        store.delete(item)
        assertEquals(listOf(item), store.state.value.items)
        assertNotNull(store.state.value.failure)

        assertNotNull(store.makeClientTask(item, client, me))
        assertEquals(listOf(item), store.state.value.items)
        assertEquals(1, store.state.value.tasks.size)

        assertNull(store.add(MyWorkDraft("New")))
        assertEquals(listOf(item), store.state.value.items)
    }
}
