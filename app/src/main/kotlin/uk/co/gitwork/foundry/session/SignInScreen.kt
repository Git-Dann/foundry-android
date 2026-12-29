package uk.co.gitwork.foundry.session

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.browser.customtabs.CustomTabsClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.FoundryApp
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.ui.FoundrySheet

/** The mark, one line, one main button and the email way in. */
@Composable
fun SignInScreen() {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var failure by rememberSaveable { mutableStateOf<String?>(null) }
    var byEmail by rememberSaveable { mutableStateOf(false) }

    fun attempt(signIn: suspend () -> Unit) {
        working = true
        failure = null
        scope.launch {
            try { signIn() } catch (error: ApiError) { failure = error.message } finally { working = false }
        }
    }

    val browser = rememberLauncherForActivityResult(AuthTabContract()) { result ->
        when (val answer = BrowserSignIn.read(result)) {
            is BrowserSignIn.Answer.Token -> attempt { app.signIn(answer.token) }
            is BrowserSignIn.Answer.Refused -> failure = answer.message
            BrowserSignIn.Answer.Closed -> Unit
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Image(painterResource(R.drawable.foundry_mark), contentDescription = null, Modifier.size(120.dp))
            Spacer(Modifier.height(24.dp))
            Text("Foundry", style = MaterialTheme.typography.displayMediumEmphasized)
            Text(
                "Your work and your team, in one place.", Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(64.dp))
            failure?.let {
                Text(it, Modifier.padding(bottom = 16.dp), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            }
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                Button(
                    onClick = {
                        failure = null
                        if (BrowserSignIn.browser(context) != null) browser.launch(BrowserSignIn.url)
                        else failure = "Signing in with Google needs an up-to-date Chrome on this phone. Update Chrome, then try again."
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight),
                    enabled = !working,
                ) {
                    if (working) LoadingIndicator(Modifier.size(32.dp)) else Text("Continue with Google", style = MaterialTheme.typography.titleMediumEmphasized)
                }
                TextButton({ byEmail = true }, enabled = !working) { Text("Sign in with email") }
                Samples.signIn?.let { sample -> TextButton({ attempt { sample(app) } }, enabled = !working) { Text("Look around with sample data") } }
                Samples.clientSignIn?.let { sample -> TextButton({ attempt { sample(app) } }, enabled = !working) { Text("Look around as a client") } }
            }
        }
    }
    if (byEmail) EmailSignIn { byEmail = false }
}

@Composable
private fun EmailSignIn(onDismiss: () -> Unit) = FoundrySheet(onDismiss, "Sign in") {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (email.isBlank() || password.isEmpty() || working) return
        working = true
        failure = null
        scope.launch {
            try { app.signIn(email, password) } catch (error: ApiError) { failure = error.message } finally { working = false }
        }
    }

    Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            email, { email = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Username + ContentType.EmailAddress },
            label = { Text("Email") }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
            label = { Text("Password") }, singleLine = true,
            isError = failure != null, supportingText = failure?.let { { Text(it) } },
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton({ shown = !shown }) {
                    Icon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (shown) "Hide password" else "Show password")
                }
            },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
        )
        Button(::submit, Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight), enabled = email.isNotBlank() && password.isNotEmpty() && !working) {
            if (working) LoadingIndicator(Modifier.size(32.dp)) else Text("Sign in")
        }
    }
}

/**
 * Google sign-in through Foundry's own web sign-in, in Chrome's Auth Tab. The Auth Tab hands the
 * result straight back to the app that opened it, so no other app can claim the `foundry://` link
 * and take the token; an ordinary browser tab can't promise that, so it isn't used instead.
 */
object BrowserSignIn {
    const val SCHEME = "foundry"
    val url: Uri = Uri.parse("${FoundryApp.BASE_URL}api/auth/desktop/start")

    sealed interface Answer {
        data class Token(val token: String) : Answer
        data class Refused(val message: String) : Answer
        data object Closed : Answer
    }

    /** The browser to use: the person's own if it has the Auth Tab, else Chrome. */
    fun browser(context: Context): String? =
        listOfNotNull(CustomTabsClient.getPackageName(context, emptyList()), "com.android.chrome")
            .firstOrNull { CustomTabsClient.isAuthTabSupported(context, it) }

    /** `foundry://auth-callback#token=…` or `#error=…`. */
    fun read(uri: Uri?): Answer {
        if (uri == null) return Answer.Closed
        val answer = Uri.parse("foundry://x?${uri.encodedFragment.orEmpty()}")
        val token = answer.getQueryParameter("token")
        return when {
            uri.scheme != SCHEME || uri.host != "auth-callback" -> Answer.Closed
            !token.isNullOrEmpty() -> Answer.Token(token)
            answer.getQueryParameter("error") == "revoked" -> Answer.Refused("This account no longer has access to Foundry. Ask an admin to restore it.")
            else -> Answer.Refused("This Google account isn\u2019t a member of a business on Foundry.")
        }
    }
}
