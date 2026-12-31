package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.send

/** The person a mobile token was minted for. */
@Serializable
data class SignedInUser(
    val id: String,
    val email: String,
    val name: String? = null,
    val role: String,
    val permissions: List<String> = emptyList(),
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: email
}

@Serializable
data class SignInResponse(val token: String, val user: SignedInUser)


object SignIn {
    /** A Google ID token, exchanged for a Foundry token. */
    fun google(idToken: String): Endpoint<SignInResponse> =
        send(HttpMethod.POST, "api/auth/mobile-callback", googleBody(idToken), authenticated = false)

    /**
     * Everyone at another business, and Gitwork's guests. Gitwork's own staff use Google.
     *
     * [code] is for someone with two-factor sign-in, once Foundry has asked for it
     * ([ApiError.CodeNeeded]): the six digits from their authenticator app, or a recovery code, as
     * typed. Each works once, so it's sent once and never kept.
     */
    fun password(email: String, password: String, code: String? = null): Endpoint<SignInResponse> =
        send(HttpMethod.POST, "api/auth/mobile-password", passwordBody(email, password, code), authenticated = false)

    private fun googleBody(idToken: String) = mapOf("idToken" to idToken)
    private fun passwordBody(email: String, password: String, code: String?) =
        mapOf("email" to email, "password" to password) + if (code == null) emptyMap() else mapOf("code" to code.trim())
}

/**
 * The signed-in person as Foundry sees them right now (`GET /api/me`). Read on launch and on every
 * return to the app, so a role, a permission or a product switched off changes the app at once.
 */
@Serializable
data class Me(
    val id: String,
    val email: String,
    val name: String? = null,
    val avatarUrl: String? = null,
    val role: String,
    /** What the role is called in this business. */
    val roleLabel: String,
    val permissions: List<String>,
    val hrCoversEveryone: Boolean,
    val showDevRates: Boolean,
    /** Products this business has switched on; null means all of them. */
    val workspaceModules: List<String>? = null,
    val isPlatformAdmin: Boolean,
    val home: Home,
    val workspace: Workspace,
) {
    @Serializable
    data class Workspace(
        val id: String,
        val slug: String,
        val name: String,
        val productName: String,
        val isGitwork: Boolean,
        /** `#RRGGBB`, or null for Foundry's own blue. */
        val accentHex: String? = null,
        val logoLightUrl: String? = null,
        val logoDarkUrl: String? = null,
        val markUrl: String? = null,
    )

    /** The dashboard to draw, already filtered to what the person may see. */
    @Serializable
    data class Home(
        /** guest · team · hr · agency */
        val preset: String,
        /** Block ids in order. Unknown ids are skipped, so the web can add blocks safely. */
        val blocks: List<String>,
        val tabs: Boolean,
        val own: Boolean,
    )

    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: email
    val firstName: String? get() = name?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotEmpty() }

    fun can(permission: String): Boolean = role == "SUPER_ADMIN" || permission in permissions
    fun hasProduct(module: String): Boolean = workspaceModules?.contains(module) ?: true

    /**
     * Clients, their boards and their wikis are Portal: the permission, in a business that has it. HR has
     * Backstage without it, so for them the app has no Clients tab, as on the web.
     */
    val canOpenClients: Boolean get() = can("clients") && hasProduct("clients")

    /** Spending AI: a summary written again, a scan started. */
    val canGenerateAi: Boolean get() = isAdmin || can("ai.generate")

    /** Dispatch needs its permission and Portal (it reads the client book), as on the server. */
    val canUseDispatch: Boolean get() = role == "SUPER_ADMIN" || ("dispatch.use" in permissions && "clients" in permissions)

    /**
     * Atlas answers the business's own people. Foundry checks again on every request, and refuses a
     * business that isn't connected to one; this only decides whether to ask.
     */
    val canUseAtlas: Boolean get() = role in setOf("SUPER_ADMIN", "ADMIN", "STAFF", "DEVELOPER") && hasProduct("clients")
    val isAdmin: Boolean get() = role == "ADMIN" || role == "SUPER_ADMIN"

    companion object {
        /**
         * Who the person is from what sign-in already said, until `/api/me` answers. It never grants
         * more than the token did.
         */
        fun provisional(user: SignedInUser): Me {
            val preset = preset(user.role, user.permissions)
            return Me(
                id = user.id, email = user.email, name = user.name, role = user.role, roleLabel = roleLabel(user.role),
                permissions = user.permissions, hrCoversEveryone = false, showDevRates = false, isPlatformAdmin = false,
                home = Home(preset, defaultBlocks(preset), tabs = preset == "agency", own = false),
                workspace = Workspace(id = "", slug = "", name = "Foundry", productName = "Foundry", isGitwork = false),
            )
        }

        /** The web's `hqPresetFor` (src/lib/hq-tiles.ts). */
        fun preset(role: String, permissions: List<String>): String {
            if (role == "GUEST") return "guest"
            if (role == "ADMIN" || role == "SUPER_ADMIN") return "agency"
            if (role == "DEVELOPER") return "team"
            val clients = "clients" in permissions
            if (clients && "seeAllClients" !in permissions) return "team"
            if (!clients && listOf("hr.manage", "backstage.approve", "backstage.expenses").any { it in permissions }) return "hr"
            return "agency"
        }

        private val tiles = listOf("clients", "mail", "calendar", "pulse", "care", "docs", "launchpad", "team-leave", "expenses", "hr")

        /** The web's `defaultLayout` (src/lib/hq-layout.ts). */
        fun defaultBlocks(preset: String): List<String> = when (preset) {
            "team" -> listOf("today", "my-day")
            "hr" -> listOf("hr", "team-leave", "expenses").let { first -> listOf("today", "needs-you", "desk") + first + (tiles - first.toSet()) }
            "guest" -> tiles
            else -> listOf(
                "today", "needs-you", "desk", "standups", "clients", "mail", "calendar", "pulse", "care",
                "docs", "launchpad", "team-leave", "expenses", "hr", "agentic",
            )
        }

        fun roleLabel(role: String): String = when (role) {
            "SUPER_ADMIN" -> "Super Admin"
            "ADMIN" -> "Admin"
            "STAFF" -> "Staff"
            "DEVELOPER" -> "Developer"
            "GUEST" -> "Guest"
            else -> role.lowercase().replaceFirstChar(Char::uppercase)
        }
    }
}

@Serializable private data class MeEnvelope(val me: Me)

private val meEndpoint: Endpoint<MeEnvelope> = get("api/me")
suspend fun ApiClient.me(): Me = send(meEndpoint).me
/** Who the person was the last time `/api/me` answered, for opening offline. */
suspend fun ApiClient.cachedMe(): Me? = cached(meEndpoint)?.me
