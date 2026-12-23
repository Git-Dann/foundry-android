package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.model.BrandContrast

class BrandContrastTests {
    private fun ratio(rgb: Int, onDark: Boolean): Double {
        val l = BrandContrast.luminance(rgb)
        return if (onDark) (l + 0.05) / 0.05 else 1.05 / (l + 0.05)
    }

    @Test fun `Gitwork Blue already reads on white, so light mode keeps it exactly`() {
        assertEquals(0x1D4ED8, BrandContrast.legible(0x1D4ED8, onDark = false))
    }

    @Test fun `on black, a deep colour is lightened until it reaches enough contrast, and no further than needed`() {
        val adjusted = BrandContrast.legible(0x1D4ED8, onDark = true)
        assertTrue(ratio(0x1D4ED8, onDark = true) < 4.5)
        assertTrue(ratio(adjusted, onDark = true) >= 4.5)
        assertNotEquals(0xFFFFFF, adjusted)
    }

    @Test fun `a pale brand colour is darkened for light mode`() {
        for (colour in listOf(0xFFD60A, 0x7DD3FC, 0xA3E635)) {
            assertTrue(ratio(colour, onDark = false) < 4.5)
            assertTrue(ratio(BrandContrast.legible(colour, onDark = false), onDark = false) >= 4.5)
        }
    }

    @Test fun `every colour comes out legible both ways`() {
        for (colour in listOf(0x000000, 0xFFFFFF, 0x1D4ED8, 0xE11D48, 0x16A34A, 0x6B7280, 0x111827)) {
            assertTrue(ratio(BrandContrast.legible(colour, onDark = false), onDark = false) >= 4.5)
            assertTrue(ratio(BrandContrast.legible(colour, onDark = true), onDark = true) >= 4.5)
        }
    }
}
