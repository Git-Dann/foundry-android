package uk.co.gitwork.foundry

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.PixelCopy
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import coil3.PlatformContext
import coil3.request.crossfade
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
class TestApp : FoundryApp(), Configuration.Provider {
    // The library starts itself through a provider that tests don't run.
    override val workManagerConfiguration get() = Configuration.Builder().build()

    override val secrets: SecretStore = InMemorySecretStore()

    // A picture is one frame, and a fade needs several: without this, photos come out blank.
    override fun newImageLoader(context: PlatformContext) = super.newImageLoader(context).newBuilder().crossfade(false).build()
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
        onMain {
            app.prefs.set(Prefs.WELCOMED, true)
            // The phone's settings outlive a test, and another may have turned this on.
            app.prefs.set(Prefs.WALLPAPER, false)
            app.prefs.set(Prefs.WORK_AS_BOARD, false)
            app.prefs.set(Prefs.LOCK, null)
            app.lock.open(isSignedIn = false)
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

    /** Lets the sample answers come back and the motion finish: twelve quiet rounds, however busy the computer is. */
    fun settle() {
        var quiet = 0
        var seen = -1
        repeat(240) {
            Thread.sleep(25)
            compose.waitForIdle()
            val answered = Samples.answered.get()
            quiet = if (answered == seen && answered == Samples.asked.get()) quiet + 1 else 0
            seen = answered
            if (quiet >= 12) return
        }
    }

    /** Saves the screen as you'd see it: every window in turn, so a sheet or a menu sits over its page. */
    fun save(name: String) {
        compose.waitForIdle()
        val windows = WindowInspector.getGlobalWindowViews().filter { it.width > 0 && it.isShown }
        val page = Bitmap.createBitmap(windows.first().width, windows.first().height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        compose.runOnUiThread {
            windows.forEach { window ->
                val at = IntArray(2).also(window::getLocationOnScreen)
                // A phone centres a dialog and dims the page behind it. Robolectric puts it in the corner.
                val isDialog = (window.layoutParams as? WindowManager.LayoutParams)?.type == WindowManager.LayoutParams.TYPE_APPLICATION
                if (isDialog && window.height < page.height) {
                    at[1] = (page.height - window.height) / 2
                    canvas.drawColor(Color.argb(0x52, 0, 0, 0))
                }
                val picture = Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888)
                val request = PixelCopy.Request.Builder.ofWindow(window)
                    .setSourceRect(Rect(0, 0, window.width, window.height)).setDestinationBitmap(picture).build()
                PixelCopy.request(request, Runnable::run) { canvas.drawBitmap(picture, at[0].toFloat(), at[1].toFloat(), null) }
            }
        }
        // Small enough to look at, large enough to read.
        val small = Bitmap.createScaledBitmap(page, page.width * 1100 / page.height, 1100, true)
        val file = File("build/shots/$name-${look.name.lowercase()}.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        @JvmStatic @Parameters(name = "{0}") fun looks() = Look.entries
    }
}
