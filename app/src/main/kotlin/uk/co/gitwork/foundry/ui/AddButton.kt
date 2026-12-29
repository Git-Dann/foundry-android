package uk.co.gitwork.foundry.ui

import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

// Both in primary: a dark brand's container colour can't be seen on a dark page.

/** The page's one way to add something. */
@Composable
fun AddButton(label: String, icon: ImageVector = Icons.Rounded.Add, onClick: () -> Unit) =
    SmallExtendedFloatingActionButton(
        { Text(label) }, { Icon(icon, label) }, onClick, expanded = LocalAddLabel.current?.shown ?: true, containerColor = MaterialTheme.colorScheme.primary,
    )

/** An add button's words, put away while you're reading down the page and back as you turn round. */
class AddLabel : NestedScrollConnection {
    var shown by mutableStateOf(true)
        private set

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y < -1f) shown = false else if (available.y > 1f) shown = true
        return Offset.Zero
    }
}

val LocalAddLabel = staticCompositionLocalOf<AddLabel?> { null }

class AddChoice(val label: String, val icon: ImageVector, val run: () -> Unit)

/** The same, where a page can add several things; with only one to offer it's a plain [AddButton]. */
@Composable
fun AddMenu(choices: List<AddChoice>) {
    choices.singleOrNull()?.let { return AddButton(it.label, it.icon, it.run) }
    if (choices.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    BackHandler(open) { open = false }
    val colours = MaterialTheme.colorScheme
    FloatingActionButtonMenu(
        open, modifier = Modifier.offset(16.dp, 16.dp), // It brings a margin of its own; the page already gives one.
        button = {
            ToggleFloatingActionButton(
                open, { open = it }, Modifier.semantics { stateDescription = if (open) "Open" else "Closed"; contentDescription = "New" },
                containerColor = { colours.primary },
            ) {
                val icon = rememberVectorPainter(if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add)
                Icon(icon, null, Modifier.animateIcon({ checkedProgress }, color = { colours.onPrimary }))
            }
        },
    ) {
        choices.forEach { FloatingActionButtonMenuItem({ open = false; it.run() }, { Text(it.label) }, { Icon(it.icon, null) }, containerColor = colours.primary) }
    }
}
