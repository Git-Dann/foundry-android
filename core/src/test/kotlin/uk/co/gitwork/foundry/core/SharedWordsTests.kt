package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.model.SharedWords

class SharedWordsTests {
    @Test fun `a page from a browser`() =
        assertEquals(SharedWords("Opening hours", "https://example.com/hours"), SharedWords.of("Opening hours", "https://example.com/hours"))

    @Test fun `words with no subject`() {
        assertEquals(SharedWords("Fix the footer"), SharedWords.of(null, " Fix the footer \n"))
        assertEquals(SharedWords("Fix the footer", "It overlaps on phones."), SharedWords.of("", "Fix the footer\n\nIt overlaps on phones."))
        assertEquals(SharedWords("Same"), SharedWords.of("Same", "Same"))
    }

    @Test fun `an address or a paragraph isn't a title`() {
        assertEquals(SharedWords("", "https://example.com"), SharedWords.of(null, "https://example.com"))
        assertEquals("", SharedWords.of(null, "word ".repeat(60)).title)
    }

    @Test fun `nothing, and far too much`() {
        assertTrue(SharedWords.of(null, null).isEmpty)
        assertEquals(10_000, SharedWords.of("Log", "x".repeat(1_000_000)).details.length)
    }
}
