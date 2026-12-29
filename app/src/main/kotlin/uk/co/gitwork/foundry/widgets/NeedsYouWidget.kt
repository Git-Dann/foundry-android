package uk.co.gitwork.foundry.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.components.FilledButton
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.NeedsYou
import uk.co.gitwork.foundry.core.model.NeedsYouAction
import uk.co.gitwork.foundry.core.model.NeedsYouApi
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.shell.AppRequest
import java.time.Instant

class NeedsYouReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = NeedsYouWidget()
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        Widgets.refresh(context)
    }
}

/** What one tap can do. Dismissing can't be taken back from here, and an update needs words: both open the app. */
internal val NeedsYouItem.widgetAction: NeedsYouAction? get() = primaryAction?.takeIf { it.isPrimary }

class NeedsYouWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(180.dp, 150.dp), DpSize(220.dp, 180.dp), DpSize(300.dp, 200.dp)))
    override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(300.dp, 200.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        suspend fun read() = Widgets.read(context, WidgetKind.NEEDS_YOU) { Widgets.kept(context, NeedsYouApi.inbox()) }
        val first = read()
        provideContent { GlanceTheme { NeedsYouContent(kept(first, ::read), Widgets.steps.collectAsState().value) } }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) =
        provideContent { GlanceTheme { NeedsYouContent(WidgetState.Ready(Invented.needsYou, Instant.now())) } }
}

@Composable
internal fun NeedsYouContent(state: WidgetState<NeedsYou>, steps: Map<String, WidgetStep> = emptyMap()) {
    val context = LocalContext.current
    WidgetFrame("Needs you", AppRequest.needsYou(context), state) { inbox, readAt ->
        when {
            inbox.isAllClear -> Note("Nothing needs you", icon = R.drawable.glyph_check_circle)
            // Some of it couldn't be read, so it never says all clear.
            inbox.open.isEmpty() -> Note("Couldn\u2019t check ${inbox.failed.joinToString(", ")}")
            else -> LazyColumn {
                items(inbox.open.take(MOST), { it.id.hashCode().toLong() }) { NeedsYouRow(it, steps[it.id]) }
                item { AsOf(readAt) }
            }
        }
    }
}

/** A widget is a glance: the rest are a tap away. */
private const val MOST = 12

@Composable
private fun NeedsYouRow(item: NeedsYouItem, step: WidgetStep?) {
    val action = item.widgetAction
    val isWide = LocalSize.current.width >= 300.dp && !hasLargeText()
    val button: @Composable () -> Unit = {
        if (action != null) FilledButton(
            if (step is WidgetStep.Working) "Sending\u2026" else action.title,
            actionRunCallback<NeedsYouPressed>(actionParametersOf(pressed to item.id)), enabled = step !is WidgetStep.Working,
        )
    }
    Card(openPath(item.href, AppRequest.needsYou(LocalContext.current))) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight()) {
                Title(item.title)
                if (step is WidgetStep.Failed) Supporting(step.why, colour = GlanceTheme.colors.error, lines = 2)
                else Supporting(listOfNotNull(item.clientName, item.since?.let { Dates.ago(it) }).joinToString(" \u00B7 ").ifEmpty { item.detail })
            }
            if (isWide && action != null) { Spacer(GlanceModifier.width(12.dp)); button() }
        }
        if (!isWide && action != null) { Spacer(GlanceModifier.height(8.dp)); button() }
    }
}
