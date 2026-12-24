package uk.co.gitwork.foundry.backstage

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_JPEG
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.BackstageExpense
import uk.co.gitwork.foundry.core.model.ReceiptReading
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.FullScreenDialog
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** The two ways to a receipt: Google's document scanner, or a photo already on the phone. Neither needs a permission. */
@Composable
fun ReceiptPicker(replacing: Boolean = false, onPick: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val scanned = rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages?.firstOrNull()?.let { onPick(it.imageUri) }
    }
    val chosen = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(onPick) }
    GroupRow(if (replacing) "Scan a new receipt" else "Scan the receipt", position = RowPosition(0, 2), leading = { Icon(Icons.Rounded.DocumentScanner, null) }) {
        val activity = context.activity() ?: return@GroupRow
        scope.launch {
            val options = GmsDocumentScannerOptions.Builder().setPageLimit(1).setGalleryImportAllowed(false).setResultFormats(RESULT_FORMAT_JPEG).setScannerMode(SCANNER_MODE_FULL).build()
            try {
                scanned.launch(IntentSenderRequest.Builder(GmsDocumentScanning.getClient(options).getStartScanIntent(activity).await()).build())
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Exception) {
                // No Google Play services, or it couldn't fetch the scanner.
                problem = "Google\u2019s scanner isn\u2019t available on this phone right now. Choose a photo of the receipt instead."
            }
        }
    }
    GroupRow("Choose a photo", position = RowPosition(1, 2), leading = { Icon(Icons.Rounded.Image, null) }) { chosen.launch(PickVisualMediaRequest(ImageOnly)) }
    problem?.let { MessageDialog("Couldn\u2019t open the scanner", it) { problem = null } }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.activity()
    else -> null
}

object Receipts {
    /**
     * At most 2,000 pixels on the long side: a receipt stays legible at a few hundred KB. Steps down
     * if it's still over the server's 2 MB. Null when the picture can't be opened.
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

    /** Read by Google's text recognition on the phone; the picture isn't sent anywhere to be read. Empty when it can't tell. */
    suspend fun read(context: Context, uri: Uri): ReceiptReading {
        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val image = withContext(Dispatchers.IO) { InputImage.fromFilePath(context, uri) }
            // Two columns come back as separate blocks, so lines level with each other are put back together.
            val lines = reader.process(image).await().textBlocks.flatMap { it.lines }.sortedBy { it.boundingBox?.centerY() ?: 0 }
            val rows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
            lines.forEach { line ->
                val box = line.boundingBox
                val last = rows.lastOrNull()?.first()?.boundingBox
                if (box != null && last != null && box.centerY() < last.bottom - last.height() / 4) rows.last() += line else rows += mutableListOf(line)
            }
            ReceiptReading.from(rows.map { row -> row.sortedBy { it.boundingBox?.left ?: 0 }.joinToString(" ") { it.text } })
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (_: Exception) { ReceiptReading() } finally { reader.close() }
    }
}

/** The receipt an expense already has, fetched with the person's token. Tapping it shows it full size. */
@Composable
fun ReceiptImage(expense: BackstageExpense, version: Int) {
    val app = LocalApp.current
    val url = app.api.absoluteUrl(expense.receiptPath) ?: return
    // The address stays the same when the receipt is replaced, so nothing is kept under it.
    val context = LocalContext.current
    val picture = remember(url, version) {
        ImageRequest.Builder(context).data(url).memoryCacheKey("$url#$version").diskCachePolicy(CachePolicy.DISABLED).build()
    }
    ReceiptPicture(picture) { dismiss -> FullReceipt(picture, expense, dismiss) }
}

/** One just scanned or chosen, not sent yet. */
@Composable
fun ReceiptPicture(model: Any, full: (@Composable (dismiss: () -> Unit) -> Unit)? = null) {
    var enlarged by remember { mutableStateOf(false) }
    Card({ enlarged = true }, Modifier.padding(horizontal = PageMargin).padding(bottom = 2.dp).fillMaxWidth(), enabled = full != null, shape = MaterialTheme.shapes.large) {
        SubcomposeAsyncImage(
            model, "Receipt", Modifier.fillMaxWidth().heightIn(max = 260.dp), contentScale = ContentScale.Fit,
            loading = { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) } },
            error = { Text("The receipt didn\u2019t load.", Modifier.padding(20.dp)) },
        )
    }
    if (enlarged && full != null) full { enlarged = false }
}

/** Full size, to pinch into the small print, with Share. */
@Composable
private fun FullReceipt(picture: Any, expense: BackstageExpense, onDismiss: () -> Unit) = FullScreenDialog(onDismiss) {
    val api = LocalApp.current.api
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val moving = rememberTransformableState { _, change, pan, _ ->
        zoom = (zoom * change).coerceIn(1f, 6f)
        val most = Offset(size.width * (zoom - 1) / 2, size.height * (zoom - 1) / 2)
        offset = (offset + pan).let { Offset(it.x.coerceIn(-most.x, most.x), it.y.coerceIn(-most.y, most.y)) }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                { Text("Receipt") },
                navigationIcon = { IconButton(onDismiss) { Icon(Icons.Rounded.Close, "Close") } },
                actions = {
                    IconButton({
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) {
                                    val bytes = api.download(expense.receiptPath).data
                                    File(File(context.cacheDir, "shared").apply { mkdirs() }, "receipt.jpg").apply { writeBytes(bytes) }
                                }
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                                val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(Intent.createChooser(send, null))
                            } catch (failure: ApiError) { problem = failure.message }
                        }
                    }) { Icon(Icons.Rounded.Share, "Share") }
                },
            )
        },
        containerColor = FoundryTheme.page,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).onSizeChanged { size = it }.transformable(moving)) {
            SubcomposeAsyncImage(
                picture, "Receipt", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y },
            )
        }
    }
    problem?.let { MessageDialog("Couldn\u2019t share it", it) { problem = null } }
}
