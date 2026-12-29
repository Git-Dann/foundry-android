package uk.co.gitwork.foundry

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.view.ViewGroup
import android.widget.ListView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.descendants
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.shadows.ShadowLooper
import uk.co.gitwork.foundry.core.model.MonitorBoard
import uk.co.gitwork.foundry.core.model.NeedsYou
import uk.co.gitwork.foundry.widgets.Invented
import uk.co.gitwork.foundry.widgets.MonitorsContent
import uk.co.gitwork.foundry.widgets.NeedsYouContent
import uk.co.gitwork.foundry.widgets.Today
import uk.co.gitwork.foundry.widgets.TodayContent
import uk.co.gitwork.foundry.widgets.WidgetState
import uk.co.gitwork.foundry.widgets.WidgetStep
import java.time.Duration
import java.time.Instant

/** The widgets as a launcher draws them: composed to RemoteViews, then inflated on a home screen. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class WidgetShots(private val look: Look) : ScreenshotTest(look) {
    private val small = DpSize(160.dp, 110.dp)
    private val medium = DpSize(280.dp, 270.dp)
    private val wide = DpSize(370.dp, 260.dp)

    private fun home(name: String, vararg widgets: Pair<DpSize, @Composable () -> Unit>) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val drawn = widgets.map { (size, content) ->
            // Composed off the main thread, which is kept turning for the frames it waits on.
            val composing = CoroutineScope(Dispatchers.Default).async { GlanceRemoteViews().compose(context, size) { GlanceTheme { content() } } }
            repeat(1000) { if (!composing.isCompleted) { ShadowLooper.idleMainLooper(); Thread.sleep(5) } }
            check(composing.isCompleted) { "$name never finished drawing" }
            size to runBlocking { composing.await() }.remoteViews
        }
        compose.setContent {
            Column(Modifier.fillMaxSize().background(if (look == Look.DARK) Color(0xFF20242C) else Color(0xFF9DB4C8)).padding(20.dp), Arrangement.spacedBy(20.dp)) {
                drawn.forEach { (size, views) -> AndroidView({ AppWidgetHostView(it).apply { addView(views.apply(it, this)); quieten() } }, Modifier.size(size)) }
            }
        }
        settle()
        save("widget-$name")
    }

    /** A launcher fades the scroll bar out; a photograph catches it there. */
    private fun ViewGroup.quieten() { descendants.filterIsInstance<ListView>().forEach { it.isVerticalScrollBarEnabled = false } }

    private fun <T> ready(value: T, age: Duration = Duration.ZERO) = WidgetState.Ready(value, Instant.now() - age)

    @Test fun needsYou() = home("needs-you",
        wide to { NeedsYouContent(ready(Invented.needsYou)) },
        wide to { NeedsYouContent(ready(Invented.needsYou), mapOf("1" to WidgetStep.Working(), "2" to WidgetStep.Failed("Someone has already made this a task."))) },
        DpSize(200.dp, 220.dp) to { NeedsYouContent(ready(Invented.needsYou)) },
    )
    @Test fun today() = home("today",
        wide to { TodayContent(ready(Invented.today())) },
        medium to { TodayContent(ready(Invented.today(), Duration.ofHours(3)), mapOf("a" to WidgetStep.Working())) },
        DpSize(180.dp, 150.dp) to { TodayContent(ready(Today(emptyList(), emptyList()))) },
    )
    @Test fun monitors() = home("monitors",
        medium to { MonitorsContent(ready(trouble)) },
        medium to { MonitorsContent(ready(Invented.monitors)) },
        small to { MonitorsContent(ready(Invented.monitors)) },
    )
    @Test fun nothing() = home("nothing",
        medium to { NeedsYouContent(ready(NeedsYou(emptyList(), emptyList(), emptyList(), Instant.now()))) },
        medium to { NeedsYouContent(WidgetState.SignedOut) },
        small to { MonitorsContent(WidgetState.NotForYou("Monitors isn\u2019t part of your role.")) },
    )

    private val trouble: MonitorBoard get() = Invented.monitors.let { board ->
        board.copy(clients = board.clients.mapIndexed { index, client ->
            if (index == 2) client else client.copy(monitors = client.monitors.map { it.copy(status = if (index == 0) "DOWN" else "DEGRADED") })
        })
    }
}
