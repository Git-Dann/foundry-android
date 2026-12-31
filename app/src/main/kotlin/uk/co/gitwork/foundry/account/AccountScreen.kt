package uk.co.gitwork.foundry.account

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.BuildConfig
import uk.co.gitwork.foundry.atlas.AtlasMapCard
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.MyPublicProfile
import uk.co.gitwork.foundry.core.model.PublicProfileApi
import uk.co.gitwork.foundry.core.model.accountSettingsUrl
import uk.co.gitwork.foundry.core.model.publicProfileUrl
import uk.co.gitwork.foundry.lock.lockSettings
import uk.co.gitwork.foundry.notes.RecordingSettingsSheet
import uk.co.gitwork.foundry.notifications.rememberNotificationAccess
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.BackstageRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.header

/** You: your card to share, your business, how the app looks and tells you things, and signing out. */
@Composable
fun AccountScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notifications = rememberNotificationAccess()
    val useWallpaper by app.prefs.useWallpaper.collectAsStateWithLifecycle(false)
    var profile by remember { mutableStateOf<MyPublicProfile?>(null) }
    var showingMeetingCard by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    var showingExtras by remember { mutableStateOf(false) }
    var showingRecordings by remember { mutableStateOf(false) }
    // What would be left behind on this phone, for the person deciding whether to sign out.
    val unsent by remember { app.recordings.store.recordings.map { all -> all.count { it.owner == app.recordings.owner && !it.finished } } }.collectAsStateWithLifecycle(0)

    LaunchedEffect(Unit) {
        profile = app.api.cached(PublicProfileApi.mine())
        // No staff record, or an older server: the card stays away.
        try { profile = app.api.send(PublicProfileApi.mine()) } catch (_: ApiError) { }
    }

    DetailPage("Account", onBack) { padding ->
        LazyColumn(contentPadding = padding) {
            item { Header() }
            item {
                // The two places to go from here. Backstage is in the app; the web isn't.
                Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    if (app.canUseBackstage) Door("Backstage", Icons.Rounded.BeachAccess) { navigator.open(BackstageRoute(), Tab.HOME) }
                    Door("Foundry web", Icons.Rounded.Language) { openWeb(context, "/app") }
                }
            }
            if (app.canUseAtlas) item("atlas") { AtlasMapCard() }
            profile?.let { card ->
                header("Your card")
                if (card.isShareable) item { ShareCard(card) } else {
                    item { GroupRow("Set up your card", supporting = "Your public page is off. Switch it on in Foundry on the web to share it from here.") { openWeb(context, app.api.accountSettingsUrl) } }
                }
            }
            if (app.me?.workspace?.isGitwork == true) item {
                GroupRow("Meeting card", Modifier.padding(top = 8.dp), supporting = "A code that books a meeting with Gitwork") { showingMeetingCard = true }
            }
            header("This phone")
            val phoneRows = if (app.isInternal) 4 else 2
            item {
                SwitchRow("Notifications", notifications.isOn, RowPosition(0, phoneRows), supporting = "Only what\u2019s for you. Everything else waits in Foundry.") { notifications.change() }
                SwitchRow("Match my wallpaper", useWallpaper, RowPosition(1, phoneRows), supporting = "Use your phone\u2019s colours instead of ${app.me?.workspace?.name ?: "Foundry"}\u2019s") { on -> scope.launch { app.prefs.set(Prefs.WALLPAPER, on) } }
                if (app.isInternal) {
                    GroupRow("Widgets and tiles", position = RowPosition(2, phoneRows), supporting = "Foundry on your home screen and in Quick Settings") { showingExtras = true }
                    GroupRow("Recordings", position = RowPosition(3, phoneRows), supporting = "Uploads and transcripts") { showingRecordings = true }
                }
            }
            lockSettings()
            item { GroupRow("Sign out", Modifier.padding(top = 24.dp)) { signingOut = true } }
            item { GroupNote("Foundry ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Modifier.padding(bottom = 24.dp)) }
        }
    }
    if (showingMeetingCard) MeetingCardSheet { showingMeetingCard = false }
    if (showingExtras) PhoneExtrasSheet { showingExtras = false }
    if (showingRecordings) RecordingSettingsSheet { showingRecordings = false }
    if (signingOut) ConfirmDialog(
        "Sign out of Foundry?",
        when (unsent) {
            0 -> null
            1 -> "One recording hasn\u2019t reached Foundry yet. It stays on this phone, and carries on when you sign back in."
            else -> "$unsent recordings haven\u2019t reached Foundry yet. They stay on this phone, and carry on when you sign back in."
        },
        confirm = "Sign out", onDismiss = { signingOut = false }) { app.signOut() }
}

@Composable
private fun Header() {
    val app = LocalApp.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Avatar(app.name, app.api.absoluteUrl(app.me?.avatarUrl), Modifier.padding(bottom = 8.dp), size = 96.dp)
        Text(app.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
        app.user?.email?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        app.me?.let { Text("${it.roleLabel}, ${it.workspace.name}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** One of the places to go from the top of the page: Material's outlined button, its own for a pair of equal, secondary actions. */
@Composable
private fun RowScope.Door(title: String, icon: ImageVector, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.weight(1f).fillMaxHeight(), contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
        Icon(icon, null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
        Text(title)
    }

@Composable
private fun ShareCard(profile: MyPublicProfile) {
    val app = LocalApp.current
    val context = LocalContext.current
    val address = app.api.publicProfileUrl(profile.slug)
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        QrCode(address, "QR code for your public page")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ share(context, profile.preview.name, profile.headline.ifEmpty { profile.preview.company }, address) }) { Text("Share card") }
            FilledTonalButton({ openWeb(context, address) }) { Text("Open my page") }
        }
        Text(
            "Anyone who scans the code opens your public page.", textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MeetingCardSheet(onDismiss: () -> Unit) = FoundrySheet(onDismiss, "Book a meeting") {
    val context = LocalContext.current
    val address = remember { MeetingCard.address(context) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        if (address != null) {
            Box { QrCode(address, "QR code to book a meeting") }
            Text("Scan to book 30 minutes with Gitwork.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ share(context, "Gitwork", "Book a 30-minute meeting", address) }) { Text("Share link") }
                if (remember { MeetingCard.canAddToWallet(context) }) FilledTonalButton({ MeetingCard.addToWallet(context) }) { Text("Add to wallet") }
            }
        }
    }
}

private fun share(context: Context, title: String, text: String, address: String) = context.startActivity(
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, "$text\n$address"), null),
)
