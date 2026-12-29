package uk.co.gitwork.foundry

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import uk.co.gitwork.foundry.core.model.SharedWords
import uk.co.gitwork.foundry.share.Shared
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.HomeRoute
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Something shared from another app, on the invented business. */
class ShareShots(look: Look) : ScreenshotTest(look) {
    private val link = SharedWords("Opening hours over the break", "https://example.com/news/opening-hours")

    private fun tap(text: String) = compose.onAllNodes(hasText(text, substring = true) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick).let { settle() }

    private fun share(shared: Shared) {
        app.pending = AppRequest.Share(shared)
        settle()
        // The rows wait for the pictures to be read.
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("task", substring = true, ignoreCase = true) and hasClickAction() and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun screenshot(name: String): Uri {
        val bitmap = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.parseColor("#F1F5F9")) }
        val ink = Paint().apply { color = Color.parseColor("#0F766E") }
        canvas.drawRect(0f, 0f, 540f, 220f, ink)
        ink.color = Color.parseColor("#94A3B8")
        for (line in 0..6) canvas.drawRect(48f, 300f + line * 80, 420f - line * 20, 330f + line * 80, ink)
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return Uri.parse("content://photos/$name").also { uri -> shadowOf(ApplicationProvider.getApplicationContext<FoundryApp>().contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) } }
    }

    @Test fun link() = shot("share-link", HomeRoute) { share(Shared(link, emptyList(), null)) }
    @Test fun pictures() = shot("share-pictures", HomeRoute) { share(Shared(SharedWords(), listOf(screenshot("1"), screenshot("2")), null)) }
    @Test fun toAClient() = shot("share-client", HomeRoute) { share(Shared(link, emptyList(), "harbour-health")) }
    @Test fun task() = shot("share-task", HomeRoute) { share(Shared(link, listOf(screenshot("1"), screenshot("2")), "harbour-health")); tap("New task") }
    @Test fun request() = shot("share-request", HomeRoute) { share(Shared(link, listOf(screenshot("1"), screenshot("2")), "harbour-health")); tap("New request") }
    @Test fun toDo() = shot("share-to-do", HomeRoute) { share(Shared(link, emptyList(), null)); tap("My to-do") }
}
