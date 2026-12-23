package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.model.Me
import uk.co.gitwork.foundry.core.model.SignedInUser

/** Before /api/me answers, the app draws what sign-in allows, the web's way. */
class MeProvisionalTests {
    private fun me(role: String, vararg permissions: String) =
        Me.provisional(SignedInUser("u", "a@b.c", "Dan Lindsay", role, permissions.toList()))

    @Test fun `an admin gets the agency dashboard in tabs`() {
        val me = me("SUPER_ADMIN")
        assertEquals("agency", me.home.preset)
        assertTrue(me.home.tabs)
        assertEquals("today", me.home.blocks.first())
        assertTrue(me.canUseDispatch)
    }

    @Test fun `a developer gets Today and My day, and no Dispatch without its permission`() {
        val me = me("DEVELOPER", "clients")
        assertEquals(listOf("today", "my-day"), me.home.blocks)
        assertFalse(me.canUseDispatch)
    }

    @Test fun `HR without Portal gets HR's dashboard, and a guest gets tiles`() {
        val hr = me("STAFF", "hr.manage").home
        assertEquals("hr", hr.preset)
        assertEquals(listOf("today", "needs-you", "desk", "hr", "team-leave", "expenses"), hr.blocks.take(6))
        assertEquals("guest", me("GUEST").home.preset)
    }

    @Test fun `it never grants more than sign-in did`() {
        val me = me("STAFF", "clients")
        assertEquals(listOf("clients"), me.permissions)
        assertFalse(me.showDevRates)
        assertFalse(me.isPlatformAdmin)
    }
}
