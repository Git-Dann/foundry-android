package uk.co.gitwork.foundry

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.SignInScreen
import uk.co.gitwork.foundry.portal.PortalRoot
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.Shell
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.welcome.WelcomeGate

class MainActivity : ComponentActivity() {
    private val app: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // The splash stays until the app knows whether someone is signed in: no flash of sign-in.
        splash.setKeepOnScreenCondition { app.phase == AppModel.Phase.Opening }
        enableEdgeToEdge()
        if (savedInstanceState == null) app.pending = AppRequest.of(intent)
        setContent { Foundry(app) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AppRequest.of(intent)?.let { app.pending = it }
    }
}

@Composable
fun Foundry(app: AppModel) {
    val useWallpaper by app.prefs.useWallpaper.collectAsStateWithLifecycle(false)
    val snackbar = remember { SnackbarHostState() }
    FoundryTheme(app.brandSeed, useWallpaper) {
        CompositionLocalProvider(LocalApp provides app, LocalSnackbar provides snackbar) {
            Crossfade(app.phase::class) { phase ->
                when (phase) {
                    AppModel.Phase.SignedIn::class -> WelcomeGate { Shell() }
                    AppModel.Phase.Client::class -> PortalRoot()
                    AppModel.Phase.SignedOut::class -> SignInScreen()
                }
            }
        }
    }
}
