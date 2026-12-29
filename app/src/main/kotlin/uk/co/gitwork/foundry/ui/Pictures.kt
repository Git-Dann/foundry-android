package uk.co.gitwork.foundry.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.Delete
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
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
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil3.compose.SubcomposeAsyncImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

/** The two ways to a picture. Neither needs a permission: the phone's own camera app takes the photo. */
@Stable
class PictureSource internal constructor(internal val take: (() -> Unit)?, internal val choose: () -> Unit) {
    internal var asking by mutableStateOf(false)

    /** Asks which, or goes straight to the photos on a phone with no camera. */
    fun open() { if (take == null) choose() else asking = true }
}

/** Kept by the page rather than the button, which may scroll away while the camera is open. */
@Composable
fun rememberPictureSource(onPick: (Uri) -> Unit): PictureSource {
    val context = LocalContext.current
    val current by rememberUpdatedState(onPick)
    // The phone may close the app behind its camera, so where the photo goes outlives it.
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    val chooser = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(current) }
    val camera = rememberLauncherForActivityResult(TakePicture()) { taken -> photo?.takeIf { taken }?.let(current) }
    return remember(context) {
        val choose = { chooser.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
        val take = {
            val folder = File(context.cacheDir, "captures").apply { deleteRecursively(); mkdirs() }
            val to = FileProvider.getUriForFile(context, "${context.packageName}.files", File(folder, "${System.currentTimeMillis()}.jpg"))
            photo = to
            try { camera.launch(to) } catch (_: ActivityNotFoundException) { choose() }
        }
        PictureSource(take.takeIf { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }, choose)
    }
}

/** The menu over the button that opens [source]; put both in the same Box. */
@Composable
fun PictureMenu(source: PictureSource) = ActionMenu(source.asking, { source.asking = false }, listOfNotNull(
    source.take?.let { MenuAction("Take a photo", Icons.Rounded.PhotoCamera, run = it) },
    MenuAction("Choose a photo", Icons.Rounded.Image, run = source.choose),
))

/**
 * A picture full screen: pinch or double-tap to zoom, tap to hide the bar, Share, and Delete where it's theirs to do. [picture] is
 * what the image loader takes, [path] where Foundry serves the file.
 */
@Composable
fun PictureViewer(picture: Any, title: String, path: String, onDelete: (() -> Unit)? = null, onDismiss: () -> Unit) = FullScreenDialog(onDismiss) {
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
                { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, colors = pageBarColours(),
                navigationIcon = { IconButton(onDismiss) { Icon(Icons.Rounded.Close, "Close") } },
                actions = {
                    IconButton({ files.share(path, "$title.jpg") }) {
                        if (files.busy != null) LoadingIndicator(Modifier.size(24.dp)) else Icon(Icons.Rounded.Share, "Share")
                    }
                    if (onDelete != null) IconButton(onDelete) { Icon(Icons.Rounded.Delete, "Delete picture") }
                },
            )
        }
    }
}
