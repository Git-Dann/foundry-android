package uk.co.gitwork.foundry.work.tasks

import uk.co.gitwork.foundry.ui.PictureViewer
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.model.TaskAttachment
import uk.co.gitwork.foundry.ui.ConfirmDialog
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

/** A picture on a task, full screen, with Delete. */
@Composable
fun TaskPictureViewer(picture: TaskAttachment, model: TaskModel, onDismiss: () -> Unit) {
    var deleting by remember { mutableStateOf(false) }
    val name = picture.filename ?: "Picture"
    PictureViewer(model.pictureUrl(picture, small = false).orEmpty(), name.substringBeforeLast('.'), model.picturePath(picture), onDelete = { deleting = true }, onDismiss)
    if (deleting) ConfirmDialog("Delete this picture?", "It goes for everyone.", "Delete", onDismiss = { deleting = false }) {
        model.deletePicture(picture)
        onDismiss()
    }
}
