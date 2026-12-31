package uk.co.gitwork.foundry.portal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.co.gitwork.foundry.BuildConfig
import uk.co.gitwork.foundry.core.api.PortalSession
import uk.co.gitwork.foundry.notifications.Push
import uk.co.gitwork.foundry.notifications.rememberNotificationAccess
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.lock.lockSettings
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.pageBarColours
import uk.co.gitwork.foundry.wiki.WikiModel

/** Which wiki, the same one on the web, and signing out. */
@Composable
fun PortalAccount(model: WikiModel) {
    val app = LocalApp.current
    val context = LocalContext.current
    val session = app.portalSession ?: return
    var signingOut by remember { mutableStateOf(false) }
    val notifications = rememberNotificationAccess()
    val pushed by remember { Push.on(context) }.collectAsStateWithLifecycle()
    DetailPage("Account", LocalNavigator.current::back) { padding ->
        LazyColumn(contentPadding = padding) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    ClientMark(model.name, app.api.absoluteUrl(model.logoUrl), model.brandColour, Modifier.padding(bottom = 8.dp), size = 96.dp)
                    Text(model.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
                    Text(session.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                val several = session.wikis.size > 1
                if (several) ChoiceRow("Wiki", session.wiki, session.wikis, { it?.name.orEmpty() }, RowPosition(0, 2)) { app.choose(it) }
                GroupRow("Open on the web", position = if (several) RowPosition(1, 2) else RowPosition.Only) { openWeb(context, model.webUrl()) }
            }
            if (pushed) item {
                SwitchRow("Notifications", notifications.isOn, supporting = "When the team replies to you, or something\u2019s ready to look at.") { notifications.change() }
            }
            lockSettings()
            item { GroupRow("Sign out", Modifier.padding(top = 24.dp)) { signingOut = true } }
            item { GroupNote("Foundry ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Modifier.padding(bottom = 24.dp)) }
        }
    }
    if (signingOut) SignOut { signingOut = false }
}

@Composable
private fun SignOut(onDismiss: () -> Unit) {
    val app = LocalApp.current
    ConfirmDialog("Sign out of Foundry?", null, confirm = "Sign out", onDismiss = onDismiss) { app.signOut() }
}

/** For someone whose email opens more than one. */
@Composable
fun WikiChooser(session: PortalSession) {
    val app = LocalApp.current
    var signingOut by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { MediumFlexibleTopAppBar(title = { Text("Your wikis") }, colors = pageBarColours(), actions = { TextButton({ signingOut = true }) { Text("Sign out") } }) },
        containerColor = FoundryTheme.page,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            group(session.wikis, { it.token }) { wiki, position ->
                GroupRow(wiki.name, position = position, leading = { ClientMark(wiki.name, null, null, size = 48.dp) }) { app.choose(wiki) }
            }
        }
    }
    if (signingOut) SignOut { signingOut = false }
}
