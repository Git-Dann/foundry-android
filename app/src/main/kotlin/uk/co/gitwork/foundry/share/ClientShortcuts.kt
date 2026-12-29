package uk.co.gitwork.foundry.share

import android.content.Context
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.brand.BrandColours
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.ui.Logos

/**
 * The clients someone opens most, straight in Android's share sheet. Android ranks them by use and
 * keeps only so many. They're for sharing alone: the launcher's own list stays the four actions.
 */
object ClientShortcuts {
    private const val ID = "client:"
    /** As in res/xml/shortcuts.xml. */
    private const val SHARE = "uk.co.gitwork.foundry.category.SHARE_TO_CLIENT"

    fun slug(id: String?): String? = id?.takeIf { it.startsWith(ID) }?.removePrefix(ID)

    suspend fun used(context: Context, client: ClientSummary) {
        val shortcut = ShortcutInfoCompat.Builder(context, ID + client.slug)
            .setShortLabel(client.name).setIcon(icon(context, client))
            .setIntent(AppRequest.open(context, "/app/portal/${client.slug}"))
            .setCategories(setOf(SHARE)).setExcludedFromSurfaces(ShortcutInfo.SURFACE_LAUNCHER).build()
        // Android refuses when the app has asked too often. The next visit adds it.
        try { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) } catch (_: IllegalStateException) { }
    }

    /** Nobody is offered a client they can't open any more. */
    fun keep(context: Context, clients: List<ClientSummary>) {
        val known = clients.mapTo(HashSet()) { ID + it.slug }
        val gone = ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id }.filter { it.startsWith(ID) && it !in known }
        if (gone.isNotEmpty()) ShortcutManagerCompat.removeDynamicShortcuts(context, gone)
    }

    /** The logo filling the shape, or on white with a margin when it's a bare mark, as in the app. */
    private suspend fun icon(context: Context, client: ClientSummary): IconCompat {
        val logo = context.foundry.api.absoluteUrl(client.logoUrl)?.let { Logos.load(context, it, large = false) }
        val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (logo == null) {
            canvas.drawColor(BrandColours.parse(client.brandColour) ?: BrandColours.forName(client.name))
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = SIDE * 0.34f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
            val letter = client.name.firstOrNull(Char::isLetterOrDigit)?.uppercase() ?: "?"
            canvas.drawText(letter, SIDE / 2f, SIDE / 2f - (ink.ascent() + ink.descent()) / 2, ink)
        } else {
            canvas.drawColor(logo.colours.background ?: Color.WHITE)
            // Android's mask always shows the middle two thirds.
            val room = SIDE * (if (logo.colours.background != null) 0.667f else 0.5f)
            val scale = room / maxOf(logo.image.width, logo.image.height)
            val (width, height) = logo.image.width * scale to logo.image.height * scale
            val place = Rect(((SIDE - width) / 2).toInt(), ((SIDE - height) / 2).toInt(), ((SIDE + width) / 2).toInt(), ((SIDE + height) / 2).toInt())
            canvas.drawBitmap(logo.image.asAndroidBitmap(), null, place, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return IconCompat.createWithAdaptiveBitmap(bitmap)
    }

    private const val SIDE = 432
}
