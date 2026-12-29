package uk.co.gitwork.foundry.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.session.LocalApp
import java.io.File
import java.io.IOException
import java.util.UUID

/** A file from Foundry, kept in the app's cache just long enough for the phone's own viewer to read it. */
object Files {
    const val PDF = "application/pdf"
    const val WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    private const val DAY = 86_400_000L

    /** Saved under its own [title], in a folder of its own so two with the same name never meet. */
    suspend fun save(context: Context, data: ByteArray, title: String, extension: String): File = withContext(Dispatchers.IO) {
        val shared = File(context.cacheDir, "shared")
        try {
            shared.listFiles().orEmpty().filter { it.isDirectory && System.currentTimeMillis() - it.lastModified() > DAY }.forEach { it.deleteRecursively() }
            val folder = File(shared, UUID.randomUUID().toString()).apply { mkdirs() }
            File(folder, "${name(title)}.$extension").apply { writeBytes(data) }
        } catch (_: IOException) {
            throw ApiError.Transport("The file couldn\u2019t be saved on this phone.")
        }
    }

    /** A title as a file name: no folders, no hidden file, and well inside the 255 bytes one may hold. */
    internal fun name(title: String): String =
        title.replace(Regex("[/:\\\\\\p{Cntrl}]"), "-").trim().trimStart('.').take(60).trim().ifEmpty { "Document" }

    /** In the app the phone opens this kind of file with, or the share sheet when it has none. */
    fun open(context: Context, file: File, type: String) {
        val address = address(context, file)
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(address, type).granting(address))
        } catch (_: ActivityNotFoundException) { share(context, file, type) }
    }

    fun share(context: Context, file: File, type: String) {
        val address = address(context, file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, address).granting(address), null))
    }

    private fun address(context: Context, file: File) = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    private fun Intent.granting(address: Uri) = addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, address) }
}

/** Fetches a file someone uploaded, of whatever kind, and hands it to the phone. */
@Stable
class FileOpener(private val context: Context, private val api: ApiClient, private val scope: CoroutineScope) {
    /** The path of the one on its way. */
    var busy by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<String?>(null)

    fun open(path: String, name: String) = fetch(path, name) { file, type -> Files.open(context, file, type) }
    fun share(path: String, name: String) = fetch(path, name) { file, type -> Files.share(context, file, type) }

    private fun fetch(path: String, name: String, then: (File, String) -> Unit) {
        if (busy != null) return
        busy = path
        scope.launch {
            try {
                val fetched = api.download(path)
                val called = fetched.suggestedFilename ?: name
                val types = MimeTypeMap.getSingleton()
                val sent = fetched.mimeType?.substringBefore(';')?.trim()
                val extension = called.substringAfterLast('.', "").lowercase().takeIf { it.length in 1..5 }
                val file = Files.save(context, fetched.data, called.removeSuffix(".$extension"), extension ?: types.getExtensionFromMimeType(sent) ?: "bin")
                // The name says more than a server that calls everything a stream of bytes.
                then(file, types.getMimeTypeFromExtension(extension) ?: sent ?: "application/octet-stream")
            } catch (failure: ApiError) { problem = failure.message } finally { busy = null }
        }
    }
}

@Composable
fun rememberFileOpener(): FileOpener {
    val context = LocalContext.current
    val api = LocalApp.current.run { if (portalSession != null) portalApi else api }
    val scope = rememberCoroutineScope()
    val opener = remember(context, api, scope) { FileOpener(context, api, scope) }
    opener.problem?.let { MessageDialog("Couldn\u2019t open the file", it) { opener.problem = null } }
    return opener
}

/** Words or a link, through the phone's own share sheet. */
fun shareText(context: Context, text: String, subject: String? = null) = context.startActivity(
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, subject), null),
)
