package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.brand.BrandColours
import uk.co.gitwork.foundry.core.brand.LogoColours
import uk.co.gitwork.foundry.core.brand.LogoReader
import uk.co.gitwork.foundry.core.brand.initials
import kotlin.math.hypot

/** The shapes real clients' logos arrive in: a badge fills its shape, a mark is left alone. */
class LogoReaderTests {
    private val side = 64
    private val white = 0xFFFFFFFF.toInt()
    private val navy = 0xFF14284D.toInt()
    private val clear = 0

    private fun draw(pixel: (x: Int, y: Int) -> Int) = LogoReader(IntArray(side * side) { pixel(it % side, it / side) }, side)

    private fun rounded(x: Int, y: Int, inset: Int, radius: Int): Boolean {
        val low = inset + radius
        val high = side - 1 - inset - radius
        if (x < inset || y < inset || x > side - 1 - inset || y > side - 1 - inset) return false
        val dx = if (x < low) low - x else if (x > high) x - high else 0
        val dy = if (y < low) low - y else if (y > high) y - high else 0
        return hypot(dx.toDouble(), dy.toDouble()) <= radius
    }

    @Test fun aSquareBadgeInAWhiteFrameIsTrimmed() {
        val crop = draw { x, y -> if (x in 10..53 && y in 10..53) navy else white }.badge()!!
        assertTrue(crop.left > 10.0 / side && crop.right < 54.0 / side)
        assertTrue(crop.right - crop.left > 0.6)
    }

    @Test fun aRoundedBadgeIsTrimmedInsideItsCorners() {
        val crop = draw { x, y -> if (rounded(x, y, 8, 8)) navy else white }.badge()!!
        val corner = (crop.left * side).toInt()
        assertTrue(rounded(corner, corner, 8, 8))
    }

    @Test fun aBadgeOnASeeThroughMarginIsTrimmed() {
        assertNotNull(draw { x, y -> if (rounded(x, y, 6, 10)) navy else clear }.badge())
        assertNotNull(draw { x, y -> if (rounded(x, y, 0, 14)) navy else clear }.badge())
    }

    @Test fun aMarkACircleAndAWordmarkAreLeftAlone() {
        assertNull(draw { x, y -> if (hypot(x - 31.5, y - 31.5) < 28) navy else white }.badge())
        assertNull(draw { x, y -> if (x in 4..59 && y in 26..38) navy else clear }.badge())
        assertNull(draw { x, y -> if (x in 28..36 || y in 28..36) navy else white }.badge())
        assertNull(draw { _, _ -> navy }.badge())
    }

    @Test fun aGradientSquareFillsItsShape() {
        val gradient = draw { x, y -> 0xFF shl 24 or ((x + y) shl 16) or (60 + x shl 8) or (100 + y) }
        assertNotNull(gradient.colours(1.0).background)
        assertNull(gradient.colours(3.0).background)
        assertNull(draw { x, y -> if (x in 4..59 && y in 26..38) navy else clear }.colours(1.0).background)
    }

    @Test fun theSeedComesFromTheLogoThenTheBrand() {
        val orange = 0xFFF97316.toInt()
        val mark = draw { x, y -> if (x in 20..40 && y in 20..40) orange else white }.colours(1.0)
        assertEquals(LogoColours(white, orange), mark)
        assertEquals(orange, BrandColours.seed(mark, "#1D4ED8", "Halden"))
        assertEquals(navy, BrandColours.seed(LogoColours(navy, orange), null, "Halden"))
        assertEquals(0xFF1D4ED8.toInt(), BrandColours.seed(LogoColours(white, null), "#1D4ED8", "Halden"))
        assertEquals(BrandColours.forName("Halden"), BrandColours.seed(null, null, "Halden"))
    }

    @Test fun initialsAndHex() {
        assertEquals("PN", initials("Priya Nair"))
        assertEquals("T", initials("tom"))
        assertEquals("?", initials("  "))
        assertEquals(0xFFAABBCC.toInt(), BrandColours.parse("#abc"))
        assertNull(BrandColours.parse("blue"))
    }
}
