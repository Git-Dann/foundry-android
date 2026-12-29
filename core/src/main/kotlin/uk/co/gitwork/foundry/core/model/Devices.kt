package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.send

/** Where this phone's push messages come from. The server holds it, so nothing about the project is in the app. */
@Serializable
data class PushConfig(
    val configured: Boolean = false,
    val projectId: String? = null,
    val applicationId: String? = null,
    val apiKey: String? = null,
    val senderId: String? = null,
) {
    val isUsable: Boolean get() = configured && listOf(projectId, applicationId, apiKey, senderId).none { it.isNullOrBlank() }
}

/** This phone, as somewhere to send notifications. [portal] is a client's own wiki; without it, the team's. */
object DevicesApi {
    fun pushConfig(portal: WikiDoor.Client?): Endpoint<PushConfig> =
        get(portal?.path("devices/android-config") ?: "api/devices/android-config")

    fun register(token: String, build: String, version: String, portal: WikiDoor.Client?): Endpoint<Empty> =
        send(HttpMethod.POST, portal?.path("devices") ?: "api/devices/register", Device(token, build, version))

    fun forget(token: String, portal: WikiDoor.Client?): Endpoint<Empty> =
        send(HttpMethod.DELETE, portal?.path("devices") ?: "api/devices/me", mapOf("token" to token))

    @Serializable
    private data class Device(val token: String, val appBuild: String, val appVersion: String, val platform: String = "android", val environment: String = "production")
}
