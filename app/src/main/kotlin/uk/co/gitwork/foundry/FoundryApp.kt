package uk.co.gitwork.foundry

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ResponseCache
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.SecretStore
import uk.co.gitwork.foundry.notes.Recordings
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.KeystoreSecretStore
import uk.co.gitwork.foundry.session.Prefs
import java.io.File

/** The app's one client, credential and preferences, shared by the screens and the check for news. */
open class FoundryApp : Application(), SingletonImageLoader.Factory {
    open val secrets: SecretStore by lazy { KeystoreSecretStore(this) }
    val prefs by lazy { Prefs(this) }
    private val http by lazy { OkHttpClient.Builder().apply { Samples.interceptor?.let(::addInterceptor) }.build() }
    val api by lazy { ApiClient(BASE_URL.toHttpUrl(), CredentialStore(secrets), ResponseCache(File(cacheDir, "responses")), http) }

    val recordings by lazy { Recordings(this) }

    /**
     * People's photos and the sound of a note are Foundry's own and need the token. No other host is ever
     * sent it: it's added only for Foundry's address, and OkHttp drops it if that redirects anywhere else.
     */
    val signedInHttp: OkHttpClient by lazy {
        http.newBuilder().apply { interceptors().add(0) { chain ->
            val request = chain.request()
            val token = api.credentials.current()?.takeIf { request.url.isHttps && request.url.host == api.baseUrl.host }
            chain.proceed(if (token == null) request else request.newBuilder().header("Authorization", "Bearer ${token.raw}").build())
        } }.build()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { signedInHttp })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .crossfade(true)
        .build()

    companion object {
        const val BASE_URL = "https://foundry.gitwork.co.uk/"
    }
}

val Context.foundry: FoundryApp get() = applicationContext as FoundryApp
