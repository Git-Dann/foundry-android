package uk.co.gitwork.foundry.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

object Pictures {
    /**
     * A photo ready to send: at most 2,000 pixels on the long side, where small print stays legible
     * at a few hundred KB, and always under 1.9 MB. Null when the picture can't be opened.
     */
    suspend fun jpeg(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        for ((side, quality) in listOf(2000 to 70, 1600 to 60, 1200 to 50)) {
            val bitmap = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    val scale = minOf(1f, side.toFloat() / maxOf(info.size.width, info.size.height))
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } catch (_: IOException) { return@withContext null } catch (_: SecurityException) { return@withContext null }
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            bitmap.recycle()
            if (bytes.size < 1_900_000) return@withContext bytes
        }
        null
    }
}

/**
 * A picture full screen: pinch or double-tap to zoom, tap to hide the bar, and Share. [picture] is
 * what the image loader takes, [path] where Foundry serves the file.
 */
@Composable
fun PictureViewer(picture: Any, title: String, path: String, onDismiss: () -> Unit) = FullScreenDialog(onDismiss) {
    val files = rememberFileOpener()
    var barShown by remember { mutableStateOf(true) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun move(to: Float, by: Offset) {
        zoom = to.coerceIn(1f, 6f)
        val most = Offset(size.width * (zoom - 1) / 2, size.height * (zoom - 1) / 2)
        offset = (offset + by).let { Offset(it.x.coerceIn(-most.x, most.x), it.y.coerceIn(-most.y, most.y)) }
    }
    val moving = rememberTransformableState { _, change, pan, _ -> move(zoom * change, pan) }
    Box(
        Modifier.fillMaxSize().background(FoundryTheme.page).onSizeChanged { size = it }.transformable(moving)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { barShown = !barShown },
                    onDoubleTap = { at -> if (zoom > 1f) move(1f, Offset.Zero) else move(2.5f, (Offset(size.width / 2f, size.height / 2f) - at) * 1.5f) },
                )
            },
    ) {
        SubcomposeAsyncImage(
            picture, title, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y },
            loading = { Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator(Modifier.size(64.dp)) } },
            error = { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("The picture didn\u2019t load.") } },
        )
        AnimatedVisibility(barShown, enter = fadeIn(), exit = fadeOut()) {
            TopAppBar(
                { Text(title) }, colors = pageBarColours(),
                navigationIcon = { IconButton(onDismiss) { Icon(Icons.Rounded.Close, "Close") } },
                actions = {
                    IconButton({ files.share(path, "$title.jpg") }) {
                        if (files.busy != null) LoadingIndicator(Modifier.size(24.dp)) else Icon(Icons.Rounded.Share, "Share")
                    }
                },
            )
        }
    }
}
