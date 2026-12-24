package uk.co.gitwork.foundry.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.api.ApiError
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
        val address = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        fun Intent.granting() = addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, address) }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(address, type).granting())
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, address).granting(), null))
        }
    }
}

/** Words or a link, through the phone's own share sheet. */
fun shareText(context: Context, text: String, subject: String? = null) = context.startActivity(
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, subject), null),
)
