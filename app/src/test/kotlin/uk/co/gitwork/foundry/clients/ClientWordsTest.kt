package uk.co.gitwork.foundry.clients

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.model.ClientSummary
import java.time.LocalDate

class ClientWordsTest {
    private val client = ClientSummary(
        "c1", "harbour-health", "Harbour Health", "ACTIVE", devCount = 2, pulseHealthScore = 84,
        monthlyCost = ClientSummary.MonthlyCost(14_200.0, "GBP"), retainerDays = 20.0, retainerDaysUsed = 25.0,
    )

    @Test fun pricesStayHiddenUntilTheBusinessShowsThem() {
        assertEquals(listOf("Developers", "Pulse"), client.figures(showMoney = false).map { it.label })
        assertEquals(listOf("Developers", "A month", "Retainer days", "Pulse"), client.figures(showMoney = true).map { it.label })
    }

    @Test fun aRetainerNeverShowsMoreThanFull() = assertEquals(1f, client.figures(showMoney = true).firstNotNullOf { it.share })

    @Test fun aLoneFigureShowsUnlessTheFacesAlreadySayIt() {
        val bare = ClientSummary("c2", "orchard-lane", "Orchard Lane", "ACTIVE", devCount = 1)
        assertTrue(bare.figures(showMoney = true).isEmpty())
        assertEquals(1, bare.copy(devCount = 0, pulseHealthScore = 70).figures(showMoney = true).size)
    }

    @Test fun clientsGroupByWhereTheyAre() = assertEquals(
        listOf(Stage.ACTIVE, Stage.LEAD, Stage.PAUSED, Stage.PAUSED, Stage.OTHER),
        listOf("ACTIVE", "LEAD", "PAUSED", "INACTIVE", "PENDING_REVIEW").map { client.copy(status = it).stage },
    )

    @Test fun tenureReadsAsAPersonWouldSayIt() {
        fun since(year: Int, month: Int) = tenure(LocalDate.of(year, month, 10), today = LocalDate.of(2026, 12, 24))
        assertEquals("this month", since(2026, 12))
        assertEquals("for a month", since(2026, 11))
        assertEquals("for a year", since(2025, 12))
        assertEquals("for 2 years and 3 months", since(2024, 9))
    }
}
