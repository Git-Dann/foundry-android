package uk.co.gitwork.foundry.widgets

import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.components.FilledButton
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.components.TitleBar
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.shell.AppRequest
import java.time.Duration
import java.time.Instant

/** What was kept, read again whenever there's something new while the widget is awake. */
@Composable
internal fun <T> kept(first: WidgetState<T>, read: suspend () -> WidgetState<T>): WidgetState<T> {
    val turn by Widgets.turn.collectAsState()
    return produceState(first, turn) { value = read() }.value
}

/** Google's own widget shape: the page, a title with the app's mark, and one button. */
@Composable
internal fun <T> WidgetFrame(
    title: String, open: Intent, state: WidgetState<T>, @DrawableRes icon: Int = R.drawable.glyph_refresh, does: String = "Refresh",
    onIcon: Action = actionRunCallback<RefreshPressed>(), content: @Composable (T, Instant) -> Unit,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isWide = size.width >= 180.dp
    Scaffold(
        // On a small widget with large text the words matter more than the name.
        titleBar = if (hasLargeText() && size.height < 160.dp) null else ({
            TitleBar(
                ImageProvider(R.drawable.ic_notification), title, modifier = GlanceModifier.clickable(actionStartActivity(open)),
                iconColor = GlanceTheme.colors.primary, textColor = GlanceTheme.colors.onSurface,
                actions = { if (isWide && state is WidgetState.Ready) CircleIconButton(ImageProvider(icon), does, onIcon, backgroundColor = null, contentColor = GlanceTheme.colors.onSurfaceVariant) },
            )
        }),
        modifier = if (hasLargeText() && size.height < 160.dp) GlanceModifier.padding(top = 12.dp) else GlanceModifier,
        horizontalPadding = 12.dp,
    ) {
        when (state) {
            WidgetState.SignedOut -> Note("Sign in to see your work here", "Sign in", actionStartActivity(open))
            is WidgetState.NotForYou -> Note(state.why)
            WidgetState.Loading -> Note("Open Foundry to fill this in", "Open", actionStartActivity(context.packageManager.getLaunchIntentForPackage(context.packageName) ?: open))
            is WidgetState.Failed -> Note(state.why, "Try again", actionRunCallback<RefreshPressed>())
            is WidgetState.Ready -> content(state.value, state.readAt)
        }
    }
}

/** A line in the middle, and what to do about it. */
@Composable
internal fun Note(text: String, button: String? = null, onPress: Action? = null, @DrawableRes icon: Int? = null) {
    val isTall = LocalSize.current.height >= 160.dp
    Column(GlanceModifier.fillMaxSize().padding(bottom = 12.dp), Alignment.CenterVertically, Alignment.CenterHorizontally) {
        if (icon != null && isTall) {
            Image(ImageProvider(icon), null, GlanceModifier.size(32.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.primary))
            Spacer(GlanceModifier.height(8.dp))
        }
        Text(text, style = body(GlanceTheme.colors.onSurfaceVariant).copy(textAlign = TextAlign.Center), maxLines = 3)
        if (button != null && onPress != null && isTall) {
            Spacer(GlanceModifier.height(12.dp))
            FilledButton(button, onPress)
        }
    }
}

/** One thing in a list, on its own surface with a gap below. */
@Composable
internal fun Card(onPress: Action, modifier: GlanceModifier = GlanceModifier, says: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Box(GlanceModifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Column(
            GlanceModifier.fillMaxWidth().background(GlanceTheme.colors.surface).cornerRadius(16.dp).clickable(onPress)
                .then(if (says == null) GlanceModifier else GlanceModifier.semantics { contentDescription = says })
                .padding(horizontal = 12.dp, vertical = 10.dp).then(modifier),
            content = content,
        )
    }
}

@Composable
internal fun Title(text: String, modifier: GlanceModifier = GlanceModifier, lines: Int = 2) =
    Text(text, modifier, TextStyle(GlanceTheme.colors.onSurface, 14.sp, FontWeight.Medium), maxLines = lines)

@Composable
internal fun Supporting(text: String, modifier: GlanceModifier = GlanceModifier, colour: ColorProvider = GlanceTheme.colors.onSurfaceVariant, lines: Int = 1) =
    Text(text, modifier, TextStyle(colour, 12.sp), maxLines = lines)

internal fun body(colour: ColorProvider) = TextStyle(colour, 14.sp)

/** Said only when what's showing may be out of date: the phone was offline, or Foundry couldn't be reached. */
@Composable
internal fun AsOf(readAt: Instant) {
    if (!isOld(readAt)) return
    Supporting("Updated ${Dates.dayAndTime(readAt).replaceFirstChar(Char::lowercase)}", GlanceModifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp))
}

/** Android asks every half hour; one missed is normal, three isn't. */
internal fun isOld(readAt: Instant) = Duration.between(readAt, Instant.now()) > Duration.ofMinutes(90)

@Composable
internal fun hasLargeText() = LocalContext.current.resources.configuration.fontScale > 1.3f

/** Its own page in the app when it has one, or the list it's on. */
@Composable
internal fun openPath(path: String, otherwise: Intent): Action {
    val context = LocalContext.current
    val opens = NotificationRoute.of(path)?.isNative == true
    return actionStartActivity(if (opens) AppRequest.open(context, path) else otherwise)
}
