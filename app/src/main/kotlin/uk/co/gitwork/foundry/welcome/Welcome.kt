package uk.co.gitwork.foundry.welcome

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.notifications.rememberNotificationAccess
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.Prefs

/** The first time someone signs in on this phone they're shown round; after that, straight in. */
@Composable
fun WelcomeGate(content: @Composable () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val welcomed by produceState<Boolean?>(null) { app.prefs.flow(Prefs.WELCOMED, false).collect { value = it } }
    AnimatedContent(welcomed, label = "welcome") { done ->
        when (done) {
            true -> content()
            false -> Welcome(app.me?.firstName) { scope.launch { app.prefs.set(Prefs.WELCOMED, true) } }
            null -> Surface(Modifier.fillMaxSize()) {}
        }
    }
}

private class Page(val title: String, val detail: String, val shape: RoundedPolygon, val art: @Composable () -> Unit)

/**
 * A full screen, page by page. Each page shows the thing it describes, made from the app's own
 * parts on one of Material's shapes, and the last asks about notifications, once, with a reason.
 */
@Composable
fun Welcome(firstName: String?, startPage: Int = 0, onDone: () -> Unit) {
    val pages = listOf(
        Page(if (firstName == null) "Welcome to Foundry" else "Welcome, $firstName", "Everything you run your work on, in your pocket.", MaterialShapes.Cookie12Sided) {
            Image(painterResource(R.drawable.foundry_mark), null, Modifier.size(168.dp))
        },
        Page("Your day, at a glance", "What\u2019s overdue, what\u2019s moving and what needs you, the moment you open the app.", MaterialShapes.Sunny) { DayArt() },
        Page("Work that moves", "Every client\u2019s board on your phone. Your own to-dos stay private to you.", MaterialShapes.Clover4Leaf) { BoardArt() },
        Page("Every client, close", "Their team, their plan and everything that\u2019s been agreed, a tap away.", MaterialShapes.Flower) { ClientsArt() },
        Page("Ask Dispatch", "Ask about any client, task or person. It answers from what Foundry knows.", MaterialShapes.SoftBurst) { DispatchArt() },
        Page("Stay in the loop", "Only what\u2019s yours: a request for you, a card that\u2019s moved, a client who\u2019s waiting.", MaterialShapes.Cookie9Sided) { LoopArt() },
    )
    val pager = rememberPagerState(startPage) { pages.size }
    val scope = rememberCoroutineScope()
    val access = rememberNotificationAccess(onAnswer = onDone)
    val isLast = pager.currentPage == pages.lastIndex
    val asks = isLast && Build.VERSION.SDK_INT >= 33 && !access.isOn
    BackHandler(pager.currentPage > 0) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, Modifier.weight(1f)) { PageView(pages[it], isShown = pager.settledPage == it) }
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
            ) {
                LinearWavyProgressIndicator(
                    progress = { (pager.currentPage + pager.currentPageOffsetFraction + 1) / pages.size },
                    modifier = Modifier.padding(bottom = 8.dp).clearAndSetSemantics {},
                )
                Button(
                    onClick = { if (asks) access.change() else if (isLast) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    modifier = Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight),
                ) {
                    Text(if (asks) "Turn on notifications" else if (isLast) "Start" else if (pager.currentPage == 0) "Get started" else "Next", style = MaterialTheme.typography.titleMediumEmphasized)
                }
                // Kept in place but gone when there's nothing left to skip, so the button above doesn't jump.
                TextButton(onDone, Modifier.alpha(if (isLast && !asks) 0f else 1f), enabled = !isLast || asks) { Text(if (asks) "Not now" else "Skip") }
            }
        }
    }
}

@Composable
private fun PageView(page: Page, isShown: Boolean) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    // Turns slowly while you read, and rests when the page is off screen or the phone has motion turned off.
    val turn by rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(60_000, easing = LinearEasing)), label = "turn")
    Box(Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f), Alignment.Center) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { rotationZ = if (isShown) turn else 0f }
                .clip(page.shape.toShape()).background(MaterialTheme.colorScheme.secondaryContainer),
        )
        Box(Modifier.clearAndSetSemantics {}, Alignment.Center) { page.art() }
    }
    Text(page.title, Modifier.padding(top = 24.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLargeEmphasized, textAlign = TextAlign.Center)
    Text(page.detail, Modifier.widthIn(max = 420.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}
