package uk.co.gitwork.foundry

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.co.gitwork.foundry.core.model.FoundryNotification
import uk.co.gitwork.foundry.notifications.NewsCheck
import java.time.Instant

class NewsCheckTests {
    private fun item(id: String, at: Long, read: Boolean = false) =
        FoundryNotification(id, "task.assigned", id, null, 1, read, null, Instant.ofEpochMilli(at))

    private val items = listOf(item("c", 30), item("b", 20, read = true), item("a", 10))

    @Test fun `the first look shows nothing`() {
        assertEquals(emptyList<FoundryNotification>(), NewsCheck.news(items, null))
        assertEquals(30L, NewsCheck.latest(items, null))
    }

    @Test fun `only what is unread and newer, oldest first`() {
        assertEquals(listOf("a", "c"), NewsCheck.news(items, 5).map { it.id })
        assertEquals(listOf("c"), NewsCheck.news(items, 10).map { it.id })
        assertEquals(emptyList<FoundryNotification>(), NewsCheck.news(items, 30))
    }

    @Test fun `an empty list never moves the mark back`() = assertEquals(30L, NewsCheck.latest(emptyList(), 30))
}
