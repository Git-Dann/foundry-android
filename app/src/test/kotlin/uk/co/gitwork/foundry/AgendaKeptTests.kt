package uk.co.gitwork.foundry

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.co.gitwork.foundry.agenda.AgendaModel
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ResponseCache
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.model.AgendaApi
import uk.co.gitwork.foundry.ui.Loadable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

/** On 1 Jan 2027 Foundry was down and Home had no calendar, though the phone had read those days the day before. */
@RunWith(RobolectricTestRunner::class)
class AgendaKeptTests {
    @get:Rule val folder = TemporaryFolder()

    private fun token(): String {
        fun part(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
        val until = Instant.now().epochSecond + 3600
        return part("""{"alg":"HS256"}""") + "." + part("""{"iss":"foundry-by-gitwork","aud":"foundry-mobile","sub":"u1","exp":$until}""") + ".c2ln"
    }

    /** A Foundry nobody is listening at, and what this phone kept that many days ago. */
    private fun model(keptDaysAgo: Long?): AgendaModel {
        val cache = ResponseCache(folder.newFolder())
        val credentials = CredentialStore(InMemorySecretStore()).also { it.store(token()) }
        if (keptDaysAgo != null) {
            val zone = ZoneId.systemDefault()
            val from = LocalDate.now().minusDays(keptDaysAgo)
            val asked = AgendaApi.events(from.atStartOfDay(zone).toInstant(), from.plusDays(14).atStartOfDay(zone).toInstant())
            cache.write("""{"connected":true,"events":[],"reason":"kept"}""".toByteArray(), cache.key(asked.path, asked.query))
        }
        return AgendaModel(ApiClient("http://127.0.0.1:1/".toHttpUrl(), credentials, cache))
    }

    @Test fun `a new day opens on the last copy that covers it`() = runBlocking {
        for (days in listOf(0L, 1L, 13L)) {
            val model = model(days)
            assertNotNull(model.refresh())
            assertEquals("$days days", "kept", model.state.valueOrNull?.reason)
            assertNotNull(model.keptAt)
        }
    }

    @Test fun `a copy that stops before today is not used`() = runBlocking {
        val model = model(14)
        model.refresh()
        assertTrue(model.state is Loadable.Failed)
        assertNull(model.keptAt)
    }
}
