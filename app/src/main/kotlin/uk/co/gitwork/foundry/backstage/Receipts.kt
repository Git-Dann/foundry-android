package uk.co.gitwork.foundry.backstage

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
import uk.co.gitwork.foundry.core.model.BackstageExpense
import uk.co.gitwork.foundry.core.model.ReceiptReading
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.PictureViewer
import uk.co.gitwork.foundry.ui.RowPosition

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
fun ReceiptImage(expense: BackstageExpense, version: Int) = ReceiptImage(expense.receiptPath, version)

@Composable
fun ReceiptImage(path: String, version: Int = 0) {
    val app = LocalApp.current
    val url = app.api.absoluteUrl(path) ?: return
    // The address stays the same when the receipt is replaced, so nothing is kept under it.
    val context = LocalContext.current
    val picture = remember(url, version) {
        ImageRequest.Builder(context).data(url).memoryCacheKey("$url#$version").diskCachePolicy(CachePolicy.DISABLED).build()
    }
    ReceiptPicture(picture) { dismiss -> PictureViewer(picture, "Receipt", path, onDismiss = dismiss) }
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
