package uk.co.gitwork.foundry

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.co.gitwork.foundry.core.model.StaffDirectory
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.TaskAttention
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.model.HomeBlock
import uk.co.gitwork.foundry.home.HomePartKind
import uk.co.gitwork.foundry.home.HomeSource
import uk.co.gitwork.foundry.home.lanes
import uk.co.gitwork.foundry.home.yourTasks
import uk.co.gitwork.foundry.home.money
import uk.co.gitwork.foundry.home.trouble
import uk.co.gitwork.foundry.home.homeParts
import uk.co.gitwork.foundry.people.PeopleGrouping
import uk.co.gitwork.foundry.people.peopleGroups
import uk.co.gitwork.foundry.ui.tileRows

class HomeTests {
    @Test fun `tiles never leave a hole or a single one on a wide row`() {
        assertEquals(emptyList<Int>(), tileRows(0, 2))
        assertEquals(listOf(2, 1), tileRows(3, 2))
        assertEquals(listOf(3, 2), tileRows(5, 4))
        assertEquals(listOf(4), tileRows(4, 4))
    }

    private fun task(id: String) = HomeTask(id, id, "DOING", client = HomeTask.ClientRef("c", "C", "c"))

    @Test fun `your tasks are late first, then under way, never twice`() {
        val attention = TaskAttention(listOf("a", "b").map(::task), 2, listOf("a", "e").map(::task), 0, 2)
        assertEquals(listOf("a", "b", "e"), yourTasks(attention, null).map { it.id })
    }

    @Test fun `blocks that say the same thing are one part, in the person's order`() {
        assertEquals(listOf(HomePartKind.NEEDS_YOU, HomePartKind.TODAY, HomePartKind.TASKS, HomePartKind.ATLAS), homeParts(listOf(HomeBlock.NEEDS_YOU, HomeBlock.CALENDAR, HomeBlock.MY_DAY, HomeBlock.DESK), atlas = true))
        assertEquals(listOf(HomePartKind.TODAY, HomePartKind.NEEDS_YOU, HomePartKind.APPROVALS, HomePartKind.TASKS), homeParts(listOf(HomeBlock.TODAY), atlas = false))
    }

    @Test fun `events that overlap sit in rows of their own`() {
        val nine = java.time.Instant.parse("2026-12-29T09:00:00Z")
        fun event(from: Long, minutes: Long) = AgendaEvent("$from", "", nine.plusSeconds(from * 60), nine.plusSeconds((from + minutes) * 60), false)
        assertEquals(listOf(0, 1, 0, 1), lanes(listOf(event(0, 60), event(30, 60), event(60, 60), event(90, 30))))
    }

    @Test fun `money in a currency the phone does not know keeps its code`() {
        assertEquals("£64.20", money(64.2, "GBP"))
        assertEquals("64.2 ???", money(64.2, "???"))
    }

    private fun person(name: String, department: String? = null, vararg clients: String) =
        StaffDirectory.Person(key = name, name = name, department = department, currentClients = clients.map { StaffDirectory.Person.ClientRef(it) })

    @Test fun `people group by letter, department or client, with none last`() {
        val people = listOf(person("Zoë", "Design", "Alder", "Birch"), person("Élise"), person("Ed", "Delivery", "Birch"))
        fun groups(by: PeopleGrouping, search: String = "") = peopleGroups(people, by, search).map { (title, who) -> title to who.map { it.name } }
        assertEquals(listOf("E" to listOf("Ed", "Élise"), "Z" to listOf("Zoë")), groups(PeopleGrouping.NAME))
        assertEquals(listOf("Delivery" to listOf("Ed"), "Design" to listOf("Zoë"), "No department" to listOf("Élise")), groups(PeopleGrouping.DEPARTMENT))
        assertEquals(listOf("Alder" to listOf("Zoë"), "Birch" to listOf("Ed", "Zoë"), "Not on a client" to listOf("Élise")), groups(PeopleGrouping.CLIENT))
        assertEquals(listOf("Z" to listOf("Zoë")), groups(PeopleGrouping.NAME, "alder"))
    }

    @Test fun `Home says what couldn't be read again, and how old it is`() {
        val now = java.time.LocalDate.now().atTime(14, 0).atZone(java.time.ZoneId.systemDefault()).toInstant()
        val morning = now.minusSeconds(3 * 3600)
        val read = mapOf(HomeSource.NEEDS_YOU to morning)
        assertEquals("Couldn\u2019t refresh Needs you and Your tasks. From 11:00", trouble(listOf(HomeSource.NEEDS_YOU, HomeSource.TASKS), read::get, now))
        assertEquals("Couldn\u2019t read Pulse", trouble(listOf(HomeSource.PULSE), read::get, now))
    }
}
