package uk.co.gitwork.foundry.atlas

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.brand.BrandColours
import uk.co.gitwork.foundry.core.model.AtlasDirectory
import uk.co.gitwork.foundry.core.model.AtlasGlobe
import uk.co.gitwork.foundry.core.model.AtlasSource
import uk.co.gitwork.foundry.core.model.AtlasSpin
import uk.co.gitwork.foundry.core.model.Brand
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.BrandMark
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.MarkTile

/** What moves from one picture to the next. Not state: the frame clock asks for each picture. */
private class AtlasStage {
    val spin = AtlasSpin()
    val light = AtlasLight()
    var time = 0.0
    private var passed = 0.0
    val names = mutableMapOf<String, Float>()
    var last: AtlasPicture? = null
    private var at = 0L

    fun advance(nanos: Long) {
        val step = if (at == 0L) 0.0 else ((nanos - at) / 1e9).coerceIn(0.0, 0.05)
        at = nanos
        time += step
        passed += step
        spin.step(step)
    }

    /** Names come and go gently as the globe turns. */
    fun fade(readable: Set<String>, atOnce: Boolean): Map<String, Float> {
        for (id in names.keys + readable) {
            val now = names[id] ?: 0f
            val to = if (id in readable) 1f else 0f
            names[id] = if (atOnce) to else now + (to - now) * (1 - exp(-7 * passed)).toFloat()
        }
        passed = 0.0
        return names
    }
}

/**
 * Atlas as a globe you can spin. Atlas is in the middle, clients stand round it, bigger with more
 * open work, and what it reads from circles inside. Compose has no picture like it, so the parts are
 * Google's (Material's shapes, a canvas, its own gestures) and the arrangement is ours. Settings
 * shows a small one that isn't for touching ([onSelect] null).
 */
@Composable
fun AtlasGlobeView(
    directory: AtlasDirectory,
    status: AtlasStatus,
    modifier: Modifier = Modifier,
    selected: String? = null,
    ground: Color = FoundryTheme.page,
    onSelect: ((String?) -> Unit)? = null,
) {
    val globe = remember(directory) { AtlasGlobe(directory) }
    val stage = remember { AtlasStage() }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val isPreview = onSelect == null
    val moves = remember { hasMotion() }
    var frame by remember { mutableLongStateOf(0L) }

    LaunchedEffect(globe, selected) {
        stage.spin.turnTo(globe.body(selected))
        if (!moves) { stage.spin.settle(); frame++; return@LaunchedEffect }
        // Until it has settled it's an animation like any other; the drift after that never ends.
        do withFrameNanos { stage.advance(it); frame = it } while (!stage.spin.isSettled || stage.names.values.any { it in 0.02f..0.98f })
        while (true) withInfiniteAnimationFrameNanos { stage.advance(it); frame = it }
    }

    // Whoever stands round Atlas fades in when Foundry first says who they are.
    val arrival by animateFloatAsState(if (globe.clients.isEmpty() && globe.sources.isEmpty()) 0f else 1f, MaterialTheme.motionScheme.slowEffectsSpec(), label = "arrival")
    val tints = clientTints(directory)
    val tint = tints[selected]
    Box(modifier) {
        val pictures = globe.sources.associate { it.id to recorded(it.id) { SourceMark((it.kind as AtlasGlobe.Kind.Source).source) } } +
            globe.clients.associate { it.id to recorded(it.id) { Logo((it.kind as AtlasGlobe.Kind.Client).client) } }
        val ink = AtlasInk(ground, MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.outlineVariant, FoundryTheme.isDark, tints, pictures, if (isPreview) emptyMap() else names(globe))
        val choose = rememberUpdatedState<(String?) -> Unit> {
            if (it != selected) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onSelect?.invoke(it)
        }
        Canvas(
            Modifier.fillMaxSize().then(if (isPreview) Modifier.clearAndSetSemantics {} else Modifier
                .pointerInput(Unit) { detectTapGestures { at -> choose.value(stage.last?.bodyAt(at)) } }
                .spin(stage.spin) { frame++ }
                .turnedByVoice(globe, status, selected) { choose.value(it) }),
        ) {
            frame
            val picture = AtlasPicture(globe, stage.spin, size, selected, isPreview, density).also { stage.last = it }
            val named = stage.fade(picture.readable(ink.names), atOnce = !moves)
            if (status.isLit) AtlasLight.glow(this, picture.centre, picture.core, ink.isDark, tint)
            faded(arrival) { picture.draw(this, ink, named, front = false) }
            stage.light.draw(this, picture.centre, picture.core, stage.time, stage.spin.yaw, status.isLit, tint)
            faded(arrival) { picture.draw(this, ink, named, front = true) }
        }
    }
}

