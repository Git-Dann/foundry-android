package uk.co.gitwork.foundry.account

import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.tiles.QuickTile
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.widgets.WidgetKind
import uk.co.gitwork.foundry.widgets.Widgets

/** Foundry outside the app: each row has Android offer to put it there. */
@Composable
internal fun PhoneExtrasSheet(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    val me = app.me ?: return
    val widgets = if (Widgets.canPin(context)) WidgetKind.entries.filter { it.isFor(me) } else emptyList()
    // Before Android 13 a tile can only be added by hand, from the panel's own pencil.
    val tiles = if (Build.VERSION.SDK_INT >= 33) QuickTile.entries.filter { it.isFor(me) } else emptyList()
    FoundrySheet(onDismiss, "Widgets and tiles") { close ->
        if (widgets.isNotEmpty()) SectionHeader("Home screen")
        widgets.forEachIndexed { index, kind ->
            GroupRow(kind.title, position = RowPosition(index, widgets.size), supporting = kind.about, trailing = { Icon(Icons.Rounded.Add, null) }) {
                // Drawing its preview takes longer than this sheet takes to close.
                context.foundry.scope.launch { Widgets.pin(context.applicationContext, kind) }
                close()
            }
        }
        if (tiles.isNotEmpty() && Build.VERSION.SDK_INT >= 33) {
            SectionHeader("Quick Settings")
            tiles.forEachIndexed { index, tile ->
                GroupRow(tile.title, position = RowPosition(index, tiles.size), leading = { Icon(painterResource(tile.icon), null) }, trailing = { Icon(Icons.Rounded.Add, null) }) { tile.add(context); close() }
            }
        }
        if (widgets.isEmpty() && tiles.isEmpty()) GroupRow("Add these from your home screen", supporting = "Press and hold an empty space, then choose Widgets")
    }
}
