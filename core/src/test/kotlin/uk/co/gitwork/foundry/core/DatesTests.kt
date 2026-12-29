package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.co.gitwork.foundry.core.text.Dates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DatesTests {
    private val today = LocalDate.of(2026, 12, 23)
    private val now = Instant.parse("2026-12-23T15:00:00Z")
    private val london = ZoneId.of("Europe/London")

    @Test fun days() {
        assertEquals("Today", Dates.day(today, today))
        assertEquals("Yesterday", Dates.day(today.minusDays(1), today))
        assertEquals("Monday", Dates.day(today.plusDays(5), today))
        assertEquals("30 Dec", Dates.day(today.plusDays(7), today))
        // Next week needs no year, whatever year it's in; next August does.
        assertEquals("2 Jan", Dates.day(LocalDate.of(2027, 1, 2), today))
        assertEquals("2 Aug 2027", Dates.day(LocalDate.of(2027, 8, 2), today))
        assertEquals("21 Dec", Dates.day(today.minusDays(2), today))
    }

    @Test fun ago() {
        assertEquals("Just now", Dates.ago(now.minusSeconds(20), now, london))
        assertEquals("5 min ago", Dates.ago(now.minusSeconds(300), now, london))
        assertEquals("3 hr ago", Dates.ago(now.minusSeconds(3 * 3600), now, london))
        assertEquals("Yesterday", Dates.ago(now.minusSeconds(20 * 3600), now, london))
        assertEquals("Today at 15:00", Dates.dayAndTime(now, now, london))
    }

    @Test fun ranges() {
        assertEquals("1–4 Dec", Dates.range(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4), today))
        assertEquals("28 Nov – 2 Dec", Dates.range(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 12, 2), today))
        assertEquals("1 Dec", Dates.range(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1), today))
    }
}
