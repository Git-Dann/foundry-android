package uk.co.gitwork.foundry

import androidx.core.content.pm.ShortcutManagerCompat
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import uk.co.gitwork.foundry.core.model.ClientsApi
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.session.SignedInExtras
import java.io.File

/** The next person to sign in on this phone finds nothing of the last one's. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class SignOutTests {
    @Test fun `signing out leaves nothing of the person behind`() {
        val phone = ApplicationProvider.getApplicationContext<FoundryApp>()
        val app = AppModel(phone)
        val slackChannel = stringPreferencesKey("backstage.absenceChannel")
        run {
            Samples.signIn!!(app)
            app.clientBook.refresh()
            app.dispatch.start("harbour-health", "Harbour Health")
            app.prefs.set(Prefs.RECENT_SEARCHES, "invoice")
            app.prefs.set(slackChannel, "C1")
            app.prefs.set(Prefs.WALLPAPER, true)
        }
        val file = File(phone.cacheDir, "shared/a/Receipt.jpg").apply { parentFile!!.mkdirs(); writeText("x") }
        SignedInExtras.start(phone, canUseDispatch = true)
        assertNotNull(run { app.api.cached(ClientsApi.list()) })
        assertTrue(ShortcutManagerCompat.getDynamicShortcuts(phone).isNotEmpty())

        app.signOut()
        until { ShortcutManagerCompat.getDynamicShortcuts(phone).isEmpty() }

        assertNull(app.me)
        assertNull(app.user)
        assertNull(app.api.credentials.current())
        assertNull(app.clientBook.clients)
        assertNull(app.dispatch.chat)
        assertNull(run { app.api.cached(ClientsApi.list()) })
        assertNull(run { app.prefs.get(Prefs.RECENT_SEARCHES) })
        assertNull(run { app.prefs.get(slackChannel) })
        assertNull(run { app.prefs.get(stringPreferencesKey("dispatch.client.slug")) })
        assertFalse(file.exists())
        assertEquals(emptyList<Any>(), ShortcutManagerCompat.getDynamicShortcuts(phone))
        // How the phone looks is the phone's, not the person's.
        assertTrue(run { app.prefs.useWallpaper.first() })
    }

    /** Lets the phone's main thread work while waiting for it, as it does outside a test. */
    private fun <T> run(work: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.Default).async { withContext(Dispatchers.Main) { work() } }
        until { result.isCompleted }
        return runBlocking { result.await() }
    }

    private fun until(done: () -> Boolean) {
        repeat(500) {
            ShadowLooper.idleMainLooper()
            if (done()) return
            Thread.sleep(10)
        }
        error("Still waiting after five seconds")
    }
}
