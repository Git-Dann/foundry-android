package uk.co.gitwork.foundry.clients

import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.Developer
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.FullScreenDialog
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.pageBarColours

/**
 * Everyone who could work on this client, by name; choosing someone puts them on it from today.
 * Only this client changes: what else they're on is left alone.
 */
@Composable
internal fun AddDeveloper(model: ClientModel, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var people by remember { mutableStateOf<Loadable<List<Developer>>>(Loadable.Loading) }
    var words by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<Developer?>(null) }
    LaunchedEffect(Unit) { people = model.developers() }

    fun add(person: Developer) {
        adding = person.id
        scope.launch {
            failure = model.add(person)
            adding = null
            if (failure == null) onDismiss()
        }
    }

    val close = { if (adding == null) onDismiss() }
    FullScreenDialog(close) {
        val scroll = TopAppBarDefaults.pinnedScrollBehavior()
        Scaffold(
            Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = { Text("Add a developer", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(close) { Icon(Icons.Rounded.Close, "Close") } },
                    colors = pageBarColours(), scrollBehavior = scroll,
                )
            },
            containerColor = FoundryTheme.page,
        ) { padding ->
            LoadableContent(people, onRetry = { people = Loadable.Loading; scope.launch { people = model.developers() } }, Modifier.padding(padding)) { all ->
                val shown = all.filter { matches(words, it.name, it.primaryStack) }
                Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                    if (all.isNotEmpty()) FilterField(words, { words = it }, "Name or stack")
                    if (all.isEmpty()) EmptyState("Everyone\u2019s on it", "There\u2019s nobody left to add.")
                    else if (shown.isEmpty()) EmptyState("Nothing found", "Try a different word, or fewer of them.")
                    else LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                        group(shown, { it.id }) { person, position ->
                            GroupRow(
                                person.name, position = position, supporting = person.now, enabled = adding == null || adding == person.id,
                                leading = { Avatar(person.name, app.api.absoluteUrl(person.photoUrl), size = 48.dp) },
                                trailing = if (adding == person.id) { { LoadingIndicator(Modifier.size(32.dp)) } } else null,
                            ) { if (adding == null) asking = person }
                        }
                    }
                }
            }
        }
    }
    asking?.let { person ->
        ConfirmDialog("Add ${person.name}?", "They join this client from today, and can see its board and wiki.", "Add", destructive = false, onDismiss = { asking = null }) { asking = null; add(person) }
    }
    failure?.let { MessageDialog("Couldn\u2019t add them", it) { failure = null } }
}

/** What they work in, and who else they're on now. */
private val Developer.now: String
    get() {
        val names = currentClients.map { it.name }
        val on = when (names.size) {
            0 -> "Free"
            1 -> "On ${names[0]}"
            else -> "On ${names.dropLast(1).joinToString(", ")} and ${names.last()}"
        }
        return line(primaryStack, on)
    }
