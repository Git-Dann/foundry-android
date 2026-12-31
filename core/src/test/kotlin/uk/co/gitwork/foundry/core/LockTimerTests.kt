package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.lock.LockAfter
import uk.co.gitwork.foundry.core.lock.LockTimer

class LockTimerTests {
    private val timer = LockTimer()

    @Test fun `locks once it's been left for as long as they chose`() {
        for ((after, away, locks) in listOf(
            Triple(LockAfter.IMMEDIATELY, 0L, true), Triple(LockAfter.MINUTE, 59_999L, false), Triple(LockAfter.MINUTE, 60_000L, true),
            Triple(LockAfter.QUARTER_HOUR, 899_999L, false), Triple(LockAfter.HOUR, 3_600_000L, true),
        )) {
            timer.left(1_000)
            assertEquals("$after after $away", locks, timer.returned(1_000 + away, after))
        }
    }

    @Test fun `only leaving counts`() {
        assertFalse(timer.returned(5_000, LockAfter.IMMEDIATELY))
        timer.left(1_000)
        assertTrue(timer.returned(2_000, LockAfter.IMMEDIATELY))
        assertFalse("one leaving locks once", timer.returned(3_000, LockAfter.IMMEDIATELY))
    }

    @Test fun `choosing a photo for the app isn't leaving it, for a while`() {
        timer.expectAnswer(); timer.left(0)
        assertFalse(timer.returned(299_999, LockAfter.IMMEDIATELY))
        timer.left(300_000)
        assertTrue("that was for one time only", timer.returned(300_001, LockAfter.IMMEDIATELY))
        timer.expectAnswer(); timer.left(0)
        assertTrue(timer.returned(300_000, LockAfter.IMMEDIATELY))
    }

    @Test fun `a clock that went backwards locks`() {
        timer.left(9_000)
        assertTrue(timer.returned(1_000, LockAfter.HOUR))
    }

    @Test fun `an unknown choice locks straight away`() {
        assertEquals(LockAfter.HOUR, LockAfter.named("HOUR"))
        assertEquals(LockAfter.IMMEDIATELY, LockAfter.named("NEVER"))
        assertEquals(LockAfter.IMMEDIATELY, LockAfter.named(null))
    }
}
