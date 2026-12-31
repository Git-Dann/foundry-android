package uk.co.gitwork.foundry

import android.graphics.Bitmap
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.samples.SampleRequest
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.samples.TWO_FACTOR_DOMAIN
import uk.co.gitwork.foundry.samples.forgetSpentCodes
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs
import java.nio.IntBuffer
import java.util.concurrent.CopyOnWriteArrayList

/** Signing in with a password when two-factor is on, by what's shown and what each tap sends. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class TwoFactorTests {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app by lazy { AppModel(ApplicationProvider.getApplicationContext<FoundryApp>()) }
    private val tries = CopyOnWriteArrayList<SampleRequest>()

    /** See `PortalTests.draw`. */
    @Before fun draw() {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(IntBuffer.allocate(1))
        forgetSpentCodes()
        Samples.onRequest = { if (it.method == "POST" && (it.path.startsWith("api/auth/") || it.path.startsWith("api/portal/"))) tries += it }
    }

    @After fun reset() { Samples.onRequest = {}; Samples.needsTwoFactor = false }

    private fun until(isTrue: () -> Boolean) = compose.waitUntil(20_000) { compose.waitForIdle(); isTrue() }
    private fun has(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until { has(text) }
    private fun button(text: String) = compose.onAllNodes(hasText(text) and hasClickAction()).onLast()
    private fun tap(text: String) { see(text); button(text).run { runCatching { performScrollTo() }; performClick() } }
    private fun type(label: String, words: String) = compose.onNode(hasText(label) and hasSetTextAction()).performTextInput(words)

    private fun signIn(name: String) {
        onMain { app.prefs.set(Prefs.WELCOMED, true) }
        compose.setContent { Foundry(app) }
        tap("Sign in with email")
        see("Email")
        type("Email", name + TWO_FACTOR_DOMAIN)
        type("Password", "sample")
        tap("Sign in")
    }

    private fun assertSignedIn() = until { app.phase is AppModel.Phase.SignedIn }

    @Test fun `without two-factor it signs in as before`() {
        signIn("plain")
        assertSignedIn()
        assertFalse("code" in tries.single().body)
    }

    @Test fun `a wrong code, then the right one`() {
        signIn("coded")
        see("Enter the code from your authenticator app.")
        see("Lost your phone? Type one of your recovery codes instead.")
        see("Lost your recovery codes too?")
        button("Verify").assertIsNotEnabled()
        type("Code", "000000"); tap("Verify")
        see("That code didn't work.")
        // The spent digits are gone, and nothing was tried again by itself.
        button("Verify").assertIsNotEnabled()
        assertEquals(2, tries.size)
        type("Code", "123456"); tap("Verify")
        assertSignedIn()
        assertEquals(List(3) { "api/auth/mobile-password" }, tries.map { it.path })
        assertNull("the password outlived signing in", app.codeStep)
    }

    @Test fun `a recovery code works, spaces and all`() {
        signIn("coded")
        see("Verify"); type("Code", " ab3de-fg7hk "); tap("Verify")
        assertSignedIn()
        assertTrue("\"code\":\"ab3de-fg7hk\"" in tries.last().body)
    }

    @Test fun `a different account starts again, without the password`() {
        signIn("coded")
        tap("Use a different account")
        see("Password")
        assertNull(app.codeStep)
        button("Sign in").assertIsNotEnabled()
    }

    @Test fun `setup needed at sign-in says so and opens the web`() {
        signIn("setup")
        see("Your business requires two-factor sign-in.")
        tap("Set up on the web")
        assertOpenedTheWeb()
        assertEquals("the client sign-in was tried too", 1, tries.size)
    }

    @Test fun `setup needed later covers the app, keeps them signed in, and lifts once it's done`() {
        signIn("plain")
        assertSignedIn()
        Samples.needsTwoFactor = true
        onMain { app.refresh() }
        see("Set up two-factor sign-in")
        tap("Set up on the web")
        assertOpenedTheWeb()
        tap("I\u2019ve set it up")
        see("Set up two-factor sign-in")
        assertTrue(app.phase is AppModel.Phase.SignedIn)
        Samples.needsTwoFactor = false
        until { !has("I\u2019ve set it up") || run { runCatching { button("I\u2019ve set it up").performClick() }; false } }
        assertNull(app.twoFactorSetup)
    }

    private fun assertOpenedTheWeb() {
        compose.waitForIdle()
        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://foundry.gitwork.co.uk/login", opened.dataString)
    }
}
