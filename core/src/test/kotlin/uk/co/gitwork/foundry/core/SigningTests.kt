package uk.co.gitwork.foundry.core

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uk.co.gitwork.foundry.core.api.signing

class SigningTests {
    @Test fun `a redirect goes on without the credential, even to the same place`() {
        for (header in listOf("Authorization", "Cookie")) MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/elsewhere").build())
            server.enqueue(MockResponse.Builder().body("photo").build())
            val http = OkHttpClient.Builder().signing { if (it.encodedPath == "/photo") header to "secret" else null }.build()
            http.newCall(Request.Builder().url(server.url("/photo")).build()).execute().use { assertEquals("photo", it.body.string()) }
            assertEquals("secret", server.takeRequest().headers[header])
            assertNull(server.takeRequest().headers[header])
        }
    }
}
