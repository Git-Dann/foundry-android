package uk.co.gitwork.foundry.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.brand.BrandColours
import uk.co.gitwork.foundry.core.brand.LogoColours
import uk.co.gitwork.foundry.core.brand.LogoReader
import uk.co.gitwork.foundry.core.brand.initials

/** A client's logo, trimmed to its badge, with the colours read from it. */
@Immutable
class Logo(val image: ImageBitmap, val colours: LogoColours)

/** Each logo is decoded and read once, then kept for the session. */
object Logos {
    private const val READ_SIDE = 64
    private val memory = object : LruCache<String, Logo>(48 * 1024) {
        override fun sizeOf(key: String, value: Logo) = value.image.width * value.image.height * 4 / 1024 + 1
    }

    private fun key(url: String, large: Boolean) = "${url.length}:${url.hashCode()}:$large"

    fun cached(url: String, large: Boolean): Logo? = memory[key(url, large)]

    suspend fun load(context: Context, url: String, large: Boolean): Logo? {
        cached(url, large)?.let { return it }
        val request = ImageRequest.Builder(context).data(url).size(if (large) 720 else 192).allowHardware(false).build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
        return withContext(Dispatchers.Default) {
            read(result.image.toBitmap()).also { memory.put(key(url, large), it) }
        }
    }

    fun read(source: Bitmap): Logo {
        val badge = pixels(source).badge()
        val bitmap = if (badge == null) source else {
            val left = (badge.left * source.width).toInt()
            val top = (badge.top * source.height).toInt()
            val width = ((badge.right - badge.left) * source.width).toInt().coerceIn(1, source.width - left)
            val height = ((badge.bottom - badge.top) * source.height).toInt().coerceIn(1, source.height - top)
            Bitmap.createBitmap(source, left, top, width, height)
        }
        return Logo(bitmap.asImageBitmap(), pixels(bitmap).colours(bitmap.width.toDouble() / bitmap.height))
    }

    private fun pixels(bitmap: Bitmap): LogoReader {
        val small = Bitmap.createScaledBitmap(bitmap, READ_SIDE, READ_SIDE, true)
        val pixels = IntArray(READ_SIDE * READ_SIDE)
        small.getPixels(pixels, 0, READ_SIDE, 0, 0, READ_SIDE, READ_SIDE)
        return LogoReader(pixels, READ_SIDE)
    }
}

/** The logo once it has loaded; null until then, or if there isn't one. */
@Composable
fun rememberLogo(url: String?, large: Boolean = false): Logo? {
    val context = LocalContext.current
    val logo by produceState(url?.let { Logos.cached(it, large) }, url, large) {
        value = url?.let { Logos.load(context, it, large) }
    }
    return logo
}

/**
 * A client's logo, or their initial on their colour. A filled logo fills the shape; only a bare
 * mark sits inside a margin, on white.
 */
@Composable
fun ClientMark(
    name: String,
    logoUrl: String?,
    brandHex: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    shape: Shape = clientShape,
) {
    val logo = rememberLogo(logoUrl, large = size > 64.dp)
    Box(modifier.size(size).clip(shape).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        if (logo == null) {
            Box(Modifier.fillMaxSize().background(Color(BrandColours.parse(brandHex) ?: BrandColours.forName(name))))
            Initials(name.firstOrNull(Char::isLetterOrDigit)?.uppercase() ?: "?", size)
        } else {
            val fills = logo.colours.background != null
            Image(
                logo.image, contentDescription = null, filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize().background(Color(logo.colours.background ?: 0xFFFFFFFF.toInt())).padding(if (fills) 0.dp else size * 0.14f),
                contentScale = if (fills) ContentScale.Crop else ContentScale.Fit,
            )
        }
    }
}

/** Clients are Material's soft square, people are circles, so the two never read as the same thing. */
val clientShape: Shape @Composable get() = MaterialShapes.Square.toShape()

/** A page in a client's own colours, taken from their logo. */
@Composable
fun ClientTheme(name: String, logoUrl: String?, brandHex: String?, content: @Composable () -> Unit) {
    val logo = rememberLogo(logoUrl)
    FoundryTheme(seed = BrandColours.seed(logo?.colours, brandHex, name), dark = FoundryTheme.isDark, content = content)
}

@Composable
internal fun Initials(text: String, size: Dp) {
    // Sized to the disc, not to the reader's text size: it's part of a picture.
    val fontSize = with(LocalDensity.current) { (size * 0.4f).toSp() }
    Text(text, color = Color.White, style = TextStyle(fontSize = fontSize, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
}

/** A person's photo, over their initials on a solid disc until it arrives. */
@Composable
fun Avatar(name: String, url: String?, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier.size(size).clip(CircleShape).background(Color(BrandColours.forName(name))).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Initials(initials(name), size)
        if (!url.isNullOrEmpty()) {
            coil3.compose.AsyncImage(url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

data class Face(val name: String, val url: String?)

/** Several people, overlapping, each cut out of the next, with the rest as a number. */
@Composable
fun AvatarStack(people: List<Face>, modifier: Modifier = Modifier, size: Dp = 28.dp, max: Int = 4) {
    val shown = if (people.size > max) people.take(max - 1) else people
    val step = size * 0.84f // Any closer and the next person covers these initials.
    val count = shown.size + if (people.size > shown.size) 1 else 0
    if (count == 0) return
    Box(modifier.size(width = step * (count - 1) + size, height = size)) {
        shown.forEachIndexed { index, person ->
            Avatar(person.name, person.url, Modifier.padding(start = step * index).cutOut(index < count - 1, step), size)
        }
        if (people.size > shown.size) MoreDisc(people.size - shown.size, Modifier.padding(start = step * shown.size), size)
    }
}
