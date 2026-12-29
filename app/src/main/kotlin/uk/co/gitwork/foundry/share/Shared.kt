package uk.co.gitwork.foundry.share

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.model.SharedWords
import uk.co.gitwork.foundry.ui.Pictures
import java.io.ByteArrayOutputStream

/** What another app shared into Foundry. [clientSlug] is set when a client was picked in Android's own sheet. */
data class Shared(val words: SharedWords, val files: List<Uri>, val clientSlug: String?) {
    /** The files as pictures ready to send, and in words, anything that couldn't come. */
    class Pages(val pictures: List<ByteArray>, val note: String?)

    /** Read while Android still lets this app: its leave to open them goes when the page does. */
    suspend fun read(context: Context): Pages {
        val pictures = mutableListOf<ByteArray>()
        var unread = 0
        var isCut = files.size > MOST
        var hasPdf = false
        for (file in files.take(MOST)) {
            // Only another app's own files. An address naming this app's would send its private ones out.
            if (!isElsewhere(file, context.packageName)) { unread++; continue }
            val type = context.contentResolver.getType(file)
            if (type == "application/pdf") {
                hasPdf = true
                val (pages, all) = pdf(context, file) ?: run { unread++; null } ?: continue
                pictures += pages
                if (all > pages.size) isCut = true
            } else Pictures.jpeg(context, file)?.let { pictures += it } ?: unread++
        }
        return Pages(pictures.take(MOST), listOfNotNull(
            "A PDF is added as pictures of its pages: Foundry keeps only pictures on tasks and requests.".takeIf { hasPdf && pictures.isNotEmpty() },
            "Only the first $MOST are added.".takeIf { isCut || pictures.size > MOST },
            when (unread) { 0 -> null; 1 -> "One file couldn\u2019t be opened, and isn\u2019t added."; else -> "$unread files couldn\u2019t be opened, and aren\u2019t added." },
        ).joinToString(" ").ifEmpty { null })
    }

    /** The first pages, and how many there are. Null for one that's locked or broken. */
    private suspend fun pdf(context: Context, file: Uri): Pair<List<ByteArray>, Int>? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openFileDescriptor(file, "r")?.use { PdfRenderer(it).use { pdf ->
                (0 until minOf(pdf.pageCount, MOST)).map { index ->
                    pdf.openPage(index).use { page ->
                        val scale = PAGE.toFloat() / maxOf(page.width, page.height, 1)
                        val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it); bitmap.recycle() }.toByteArray()
                    }
                } to pdf.pageCount
            } }
        } catch (_: Exception) { null } // Another app's file: anything can be wrong with it.
    }

    companion object {
        /** Android reads "0@name" as "name", for this user, so what's before the @ is set aside first. */
        internal fun isElsewhere(file: Uri, app: String) =
            file.scheme == ContentResolver.SCHEME_CONTENT && !file.authority.orEmpty().substringAfterLast('@').startsWith(app)

        const val MOST = 5
        private const val PAGE = 1800

        fun of(intent: Intent): Shared? {
            if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return null
            val files = if (intent.action == Intent.ACTION_SEND) listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            else IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
            // Several texts arrive as a list.
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT)?.joinToString("\n\n")
            val words = SharedWords.of(intent.getStringExtra(Intent.EXTRA_SUBJECT), text?.toString())
            return Shared(words, files, ClientShortcuts.slug(intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID))).takeUnless { words.isEmpty && files.isEmpty() }
        }
    }
}
