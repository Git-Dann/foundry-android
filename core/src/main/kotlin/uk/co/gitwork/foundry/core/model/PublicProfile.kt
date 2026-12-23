package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.get

/**
 * The signed-in person's own public page and business card (`GET /api/staff/me/public-profile`).
 * Only what the app shows is read; the page is edited on the web.
 */
@Serializable
data class MyPublicProfile(
    /** The page is switched on. Only the person can switch it on. */
    val enabled: Boolean,
    val slug: String,
    val headline: String,
    val bookingUrl: String,
    val preview: Preview,
) {
    @Serializable
    data class Preview(val name: String, val company: String, val avatarUrl: String? = null)

    /** Something to share: the page is on and has an address. */
    val isShareable: Boolean get() = enabled && slug.isNotEmpty()
}

object PublicProfileApi {
    fun mine(): Endpoint<MyPublicProfile> = get("api/staff/me/public-profile")
}

/** A person's public page (`/u/<slug>`), the address their QR code holds. */
fun ApiClient.publicProfileUrl(slug: String): String =
    baseUrl.newBuilder().addPathSegment("u").addPathSegment(slug).build().toString()

/** Where the web edits your profile and card (Settings, Account). */
val ApiClient.accountSettingsUrl: String get() = baseUrl.newBuilder().addPathSegments("app/settings/account").build().toString()
