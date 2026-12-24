package uk.co.gitwork.foundry.clients

import android.content.Context
import android.content.Intent
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.core.model.portalUrl
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.shell.DocumentRoute
import uk.co.gitwork.foundry.shell.LocalSharedTransition
import uk.co.gitwork.foundry.shell.Navigator
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.WikiRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.PageMargin

/** Whether prices show at all: the business's own switch, on top of what the server lets this person see. */
internal val AppModel.showMoney: Boolean get() = me?.showDevRates == true

internal fun AppModel.shareClient(client: ClientSummary, context: Context) = context.startActivity(
    Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, client.name)
            .putExtra(Intent.EXTRA_TEXT, api.baseUrl.portalUrl(client.slug).toString()), null,
    ),
)

/** A link on the client's page: over this page when the app has one for it, else on the web. */
internal fun AppModel.follow(href: String, title: String, client: ClientSummary, navigator: Navigator, context: Context) {
    when (val link = NotificationRoute.of(href)) {
        is NotificationRoute.Task -> navigator.open(TaskRoute(link.id, link.clientSlug, title))
        is NotificationRoute.Wiki -> navigator.open(WikiRoute(link.slug, link.section, client.name))
        is NotificationRoute.Document -> if (sees("proposals")) navigator.open(DocumentRoute(link.id, title)) else openWeb(context, href)
        // The page they're on.
        is NotificationRoute.Client -> Unit
        null -> openWeb(context, href)
        else -> navigator.open(link, context)
    }
}

/**
 * A card that grows into the page it opens. Side by side on a wide screen the card stays where it
 * is, so there it does nothing.
 */
@Composable
internal fun Modifier.grows(key: String, shape: Shape): Modifier = shared(key) {
    Modifier.sharedBounds(rememberSharedContentState(key), LocalNavAnimatedContentScope.current, clipInOverlayDuringTransition = OverlayClip(shape))
}

@Composable
internal fun Modifier.travels(key: String): Modifier =
    shared(key) { Modifier.sharedElement(rememberSharedContentState(key), LocalNavAnimatedContentScope.current) }

@Composable
private fun Modifier.shared(key: String, make: @Composable SharedTransitionScope.() -> Modifier): Modifier {
    if (calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2()).maxHorizontalPartitions > 1) return this
    return then(with(LocalSharedTransition.current) { make() })
}

/** Out past the margins of the grid or column this sits in, so a shelf runs to the screen's edge. */
internal fun Modifier.bleed(margin: Dp) = layout { measurable, constraints ->
    val extra = margin.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

/** The reader has made text large enough that things side by side have to stack. */
internal val isLargeText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.3f

/** Figures in even columns, however many there are: a row of up to three, else two by two. */
@Composable
internal fun Figures(figures: List<Figure>, modifier: Modifier = Modifier, track: Color = MaterialTheme.colorScheme.secondaryContainer) {
    val columns = if (isLargeText || figures.size == 4) 2 else 3
    Column(modifier, Arrangement.spacedBy(12.dp)) {
        figures.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { figure ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        Text(
                            figure.value, maxLines = 1, autoSize = TextAutoSize.StepBased(12.sp, MaterialTheme.typography.titleLargeEmphasized.fontSize),
                            style = MaterialTheme.typography.titleLargeEmphasized.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        )
                        Text(
                            figure.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            autoSize = TextAutoSize.StepBased(8.sp, MaterialTheme.typography.labelMedium.fontSize), style = MaterialTheme.typography.labelMedium,
                        )
                        figure.share?.let { share ->
                            LinearProgressIndicator(
                                { share }, Modifier.padding(top = 8.dp).widthIn(max = 160.dp).fillMaxWidth().clearAndSetSemantics {},
                                trackColor = track, drawStopIndicator = {},
                            )
                        }
                    }
                }
                if (figures.size > columns) repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A search box inside a page. Material's own search bar opens a page of results; this one narrows a list. */
@Composable
internal fun FilterField(text: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) = TextField(
    text, onChange,
    modifier.padding(horizontal = PageMargin, vertical = 8.dp).fillMaxWidth(),
    placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    leadingIcon = { Icon(Icons.Rounded.Search, null) },
    trailingIcon = if (text.isEmpty()) null else { { IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "Clear") } } },
    singleLine = true,
    shape = CircleShape,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    colors = TextFieldDefaults.colors(
        focusedContainerColor = FoundryTheme.card, unfocusedContainerColor = FoundryTheme.card,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    ),
)

/** A client's new name gives it a new address, so the pages open on the old one move with it. */
internal fun Navigator.renamed(from: String, to: ClientRoute) {
    val stack = stack(tab)
    val at = stack.indexOfLast { it is ClientRoute && it.slug == from }
    if (at >= 0) stack[at] = to
}
