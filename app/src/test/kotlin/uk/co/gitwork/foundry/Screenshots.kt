package uk.co.gitwork.foundry

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.credential.SecretStore
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.ui.LocalSnackbar
import java.io.File

/** The Keystore belongs to a phone, so tests keep the token in memory. */
class TestApp : FoundryApp() {
    override val secrets: SecretStore = InMemorySecretStore()
}

/** The ways every screen has to look right. */
enum class Look(val qualifier: String, val fontScale: Float) { LIGHT("notnight", 1f), DARK("night", 1f), LARGE("notnight", 2f) }

/**
 * The real app on the invented business, photographed. Subclass it, open a page and look at the
 * picture: `shot("client", ClientRoute("harbour-health"), Tab.CLIENTS)` writes
 * `app/build/shots/client-light.png`, `-dark` and `-large`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
abstract class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    protected val app: AppModel by lazy { AppModel(ApplicationProvider.getApplicationContext()) }
    private var content by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var hasContent = false

    /** Opens the whole app signed in as the sample person, on [route]. [then] can tap or scroll first. */
    fun shot(name: String, route: Route, tab: Tab = Tab.HOME, looks: List<Look> = Look.entries, then: () -> Unit = {}) {
        runBlocking { app.prefs.set(Prefs.WELCOMED, true) }
        looks.forEach { look ->
            show(look) { Foundry(app) }
            if (app.user == null) runBlocking { Samples.signIn!!.invoke(app) }
            settle()
            app.pending = AppRequest.Page(route, tab)
            settle()
            then()
            settle()
            save("$name-${look.name.lowercase()}")
        }
    }

    /** Draws one piece on its own. */
    fun shot(name: String, looks: List<Look> = Look.entries, piece: @Composable () -> Unit) = looks.forEach { look ->
        show(look) { CompositionLocalProvider(LocalSnackbar provides androidx.compose.material3.SnackbarHostState()) { piece() } }
        settle()
        save("$name-${look.name.lowercase()}")
    }

    private fun show(look: Look, body: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("+${look.qualifier}")
        content = null
        if (!hasContent) { hasContent = true; compose.setContent { content?.invoke() } }
        compose.waitForIdle()
        content = {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, look.fontScale)) { body() }
        }
    }

    /** Lets the sample answers come back and the motion finish. */
    fun settle() = repeat(12) { Thread.sleep(25); compose.waitForIdle() }

    /** Saves the topmost window, so a dialog or a sheet is photographed rather than what's under it. */
    private fun save(name: String) {
        val roots = compose.onAllNodes(isRoot())
        val image = roots[roots.fetchSemanticsNodes().lastIndex].captureToImage().asAndroidBitmap()
        val file = File("build/shots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
