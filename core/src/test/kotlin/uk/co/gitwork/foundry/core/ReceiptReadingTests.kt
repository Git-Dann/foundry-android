package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uk.co.gitwork.foundry.core.model.ReceiptReading
import java.time.LocalDate

class ReceiptReadingTests {
    private val today = LocalDate.of(2026, 12, 24)
    private fun date(vararg lines: String) = ReceiptReading.date(lines.toList(), today)

    @Test fun `reads a till receipt`() {
        val lines = listOf("RECEIPT", "THE CORNER CAFE", "12/12/2026 09:41", "Flat white 3.80", "Subtotal 9.50", "VAT 1.90", "Total", "11.40", "Card 20.00")
        assertEquals(ReceiptReading(11.4, LocalDate.of(2026, 12, 12), "The Corner Cafe"), ReceiptReading.from(lines, today))
    }

    @Test fun `with no total it takes the largest amount`() = assertEquals(1234.56, ReceiptReading.amount(listOf("Chair 1,234.56", "Fee 3.00"))!!, 0.0)
    @Test fun `reads a comma as the decimal point`() = assertEquals(listOf(1234.56), ReceiptReading.amounts("EUR 1.234,56"))
    @Test fun `a plain number isn't an amount`() = assertNull(ReceiptReading.amount(listOf("Table 14", "0117 496 0000")))

    @Test fun `reads the ways a date is written`() {
        val expected = LocalDate.of(2026, 11, 3)
        listOf("3/11/26", "2026-11-03", "03 Nov 2026", "3rd November 2026", "Nov 3, 2026").forEach { assertEquals(it, expected, date(it)) }
    }

    @Test fun `an old or future or impossible date is ignored`() {
        listOf("3/11/2019", "1/6/2027", "31/02/2026", "99/99/2026").forEach { assertNull(it, date(it)) }
        assertEquals(LocalDate.of(2026, 12, 1), date("Card expires 01/06/2029", "01.12.2026"))
    }

    @Test fun `skips headings to find who was paid`() = assertEquals("Harbour Taxis", ReceiptReading.vendor(listOf("VAT invoice", "www.example.com", "0117 496 0000", "Harbour Taxis")))
}
