package uk.co.gitwork.foundry.clients

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A logo as the web keeps one: a small picture in a `data:` URL, at most 500 pixels a side. PNG, so
 * one with no background keeps it, unless that comes out large, as a photograph's does.
 */
internal class ClientLogo(val image: ImageBitmap, val dataUrl: String) {
    companion object {
        private const val SIDE = 500
        private const val LARGEST_PNG = 200_000

        suspend fun load(context: Context, picture: Uri): ClientLogo? = withContext(Dispatchers.IO) {
            runCatching {
                make(ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, picture)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = max(info.size.width, info.size.height)
                    if (longest > SIDE) decoder.setTargetSize(scaled(info.size.width, longest), scaled(info.size.height, longest))
                })
            }.getOrNull()
        }

        private fun scaled(side: Int, longest: Int) = max(1, (side.toDouble() * SIDE / longest).roundToInt())

        fun make(small: Bitmap): ClientLogo {
            val png = small.bytes(Bitmap.CompressFormat.PNG, 100)
            if (png.size <= LARGEST_PNG) return ClientLogo(small.asImageBitmap(), "data:image/png;base64," + png.encoded())
            val solid = Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888)
            Canvas(solid).apply { drawColor(Color.WHITE); drawBitmap(small, 0f, 0f, null) }
            return ClientLogo(solid.asImageBitmap(), "data:image/jpeg;base64," + solid.bytes(Bitmap.CompressFormat.JPEG, 85).encoded())
        }

        private fun Bitmap.bytes(format: Bitmap.CompressFormat, quality: Int) = ByteArrayOutputStream().also { compress(format, quality, it) }.toByteArray()
        private fun ByteArray.encoded(): String = Base64.encodeToString(this, Base64.NO_WRAP)
    }
}
