package uk.co.gitwork.foundry

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the finished app lets the rest of the phone reach, libraries' own parts included. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class ManifestTests {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val everything = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS
    private val app = context.packageManager.getPackageInfo(context.packageName, everything)
    private val services = app.services.orEmpty().toList()

    @Test fun `only what Android itself needs is open to it`() {
        val parts: List<ComponentInfo> = app.activities.orEmpty().toList() + services + app.receivers.orEmpty() + app.providers.orEmpty()
        val open = parts.filter { it.exported && it.name.startsWith("uk.co.gitwork.foundry") }.map { it.name.removePrefix("uk.co.gitwork.foundry.") }.toSet()
        assertEquals(
            setOf("MainActivity", "functions.FoundryFunctionService", "tiles.RecordTile", "tiles.NewTaskTile", "widgets.NeedsYouReceiver", "widgets.TodayReceiver", "widgets.MonitorsReceiver"),
            open,
        )
        val permissions = services.filter { it.exported && it.name.startsWith("uk.co.gitwork.foundry") }.associate { it.name.substringAfterLast('.') to it.permission }
        assertEquals(
            mapOf(
                "FoundryFunctionService" to "android.permission.BIND_APP_FUNCTION_SERVICE",
                "RecordTile" to "android.permission.BIND_QUICK_SETTINGS_TILE", "NewTaskTile" to "android.permission.BIND_QUICK_SETTINGS_TILE",
            ),
            permissions,
        )
    }

    @Test fun `nothing of Firebase starts by itself`() {
        assertFalse(app.providers.orEmpty().any { "FirebaseInitProvider" in it.name })
        val data = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
        assertFalse(data.getBoolean("firebase_messaging_auto_init_enabled", true))
        assertFalse(data.getBoolean("firebase_analytics_collection_enabled", true))
    }

    @Test fun `other apps can share words, links, pictures and PDFs, and nothing else`() {
        fun takes(action: String, type: String) = context.packageManager.queryIntentActivities(Intent(action).setType(type).setPackage(context.packageName), PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
        listOf("text/plain", "image/jpeg", "image/heic", "application/pdf").forEach { assertTrue(it, takes(Intent.ACTION_SEND, it)) }
        listOf("image/png", "application/pdf").forEach { assertTrue(it, takes(Intent.ACTION_SEND_MULTIPLE, it)) }
        listOf("video/mp4", "application/zip", "text/x-vcard").forEach { assertFalse(it, takes(Intent.ACTION_SEND, it)) }
    }

    @Test fun `each widget says what it is`() {
        listOf("NeedsYou", "Today", "Monitors").forEach { name ->
            val receiver = context.packageManager.getReceiverInfo(ComponentName(context, "uk.co.gitwork.foundry.widgets.${name}Receiver"), PackageManager.GET_META_DATA)
            assertNotNull(name, receiver.metaData?.getInt("android.appwidget.provider")?.takeIf { it != 0 })
            assertTrue(name, receiver.labelRes != 0)
        }
    }
}
