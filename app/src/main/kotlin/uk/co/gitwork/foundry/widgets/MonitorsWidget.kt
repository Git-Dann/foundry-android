package uk.co.gitwork.foundry.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.MonitorBoard
import uk.co.gitwork.foundry.core.model.MonitorBoard.State
import uk.co.gitwork.foundry.core.model.MonitorsApi
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.monitors.title
import uk.co.gitwork.foundry.shell.AppRequest
import java.time.Instant

class MonitorsReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = MonitorsWidget()
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        Widgets.refresh(context)
    }
}

class MonitorsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(130.dp, 100.dp), DpSize(220.dp, 100.dp), DpSize(220.dp, 180.dp)))
    override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(220.dp, 180.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        suspend fun read() = Widgets.read(context, WidgetKind.MONITORS) { Widgets.kept(context, MonitorsApi.board()) }
        val first = read()
        provideContent { GlanceTheme { MonitorsContent(kept(first, ::read)) } }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) =
        provideContent { GlanceTheme { MonitorsContent(WidgetState.Ready(Invented.monitors, Instant.now())) } }
}

@Composable
internal fun MonitorsContent(state: WidgetState<MonitorBoard>) {
    val context = LocalContext.current
    val isTall = LocalSize.current.height >= 160.dp
    WidgetFrame("Monitors", AppRequest.monitors(context), state) { board, readAt ->
        if (!isTall) Column(GlanceModifier.padding(start = 4.dp)) { Headline(board, readAt.takeIf { isOld(it) }) }
        else LazyColumn {
            item { Column(GlanceModifier.padding(start = 4.dp, bottom = 12.dp)) { Headline(board, readAt) } }
            items(board.monitored, { it.clientId.hashCode().toLong() }) { ClientRow(it) }
        }
    }
}

@Composable
private fun Headline(board: MonitorBoard, readAt: Instant?) {
    val headline = board.headline
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        headline.state?.let { Mark(it, 28); Spacer(GlanceModifier.width(12.dp)) }
        Column(GlanceModifier.defaultWeight()) {
            Text(headline.text, style = TextStyle(GlanceTheme.colors.onSurface, 16.sp, FontWeight.Medium), maxLines = 2)
            if (readAt != null) Supporting("Checked ${Dates.dayAndTime(readAt).replaceFirstChar(Char::lowercase)}")
        }
    }
}

@Composable
private fun ClientRow(client: MonitorBoard.Client) {
    val worst = client.worst ?: State.PENDING
    val poor = client.monitors.filter { it.state != State.UP }.maxByOrNull { it.state }
    Card(actionStartActivity(AppRequest.monitors(LocalContext.current)), says = "${client.name}: ${worst.title}") {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight()) {
                Title(client.name, lines = 1)
                if (poor != null) Supporting("${poor.name}: ${poor.state.title.replaceFirstChar(Char::lowercase)}")
            }
            Spacer(GlanceModifier.width(12.dp))
            Mark(worst, 20)
        }
    }
}

/** A shape as well as a colour, so the state reads without colour. */
@Composable
private fun Mark(state: State, size: Int) = Image(
    ImageProvider(state.glyph), null, GlanceModifier.size(size.dp), colorFilter = ColorFilter.tint(state.colour),
)

private val State.glyph: Int @DrawableRes get() = when (this) {
    State.UP -> R.drawable.glyph_check_circle
    State.PENDING, State.STALE -> R.drawable.glyph_schedule
    State.SLOW, State.FLAKY -> R.drawable.glyph_warning
    State.DOWN -> R.drawable.glyph_error
}

/** The app's own severity colours. Material has no success or warning role. */
private val State.colour: ColorProvider @Composable get() = when (this) {
    State.UP -> ColorProvider(day = Color(0xFF15803D), night = Color(0xFF4ADE80))
    State.PENDING, State.STALE -> GlanceTheme.colors.onSurfaceVariant
    State.SLOW, State.FLAKY -> ColorProvider(day = Color(0xFFAD4E07), night = Color(0xFFFBBF24))
    State.DOWN -> ColorProvider(day = Color(0xFFCF2020), night = Color(0xFFF87171))
}
