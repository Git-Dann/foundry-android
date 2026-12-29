package uk.co.gitwork.foundry.welcome

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.FoundryTheme

// Small pieces of the app for the welcome. Every name is invented.

@Composable
private fun Piece(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    ElevatedCard(modifier, elevation = CardDefaults.elevatedCardElevation(4.dp)) { Column(Modifier.padding(16.dp), content = content) }

@Composable
internal fun DayArt() = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Figure("2", "Overdue"); Figure("5", "In progress") }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Figure("3", "Needs you"); Figure("4", "Due today") }
}

@Composable
private fun Figure(value: String, label: String) = Piece(Modifier.width(124.dp)) {
    Text(value, style = FoundryTheme.figure)
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

@Composable
internal fun BoardArt() = Box(Modifier.size(280.dp), Alignment.Center) {
    TaskPiece("Order history pagination", "Thursday", "Amara Okafor", -4f, (-20).dp, (-88).dp)
    TaskPiece("Checkout fails on saved cards", "Today", "Priya Shah", 3f, 18.dp, 0.dp)
    TaskPiece("Gift card balance check", "Friday", "Tom Ellery", -2f, (-10).dp, 88.dp)
}

@Composable
private fun TaskPiece(title: String, due: String, who: String, tilt: Float, x: Dp, y: Dp) = Piece(Modifier.offset(x, y).rotate(tilt).width(232.dp)) {
    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Avatar(who, null, size = 24.dp)
        Text(due, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ClientsArt() = Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val clients = listOf("Harbour Health" to "#0F766E", "Northwind Outdoors" to "#B45309", "Juniper Studio" to "#7C3AED", "Tidewater" to "#1D4ED8", "Orchard Lane" to "#BE123C")
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { clients.take(2).forEach { (name, colour) -> ClientMark(name, null, colour, size = 80.dp) } }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { clients.drop(2).forEach { (name, colour) -> ClientMark(name, null, colour, size = 72.dp) } }
}

@Composable
internal fun DispatchArt() = Column(Modifier.width(272.dp), Arrangement.spacedBy(12.dp)) {
    Surface(Modifier.align(Alignment.End), MaterialTheme.shapes.extraLarge, MaterialTheme.colorScheme.primary) {
        Text("What\u2019s holding up Harbour Health?", Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.bodyMedium)
    }
    Piece {
        Text("Two cards are waiting for their sign-off. The booking fix is ready to go once they\u2019ve looked.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun LoopArt() = Column(Modifier.width(280.dp), Arrangement.spacedBy(12.dp)) {
    Notice("Priya mentioned you", "Can you check the checkout wording?")
    Notice("Harbour Health replied", "That\u2019s perfect, thank you.")
}

@Composable
private fun Notice(title: String, text: String) = Piece(Modifier.fillMaxWidth()) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Notifications, null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// A client's own.

@Composable
internal fun ReplyArt() = Column(Modifier.width(280.dp), Arrangement.spacedBy(12.dp)) {
    Notice("Priya replied to you", "That\u2019s fixed. Have another look?")
}

@Composable
internal fun ProjectArt() = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Figure("2", "To check"); Figure("6", "In progress") }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Figure("1", "Needs you"); Figure("14", "Done") }
}

@Composable
internal fun RequestArt() = Column(Modifier.width(272.dp), Arrangement.spacedBy(12.dp)) {
    Surface(Modifier.align(Alignment.End), MaterialTheme.shapes.extraLarge, MaterialTheme.colorScheme.primary) {
        Text("The basket forgets my address.", Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.bodyMedium)
    }
    Piece {
        Avatar("Priya Shah", null, size = 24.dp)
        Text("Found it. The fix is in the next release.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ApproveArt() = Piece(Modifier.width(280.dp)) {
    Text("Gift card balance check", style = MaterialTheme.typography.titleMedium)
    Text("Ready for you to check", Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
        Button({}) { Text("Approve") }
        OutlinedButton({}) { Text("Not yet") }
    }
}
