package uk.co.gitwork.foundry.atlas

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.AtlasDirectory
import uk.co.gitwork.foundry.core.model.AtlasMap
import uk.co.gitwork.foundry.core.model.AtlasMap.Kind
import uk.co.gitwork.foundry.core.model.AtlasSource
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.FoundryTheme
import kotlin.math.PI
import kotlin.math.sin

/** A node's column, wide enough for a short name under it. */
private val nodeWidth = 72.dp

/**
 * Atlas as a picture: it sits in the middle, what it reads from round it, and the clients it can
 * answer about on the outside. While the Work Mac is there, light runs along the lines. Material has
 * no diagram, so this places its own parts. Settings shows a small one that isn't for touching
 * ([onSelect] null).
 */
@Composable
fun AtlasMapView(
    directory: AtlasDirectory,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
    selected: String? = null,
    onLeft: (Int) -> Unit = {},
    onSelect: ((String?) -> Unit)? = null,
) = BoxWithConstraints(modifier) {
    val isPreview = onSelect == null
    val map = remember(directory, maxWidth, maxHeight, isPreview) {
        AtlasMap.of(directory, maxWidth.value.toDouble(), maxHeight.value.toDouble(), if (isPreview) 50.0 else 72.0, if (isPreview) 24.0 else 42.0)
    }
    LaunchedEffect(map.left) { onLeft(map.left) }
    val spread = remember { Animatable(0f) }
    LaunchedEffect(Unit) { spread.animateTo(1f, spring(0.7f, Spring.StiffnessLow)) }
    var pulled by remember { mutableStateOf<String?>(null) }
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    /** Everything grows out of Atlas, and a node pulled aside takes its line with it. In pixels. */
    fun at(node: AtlasMap.Node): Offset = with(density) {
        val centre = Offset(map.atlas.x.dp.toPx(), map.atlas.y.dp.toPx())
        val home = Offset(node.x.dp.toPx(), node.y.dp.toPx())
        centre + (home - centre) * spread.value + if (pulled == node.id) pull.value else Offset.Zero
    }

    Box(if (isPreview) Modifier.fillMaxSize() else Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onSelect(null) } })
    Lines(map, selected, isOnline, { spread.value }, ::at)
    map.nodes.forEach { node ->
        val isLit = map.isJoined(node, selected)
        val radius = with(density) { node.diameter.dp.toPx() / 2 }
        NodeView(
            node, isOnline, selected == node.id, isLit, if (isPreview) 0 else if (map.nodes.size > 18) 1 else 2,
            Modifier.offset { at(node).let { IntOffset((it.x - nodeWidth.toPx() / 2).toInt(), (it.y - radius).toInt()) } }
                .then(if (isPreview) Modifier else Modifier.pointerInput(node.id) {
                    detectDragGestures(
                        onDragStart = { pulled = node.id; scope.launch { pull.snapTo(Offset.Zero) } },
                        onDragEnd = { scope.launch { pull.animateTo(Offset.Zero, spring(0.5f, Spring.StiffnessMediumLow)) } },
                        onDragCancel = { scope.launch { pull.animateTo(Offset.Zero) } },
                    ) { change, by -> change.consume(); scope.launch { pull.snapTo(pull.value + by) } }
                }),
            onSelect?.let {
                {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    it(if (selected == node.id) null else node.id)
                }
            },
        )
    }
}

/** The lines, and the light along them: in from a source, out to a client, each in its own time. */
@Composable
private fun Lines(map: AtlasMap, selected: String?, isOnline: Boolean, spread: () -> Float, at: (AtlasMap.Node) -> Offset) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val light = FoundryTheme.severity.success
    // Off when the phone's animations are.
    val isLive = isOnline && remember { ValueAnimator.areAnimatorsEnabled() }
    val time = if (isLive) rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(60_000, easing = LinearEasing))) else null
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        val centre = at(map.atlas)
        map.nodes.drop(1).forEachIndexed { index, node ->
            val end = at(node)
            val isLit = map.isJoined(node, selected)
            drawLine(line.copy(alpha = if (isLit) 1f else 0.3f), centre, end, (1 + node.flow * 3).toFloat().dp.toPx())
            if (time == null || !isLit || spread() < 0.95f) return@forEachIndexed
            // A whole number of trips a minute, so the loop has no seam.
            val along = (time.value * (17 + index % 5 * 2) + index * 0.37f) % 1f
            val share = if (node.kind is Kind.Source) 1 - along else along
            drawCircle(light.copy(alpha = sin(along * PI).toFloat()), 2.5.dp.toPx(), centre + (end - centre) * share)
        }
    }
}

