package uk.co.gitwork.foundry.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Takes a bite where the next face sits, so a stack works on any background without a border. */
internal fun Modifier.cutOut(enabled: Boolean, step: Dp): Modifier = if (!enabled) this else
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val radius = size.height / 2
        drawCircle(Color.Black, radius + 2.dp.toPx(), Offset(radius + step.toPx(), radius), blendMode = BlendMode.Clear)
    }

@Composable
internal fun MoreDisc(count: Int, modifier: Modifier, size: Dp) {
    Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        val fontSize = with(LocalDensity.current) { (size * 0.36f).toSp() }
        Text("+$count", color = MaterialTheme.colorScheme.onSurfaceVariant, style = TextStyle(fontSize = fontSize, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
    }
}
