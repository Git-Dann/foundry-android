package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.RowScope
import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.core.model.Brand
import uk.co.gitwork.foundry.ui.BrandMark
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.PictureSource
import uk.co.gitwork.foundry.ui.Pictures
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.rememberPictureSource
import uk.co.gitwork.foundry.ui.shareText

/** Any page of a client's wiki: in the client's colours, with the wiki read, however the page was reached. */
@Composable
fun WikiFrame(slug: String, name: String = "", page: @Composable (WikiModel, ClientWiki) -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val model = wikiModel(slug)
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.freshen() }
        onPauseOrDispose { reading.cancel() }
    }
    ClientTheme(model.name.ifEmpty { name }, app.api.absoluteUrl(model.logoUrl), model.brandColour) {
        ErrorSnackbar(model.error) { model.error = null }
        when (val state = model.state) {
            is Loadable.Ready -> page(model, state.value)
            is Loadable.Failed -> DetailPage("Wiki", navigator::back) { padding ->
                EmptyState("Couldn\u2019t load the wiki", state.error.message, Modifier.padding(padding), action = "Try again") { scope.launch { model.load() } }
            }
            Loadable.Loading -> DetailPage("Wiki", navigator::back) { LoadingState(Modifier.padding(it)) }
        }
    }
}

/** Keeps a half-filled form when the phone is turned. Nulls are written out, so one isn't read back as a default. */
internal inline fun <reified T> savedForm(): Saver<T, String> = Saver({ Json.encodeToString(serializer<T>(), it) }, { Json.decodeFromString(serializer<T>(), it) })

/** A page opened from a list, for something that has since gone. */
@Composable
fun GonePage(title: String) {
    DetailPage(title, LocalNavigator.current::back) { EmptyState("This isn\u2019t here any more.", modifier = Modifier.padding(it)) }
}

/** Words on a card across the page: a description, a summary, an answer. */
@Composable
fun TextCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.acrossPage(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = FoundryTheme.card),
    ) { Column(Modifier.padding(16.dp), content = content) }
}

/** A page to read: its text, then who last touched it. */
@Composable
fun ReaderPage(title: String, markdown: String, footnote: String?, url: String?, folds: Boolean = false, more: @Composable RowScope.() -> Unit = {}) {
    DetailPage(title.ifBlank { "Untitled" }, LocalNavigator.current::back, actions = { if (url != null) ShareButton(url, title); more() }) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = PageMargin + 8.dp, vertical = 8.dp)) {
                val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                if (markdown.isBlank()) Text("Nothing written on this page yet.", color = quiet)
                else MarkdownText(markdown, folds = folds)
                if (footnote != null) Text(footnote, Modifier.padding(vertical = 24.dp), color = quiet, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun ShareButton(url: String, title: String) {
    val context = LocalContext.current
    IconButton({ shareText(context, url, title) }) { Icon(Icons.Rounded.Share, "Share") }
}

/** A link: tap to open it, long press to copy or share it. */
@Composable
fun LinkRow(title: String, address: String, position: RowPosition = RowPosition.Only, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val more = linkActions(title, address)
    Box(modifier) {
        GroupRow(
            title, position = position, supporting = hostOf(address), leading = Brand.of(address)?.let { brand -> { BrandMark(brand) } }, trailing = { WebArrow() },
            onLongClick = { menu = true }, onLongClickLabel = "More actions",
        ) { openWeb(context, address) }
        ActionMenu(menu, { menu = false }, more)
    }
}

/** What else can be done with a link. */
@Composable
fun linkActions(title: String, address: String): List<MenuAction> {
    val context = LocalContext.current
    val copy = rememberCopy()
    return listOf(
        MenuAction("Copy link", Icons.Rounded.ContentCopy) { copy(title, address) },
        MenuAction("Share", Icons.Rounded.Share) { shareText(context, address, title) },
    )
}

/** It leaves the app. */
@Composable
fun WebArrow() = Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Opens on the web", tint = MaterialTheme.colorScheme.onSurfaceVariant)

/** Android says "Copied" itself. */
@Composable
fun rememberCopy(): (label: String, text: String) -> Unit {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    return { label, text -> scope.launch { clipboard.setClipEntry(ClipData.newPlainText(label, text).toClipEntry()) } }
}

/**
 * A page's list: pull to read it again, or what would be here when there's nothing. With [button],
 * the last row clears the one that floats over it.
 */
@Composable
fun WikiList(
    padding: PaddingValues,
    refresh: suspend () -> Unit,
    button: Boolean = false,
    empty: Pair<String, String>? = null,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) = Refreshable(refresh) {
    if (empty != null) EmptyState(empty.first, empty.second, Modifier.padding(padding))
    else LazyColumn(
        // Clear of a camera or the navigation bar at the side, too.
        Modifier.fillMaxSize().padding(start = padding.calculateStartPadding(LocalLayoutDirection.current), end = padding.calculateEndPadding(LocalLayoutDirection.current)), state,
        PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + if (button) 96.dp else 24.dp), content = content,
    )
}

/** The short fact at the end of a row. */
@Composable
fun RowValue(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) = Text(text, modifier, color, style = MaterialTheme.typography.bodyMedium)

/** Where a thing stands, in colour when that matters, then the quieter facts about it. */
@Composable
fun StatusLine(status: String?, colour: Color, vararg rest: String?, lines: Int = 2) = Text(
    buildAnnotatedString {
        if (status != null) withStyle(SpanStyle(colour)) { append(status) }
        val quiet = rest.filter { !it.isNullOrBlank() }.joinToString(" \u00B7 ")
        if (status != null && quiet.isNotEmpty()) append(" \u00B7 ")
        append(quiet)
    },
    maxLines = lines, overflow = TextOverflow.Ellipsis,
)

/** Rows folded behind their count until asked for. */
@Composable
fun FoldRow(title: String, open: Boolean, position: RowPosition = RowPosition.Only, modifier: Modifier = Modifier, onToggle: () -> Unit) = GroupRow(
    title, modifier.semantics { stateDescription = if (open) "Open" else "Closed" }, position,
    trailing = { Icon(Icons.Rounded.ExpandMore, null, Modifier.rotate(if (open) 180f else 0f)) }, onClick = onToggle,
)

/** One picture, taken or chosen, made small enough to send. */
@Composable
fun rememberPicturePicker(onProblem: (String) -> Unit, onPick: (ByteArray) -> Unit): PictureSource {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return rememberPictureSource { uri ->
        scope.launch { Pictures.jpeg(context, uri)?.let(onPick) ?: onProblem("That picture couldn\u2019t be read. Try another.") }
    }
}

/** Which of a list to show, one at a time. */
@Composable
fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) =
    LazyRow(Modifier.padding(bottom = 8.dp), contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { FilterChip(it == selected, { onSelect(it) }, { Text(label(it)) }) }
    }
