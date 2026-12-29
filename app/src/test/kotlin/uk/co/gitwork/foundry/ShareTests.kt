package uk.co.gitwork.foundry

import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.SharedWords
import uk.co.gitwork.foundry.session.SignedInExtras
import uk.co.gitwork.foundry.share.ClientShortcuts
import uk.co.gitwork.foundry.share.Shared
import uk.co.gitwork.foundry.shell.AppRequest

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class ShareTests {
    private val phone get() = ApplicationProvider.getApplicationContext<FoundryApp>()

    @Test fun `words, and a client picked in the share sheet`() {
        val sent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Fix the footer").putExtra(Intent.EXTRA_SHORTCUT_ID, "client:harbour-health")
        assertEquals(AppRequest.Share(Shared(SharedWords("Fix the footer"), emptyList(), "harbour-health")), AppRequest.of(sent))
        assertNull(AppRequest.of(Intent(Intent.ACTION_SEND)))
        assertNull(AppRequest.of(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))))
    }

    @Test fun `the app's own files can't be shared out through it`() {
        val own = listOf("file:///data/data/uk.co.gitwork.foundry/files/push.json", "content://${phone.packageName}.files/receipts/a.jpg")
        for (address in own) {
            val read = onMain { Shared(SharedWords(), listOf(Uri.parse(address)), null).read(phone) }
            assertEquals(0, read.pictures.size)
            assertEquals("One file couldn\u2019t be opened, and isn\u2019t added.", read.note)
        }
    }

    @Test fun `putting a user in front of the app's own address doesn't hide it`() {
        val app = "uk.co.gitwork.foundry"
        for (address in listOf("content://$app.files/a.jpg", "content://0@$app.files/a.jpg", "content://1@0@$app.files/a.jpg", "file:///a.jpg")) {
            assertFalse(address, Shared.isElsewhere(Uri.parse(address), app))
        }
        assertTrue(Shared.isElsewhere(Uri.parse("content://com.example.photos/a.jpg"), app))
        assertTrue(Shared.isElsewhere(Uri.parse("content://10@com.example.photos/a.jpg"), app))
    }

    @Test fun `clients in the share sheet go when they're no longer theirs, and at sign-out`() {
        fun client(slug: String) = ClientSummary(slug, slug, slug, "ACTIVE")
        fun offered() = ShortcutManagerCompat.getDynamicShortcuts(phone).mapNotNull { ClientShortcuts.slug(it.id) }.toSet()
        onMain { ClientShortcuts.used(phone, client("one")); ClientShortcuts.used(phone, client("two")) }
        SignedInExtras.start(phone, canUseDispatch = true, canRecord = true, canAddTasks = true)
        assertEquals(setOf("one", "two"), offered())
        assertTrue(ShortcutManagerCompat.getDynamicShortcuts(phone).any { it.id == "new-task" })
        ClientShortcuts.keep(phone, listOf(client("two")))
        assertEquals(setOf("two"), offered())
        SignedInExtras.clear(phone)
        assertEquals(emptySet<String>(), offered())
    }
}
