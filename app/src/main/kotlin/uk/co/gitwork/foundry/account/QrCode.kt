package uk.co.gitwork.foundry.account

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** A code for an address. Black on white in light and dark, so any camera reads it. */
@Composable
fun QrCode(address: String, description: String, modifier: Modifier = Modifier) {
    val code = remember(address) { Encoder.encode(address, ErrorCorrectionLevel.M).matrix }
    Surface(modifier.semantics { contentDescription = description }, MaterialTheme.shapes.extraLarge, Color.White) {
        Canvas(Modifier.padding(20.dp).size(196.dp).aspectRatio(1f)) {
            val step = size.width / code.width
            for (y in 0 until code.height) for (x in 0 until code.width) {
                // A hair over a step, so neighbours meet without a seam.
                if (code[x, y].toInt() == 1) drawRect(Color.Black, Offset(x * step, y * step), Size(step + 0.5f, step + 0.5f))
            }
        }
    }
}
