package uk.co.gitwork.foundry.session

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.FoundryApp
import uk.co.gitwork.foundry.agenda.openOutside
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.ui.FoundrySheet

/**
 * The web's sign-in page: where two-factor is set up, and where someone who has lost their recovery
 * codes asks an admin to reset it.
 */
private const val WEB_SIGN_IN = "${FoundryApp.BASE_URL}login"

/** Email and password, then a code from their authenticator app for someone with two-factor sign-in. */
@Composable
internal fun EmailSignIn(onDismiss: () -> Unit) {
    val app = LocalApp.current
    FoundrySheet(onDismiss, if (app.codeStep == null) "Sign in" else "Two-factor sign-in") {
        val step = app.codeStep
        if (step == null) PasswordStep() else CodeStep(step)
    }
}

@Composable
private fun PasswordStep() {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<ApiError?>(null) }

    fun submit() {
        if (email.isBlank() || password.isEmpty() || working) return
        working = true
        failure = null
        scope.launch {
            try { app.signIn(email, password) } catch (error: ApiError) {
                if (error is ApiError.CodeNeeded) app.codeStep = AppModel.CodeStep(email, password, error.message) else failure = error
            } finally { working = false }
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
            isError = failure != null, supportingText = failure?.let { { Text(it.message) } },
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton({ shown = !shown }) {
                    Icon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (shown) "Hide password" else "Show password")
                }
            },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
        )
        // They have to set two-factor up first, so that's the thing to do, not trying again.
        if (failure is ApiError.TwoFactorSetup) {
            Button({ openOutside(context, WEB_SIGN_IN) }, Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight)) { Text("Set up on the web") }
            TextButton(::submit, Modifier.fillMaxWidth(), enabled = !working) { Text("Sign in") }
        } else {
            Button(::submit, Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight), enabled = email.isNotBlank() && password.isNotEmpty() && !working) {
                if (working) LoadingIndicator(Modifier.size(32.dp)) else Text("Sign in")
            }
        }
    }
}

/**
 * Sends what's typed, once: a code works a single time and tries are limited, so another go is
 * always the person's own.
 */
@Composable
private fun CodeStep(step: AppModel.CodeStep) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val field = remember { FocusRequester() }
    // Not saveable: the code is never written down anywhere.
    var code by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val sent = code.trim()
        if (sent.isEmpty() || working) return
        working = true
        failure = null
        scope.launch {
            try { app.signIn(step.email, step.password, sent) } catch (error: ApiError) {
                failure = error.message
                // Six digits are spent or out of date by now. A recovery code may only need a letter putting right.
                if (error is ApiError.CodeNeeded && sent.all(Char::isDigit)) code = ""
            } finally { working = false }
        }
    }

    LaunchedEffect(Unit) { field.requestFocus() }
    Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp)) {
        Text(step.asked, style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            code, { code = it },
            Modifier.fillMaxWidth().focusRequester(field).semantics { contentType = ContentType("2faAppOTPCode") + ContentType.SmsOtpCode },
            label = { Text("Code") }, singleLine = true, isError = failure != null,
            supportingText = {
                Column {
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text("Lost your phone? Type one of your recovery codes instead.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            // Not a number pad: a recovery code has letters in it.
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
        )
        Button(::submit, Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight), enabled = code.isNotBlank() && !working) {
            if (working) LoadingIndicator(Modifier.size(32.dp)) else Text("Verify")
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            TextButton({ app.codeStep = null }, enabled = !working) { Text("Use a different account") }
            TextButton({ openOutside(context, WEB_SIGN_IN) }) { Text("Lost your recovery codes too?") }
        }
    }
}

/**
 * [content], unless Foundry won't answer because two-factor sign-in isn't set up; then what to do
 * about it, over the top, so they come back to where they were. Coming back from the web checks
 * again by itself; the button is for someone who set it up on their computer.
 */
@Composable
fun TwoFactorGate(content: @Composable () -> Unit) {
    val app = LocalApp.current
    val covered = app.twoFactorSetup != null
    Box {
        // What's covered isn't read out either.
        Box(if (covered) Modifier.clearAndSetSemantics { } else Modifier) { content() }
        app.twoFactorSetup?.let { SetUpTwoFactor(it) }
    }
}

@Composable
private fun SetUpTwoFactor(message: String) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    // Nothing behind it can be gone back to until it's done.
    BackHandler { (context as? Activity)?.moveTaskToBack(true) }
    LifecycleResumeEffect(app) {
        val checked = scope.launch { app.refresh() }
        onPauseOrDispose { checked.cancel() }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.Shield, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Set up two-factor sign-in", style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
            Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Column(Modifier.widthIn(max = 420.dp).padding(top = 20.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Button({ openOutside(context, WEB_SIGN_IN) }, Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight)) {
                    Text("Set up on the web", style = MaterialTheme.typography.titleMediumEmphasized)
                }
                TextButton({ checking = true; scope.launch { app.refresh(); checking = false } }, enabled = !checking) { Text("I\u2019ve set it up") }
                TextButton(app::signOut) { Text("Sign out") }
            }
        }
    }
}