@Composable
private fun NodeView(node: AtlasMap.Node, isOnline: Boolean, isSelected: Boolean, isLit: Boolean, labelLines: Int, modifier: Modifier, onClick: (() -> Unit)?) {
    val touches = remember { MutableInteractionSource() }
    val alpha by animateFloatAsState(if (isLit) 1f else 0.5f, MaterialTheme.motionScheme.fastEffectsSpec())
    val scale by animateFloatAsState(if (isSelected) 1.12f else 1f, MaterialTheme.motionScheme.fastSpatialSpec())
    val label = when (val kind = node.kind) {
        Kind.Atlas -> null
        is Kind.Source -> kind.source.label
        is Kind.Client -> kind.client.name
    }
    val spoken = when (val kind = node.kind) {
        Kind.Atlas -> "Atlas, ${if (isOnline) "connected" else "offline"}"
        is Kind.Source -> kind.source.label
        is Kind.Client -> "${kind.client.name}, ${kind.client.open} open tasks"
    }
    val touchable = if (onClick == null) Modifier.clearAndSetSemantics {} else Modifier
        .clickable(touches, indication = null, onClick = onClick)
        .clearAndSetSemantics { contentDescription = spoken; role = Role.Button; selected = isSelected; onClick { onClick(); true } }
    Column(
        modifier.width(nodeWidth).then(touchable),
        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
                .then(if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                .clip(CircleShape)
                // Under a faded node, or its line would show through it.
                .then(if (isLit || node.kind == Kind.Atlas) Modifier else Modifier.background(FoundryTheme.page))
                .indication(touches, ripple()).graphicsLayer { this.alpha = alpha },
        ) { Disc(node, isOnline) }
        // The picture is one size; a much larger label would run into its neighbour. It's spoken in full.
        if (labelLines > 0 && label != null) CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, minOf(LocalDensity.current.fontScale, 1.15f))) {
            Text(
                // The page's own colour, so a line passing under doesn't cross the words.
                label, Modifier.background(FoundryTheme.page).graphicsLayer { this.alpha = alpha }, textAlign = TextAlign.Center, maxLines = labelLines, overflow = TextOverflow.Ellipsis,
                style = if (isSelected) MaterialTheme.typography.labelSmallEmphasized else MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun Disc(node: AtlasMap.Node, isOnline: Boolean) {
    val size = node.diameter.dp
    when (val kind = node.kind) {
        Kind.Atlas -> {
            val shape = MaterialShapes.Cookie9Sided.toShape()
            Box(Modifier.size(size).background(if (isOnline) FoundryTheme.severity.success else MaterialTheme.colorScheme.outline, shape), Alignment.Center) {
                Icon(Icons.Rounded.Psychology, null, Modifier.size(size * 0.55f), MaterialTheme.colorScheme.surface)
            }
        }
        is Kind.Source -> Box(
            Modifier.size(size).background(FoundryTheme.card, CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape), Alignment.Center,
        ) { Icon(kind.source.icon, null, Modifier.size(size * 0.5f), MaterialTheme.colorScheme.onSurface) }
        is Kind.Client -> {
            val app = LocalApp.current
            val known = app.clientBook.find(kind.client.slug)
            ClientMark(kind.client.name, app.api.absoluteUrl(known?.logoUrl), known?.brandColour, size = size, shape = CircleShape)
        }
    }
}

private val AtlasSource.icon: ImageVector get() = when (this) {
    AtlasSource.MEETING -> Icons.Rounded.GraphicEq
    AtlasSource.WIKI -> Icons.AutoMirrored.Rounded.MenuBook
    AtlasSource.TASK -> Icons.Rounded.Checklist
    AtlasSource.DOCUMENT -> Icons.Rounded.Description
    AtlasSource.SLACK -> Icons.Rounded.Tag
    AtlasSource.DRIVE -> Icons.Rounded.Folder
}
