package uk.co.gitwork.foundry

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.credential.SecretStore
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.ui.FoundryTheme
import java.io.File

/** The Keystore belongs to a phone, so tests keep the token in memory. */
class TestApp : FoundryApp() {
    override val secrets: SecretStore = InMemorySecretStore()
}

/** The ways every screen has to look right. */
enum class Look(val qualifier: String, val fontScale: Float) { LIGHT("notnight", 1f), DARK("night", 1f), LARGE("notnight", 2f) }

/**
 * The real app on the invented business, photographed in each [Look]. Subclass it, open a page and
 * look at the picture: `shot("client", ClientRoute("harbour-health"), Tab.CLIENTS)` writes
 * `app/build/shots/client-light.png`, `client-dark.png` and `client-large.png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(application = TestApp::class)
abstract class ScreenshotTest(private val look: Look) {
    private val phone = object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setQualifiers("+${look.qualifier}")
            RuntimeEnvironment.setFontScale(look.fontScale)
        }
    }
    protected val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(phone).around(compose)

    protected val app: AppModel by lazy { AppModel(ApplicationProvider.getApplicationContext()) }

    /** Opens the whole app signed in as the sample person, on [route]. [then] can tap or scroll first. */
    fun shot(name: String, route: Route, tab: Tab = Tab.HOME, then: () -> Unit = {}) {
        runBlocking {
            app.prefs.set(Prefs.WELCOMED, true)
            Samples.signIn!!(app)
        }
        compose.setContent { Foundry(app) }
        settle()
        app.pending = AppRequest.Page(route, tab)
        settle()
        then()
        settle()
        save(name)
    }

    /** Draws one piece on its own. */
    fun shot(name: String, piece: @Composable () -> Unit) {
        compose.setContent { FoundryTheme { CompositionLocalProvider(LocalApp provides app) { Surface { piece() } } } }
        settle()
        save(name)
    }

    /** Lets the sample answers come back and the motion finish. */
    fun settle() = repeat(12) { Thread.sleep(25); compose.waitForIdle() }

    /** Saves the topmost window, so a dialog or a sheet is photographed rather than what's under it. */
    fun save(name: String) {
        val roots = compose.onAllNodes(isRoot())
        val image = roots[roots.fetchSemanticsNodes().lastIndex].captureToImage().asAndroidBitmap()
        // Small enough to look at, large enough to read.
        val small = Bitmap.createScaledBitmap(image, image.width * 1100 / image.height, 1100, true)
        val file = File("build/shots/$name-${look.name.lowercase()}.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        @JvmStatic @Parameters(name = "{0}") fun looks() = Look.entries
    }
}
