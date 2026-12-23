package uk.co.gitwork.foundry.account

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import uk.co.gitwork.foundry.core.api.FoundryJson
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Gitwork's "book a meeting" card: the same signed pass the iPhone app adds to Apple Wallet. The
 * app shows its code itself, and hands the pass to a wallet app that opens `.pkpass` files when the
 * phone has one. (Google Wallet's own passes have to be made and signed by a server.)
 */
object MeetingCard {
    private const val FILE = "MeetingCard.pkpass"
    private const val TYPE = "application/vnd.apple.pkpass"

    /** The booking page the pass's code opens. */
    fun address(context: Context): String? = runCatching {
        ZipInputStream(context.assets.open(FILE)).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == "pass.json" }
            FoundryJson.parseToJsonElement(zip.readBytes().decodeToString())
                .jsonObject.getValue("barcode").jsonObject.getValue("message").jsonPrimitive.content
        }
    }.getOrNull()

    fun canAddToWallet(context: Context): Boolean =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW).setType(TYPE), PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()

    fun addToWallet(context: Context) {
        val file = File(context.cacheDir, "shared").apply { mkdirs() }.resolve(FILE)
        context.assets.open(FILE).use { from -> file.outputStream().use { from.copyTo(it) } }
        val address = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(address, TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = ClipData.newRawUri(null, address) },
        )
    }
}
