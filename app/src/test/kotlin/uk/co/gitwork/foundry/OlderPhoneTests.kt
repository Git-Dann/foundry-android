package uk.co.gitwork.foundry

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import uk.co.gitwork.foundry.backstage.countryName
import uk.co.gitwork.foundry.wiki.readUpTo

/** What stands in for system calls that only newer Android versions have. */
class OlderPhoneTests {
    @Test fun `a country's code reads as its name, and an unknown one as itself`() {
        assertEquals(listOf("United Kingdom", "Pakistan", "", "?!"), listOf("GB", "PK", "", "?!").map(::countryName))
    }

    @Test fun `a file is read whole, and never past the limit`() {
        val file = ByteArray(20_000) { it.toByte() }
        assertArrayEquals(file, file.inputStream().readUpTo(50_000))
        assertArrayEquals(file.copyOf(9_001), file.inputStream().readUpTo(9_001))
    }
}