private inline fun DrawScope.faded(alpha: Float, content: () -> Unit) {
    if (alpha <= 0f) return
    if (alpha >= 1f) return content()
    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { this.alpha = alpha })
    content()
    drawContext.canvas.restore()
}

/** A finger right across the globe turns it half way round. */
private fun Modifier.spin(spin: AtlasSpin, onMove: () -> Unit) = pointerInput(spin) {
    val turn = PI / size.width.coerceAtLeast(1)
    val speed = VelocityTracker()
    detectDragGestures(
        onDragStart = { speed.resetTracking() },
        onDragEnd = { speed.calculateVelocity().let { spin.release(it.x * turn, it.y * turn) } },
        onDragCancel = { spin.release(0.0, 0.0) },
    ) { change, by ->
        speed.addPointerInputChange(change)
        change.consume()
        spin.drag(by.x * turn, by.y * turn)
        onMove()
    }
}

/** One thing to TalkBack, turned by its up and down. The cards under it say the rest. */
private fun Modifier.turnedByVoice(globe: AtlasGlobe, status: AtlasStatus, selected: String?, onSelect: (String?) -> Unit): Modifier {
    val order = listOf(null) + globe.clients.map { it.id }
    val now = order.indexOf(selected).coerceAtLeast(0)
    return progressSemantics(now.toFloat(), 0f..(order.size - 1).coerceAtLeast(1).toFloat(), (order.size - 2).coerceAtLeast(0)).semantics {
        contentDescription = "Atlas, ${status.words.lowercase()}"
        stateDescription = when (val kind = globe.body(selected)?.kind) {
            is AtlasGlobe.Kind.Client -> "${kind.client.name}, ${kind.client.open} open tasks"
            is AtlasGlobe.Kind.Source -> kind.source.label
            null -> "${globe.clients.size} clients"
        }
        setProgress { to -> onSelect(order[to.roundToInt().coerceIn(order.indices)]); true }
    }
}

/** Draws [content] out of sight, once, for the globe to place wherever it has got to. */
@Composable
private fun recorded(id: String, content: @Composable () -> Unit): GraphicsLayer {
    val layer = rememberGraphicsLayer()
    key(id) {
        Box(Modifier.size(AtlasPicture.pictureSize).clearAndSetSemantics {}.drawWithContent { layer.record { this@drawWithContent.drawContent() } }) { content() }
    }
    return layer
}

@Composable
private fun names(globe: AtlasGlobe) = rememberTextMeasurer(64).let { measurer ->
    val density = LocalDensity.current
    // The picture is one size; a much larger name would run into its neighbour. It's spoken in full.
    val style = MaterialTheme.typography.labelMedium.copy(fontSize = AtlasPicture.NAME_SIZE.sp, lineHeight = (AtlasPicture.NAME_SIZE * 1.25f).sp, fontWeight = FontWeight.Medium)
    remember(globe, density, style) {
        val held = Density(density.density, density.fontScale.coerceAtMost(1.15f))
        (globe.clients + globe.sources).associate { it.id to measurer.measure(it.label, style, softWrap = false, maxLines = 1, density = held) }
    }
}

/** Each client's own colour, for its thread and for Atlas's light when it's chosen. */
@Composable
private fun clientTints(directory: AtlasDirectory): Map<String, Color> {
    val book = LocalApp.current.clientBook
    return directory.clients.associate { "client:${it.slug}" to Color(BrandColours.parse(book.find(it.slug)?.brandColour) ?: BrandColours.forName(it.name)) }
}

@Composable
private fun Logo(client: AtlasDirectory.Client) {
    val app = LocalApp.current
    val known = app.clientBook.find(client.slug)
    ClientMark(client.name, app.api.absoluteUrl(known?.logoUrl), known?.brandColour, size = AtlasPicture.pictureSize, shape = CircleShape)
}

/** Where an answer came from, as its own logo. */
@Composable
fun SourceMark(source: AtlasSource, modifier: Modifier = Modifier, size: Dp = AtlasPicture.pictureSize) = when (source) {
    AtlasSource.FOUNDRY -> MarkTile(R.drawable.brand_foundry, modifier, size, 0.dp)
    AtlasSource.MEET -> BrandMark(Brand.GOOGLE_MEET, modifier, size)
    AtlasSource.SLACK -> BrandMark(Brand.SLACK, modifier, size)
    AtlasSource.DRIVE -> BrandMark(Brand.GOOGLE_DRIVE, modifier, size)
}
