package uk.co.gitwork.foundry.work.tasks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.takeOrElse
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.model.TaskAttachment
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.FullScreenDialog
import java.io.ByteArrayOutputStream
import java.io.IOException

private const val LONG_SIDE = 2000

/** The picture the right way up, at most 2,000 pixels on its long side, as a JPEG. Null when it can't be read. */
internal suspend fun readPicture(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
    val bitmap = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > LONG_SIDE) decoder.setTargetSize(maxOf(1, info.size.width * LONG_SIDE / longest), maxOf(1, info.size.height * LONG_SIDE / longest))
        }
    } catch (_: IOException) {
        return@withContext null
    }
    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
}

/** A picture on its own, to pinch into. */
@Composable
fun PictureViewer(picture: TaskAttachment, model: TaskModel, onDismiss: () -> Unit) = FullScreenDialog(onDismiss) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var deleting by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // It grows from between the fingers, and its edges never come away from the screen's.
    val pinch = rememberTransformableState { centroid, by, pan, _ ->
        val next = (zoom * by).coerceIn(1f, 5f)
        val from = centroid.takeOrElse { Offset(size.width / 2f, size.height / 2f) }
        val moved = from + (shift - from) * (next / zoom) + pan
        zoom = next
        shift = Offset(moved.x.coerceIn(size.width * (1 - next), 0f), moved.y.coerceIn(size.height * (1 - next), 0f))
    }
    Scaffold(
        topBar = {
            TopAppBar(
                {}, navigationIcon = { IconButton(onDismiss) { Icon(Icons.Rounded.Close, "Close") } },
                actions = { IconButton({ deleting = true }) { Icon(Icons.Rounded.Delete, "Delete picture") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FoundryTheme.page),
            )
        },
        containerColor = FoundryTheme.page,
    ) { padding ->
        AsyncImage(
            model.pictureUrl(picture, small = false), picture.filename ?: "Picture",
            Modifier.fillMaxSize().padding(padding).clipToBounds().onSizeChanged { size = it }.transformable(pinch).graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = zoom
                scaleY = zoom
                translationX = shift.x
                translationY = shift.y
            },
        )
    }
    if (deleting) ConfirmDialog("Delete this picture?", "It goes for everyone.", "Delete", onDismiss = { deleting = false }) {
        model.deletePicture(picture)
        onDismiss()
    }
}
