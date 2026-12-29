package uk.co.gitwork.foundry.core.api

import okhttp3.HttpUrl
import okhttp3.OkHttpClient

private class Asked(val url: HttpUrl)

/**
 * Adds the header [sign] gives for an address, first of all, so what comes after sees the request as it's
 * sent. It never goes along when that address redirects: a photo may be kept by Google.
 */
fun OkHttpClient.Builder.signing(sign: (HttpUrl) -> Pair<String, String>?): OkHttpClient.Builder = apply {
    interceptors().add(0) { chain ->
        val request = chain.request().newBuilder().tag(Asked::class.java, Asked(chain.request().url))
        sign(chain.request().url)?.let { (name, value) -> request.header(name, value) }
        chain.proceed(request.build())
    }
    addNetworkInterceptor { chain ->
        val request = chain.request()
        val isRedirect = request.tag(Asked::class.java)?.url != request.url
        chain.proceed(if (isRedirect) request.newBuilder().removeHeader("Authorization").removeHeader("Cookie").build() else request)
    }
}
