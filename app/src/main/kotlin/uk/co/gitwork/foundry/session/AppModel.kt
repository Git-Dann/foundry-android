package uk.co.gitwork.foundry.session

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.SnackbarHostState
import android.app.Application
import android.app.NotificationManager
import android.webkit.CookieManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.SingletonImageLoader
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.PortalSession
import uk.co.gitwork.foundry.core.api.PortalSignIn
import uk.co.gitwork.foundry.core.brand.BrandColours
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.model.SharedWords
import uk.co.gitwork.foundry.share.Shared
import uk.co.gitwork.foundry.core.model.Me
import uk.co.gitwork.foundry.core.model.SignIn
import uk.co.gitwork.foundry.core.model.SignInResponse
import uk.co.gitwork.foundry.core.model.SignedInUser
import uk.co.gitwork.foundry.core.model.cachedMe
import uk.co.gitwork.foundry.core.model.me
import uk.co.gitwork.foundry.dispatch.DispatchDesk
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.lock.AppLock
import uk.co.gitwork.foundry.notes.Recordings
import uk.co.gitwork.foundry.notifications.Bell
import uk.co.gitwork.foundry.notifications.Notices
import uk.co.gitwork.foundry.notifications.Push
import uk.co.gitwork.foundry.shell.AppRequest

/** Who is signed in, what they may do, and the client every screen talks to Foundry through. */
class AppModel(application: Application) : AndroidViewModel(application) {
    sealed interface Phase {
        data object Opening : Phase
        data object SignedOut : Phase
        data class SignedIn(val user: SignedInUser) : Phase
        /** A client, in the wikis their email opens. They have no Foundry account, so [me] stays null. */
        data class Client(val session: PortalSession) : Phase
    }

    private val app = application.foundry
    val api: ApiClient = app.api
    val portalApi: ApiClient = app.portalApi
    val prefs: Prefs = app.prefs

    var phase by mutableStateOf<Phase>(Phase.Opening)
        private set

    /** The person as Foundry sees them now, read again on every return to the app. */
    var me by mutableStateOf<Me?>(null)
        private set

    /**
     * Foundry's sentence when their business requires two-factor sign-in and they haven't set it up.
     * Until they do it answers nothing, so this covers the app. They stay signed in.
     */
    var twoFactorSetup by mutableStateOf<String?>(null)
        private set

    /** The email and password waiting for a code. Only in memory, so a restart starts signing in again. */
    var codeStep by mutableStateOf<CodeStep?>(null)

    /** [asked] is what Foundry said when it asked for the code. */
    class CodeStep(val email: String, val password: String, val asked: String)

    /** Short messages at the foot of whichever page is showing, with Undo where it makes sense. */
    val snackbar = SnackbarHostState()

    /** Holds the models that several pages share, and lets go of them at sign-out. */
    val session = Session()
    val recordings: Recordings = app.recordings
    val lock = AppLock(prefs)
    val clientBook = ClientBook(api) { canOpenClients }
    val bell = Bell(api) { read -> read.forEach { Notices.cancel(app, it) } }
    val dispatch = DispatchDesk(api, prefs, viewModelScope)

    /** Comments and replies begun and not sent, by what they're about, so leaving the page doesn't lose them. */
    val drafts = mutableStateMapOf<String, String>()

    /** Asked for from a notification or a shortcut, and not yet opened. */
    var pending by mutableStateOf<AppRequest?>(null)
    /** The Work tab should open its new to-do, or Home its search, as soon as it's on screen. */
    var wantsNewToDo by mutableStateOf(false)
    var wantsSearch by mutableStateOf(false)
    var wantsNewTask by mutableStateOf(false)
    /** Shared from another app, and being made into something. */
    var sharing by mutableStateOf<Shared?>(null)
    /** Words shared for a new to-do. */
    var toDoWords by mutableStateOf<SharedWords?>(null)
    /** Notes should start recording. */
    var wantsRecording by mutableStateOf(false)

    val user: SignedInUser? get() = (phase as? Phase.SignedIn)?.user
    val portalSession: PortalSession? get() = (phase as? Phase.Client)?.session
    val name: String get() = me?.displayName ?: user?.displayName.orEmpty()
    val brandSeed: Int get() = BrandColours.parse(me?.workspace?.accentHex) ?: BrandColours.GITWORK_BLUE

    /** Works out who was signed in. Signing in waits for it, so it never clears up after someone new. */
    private val opening = viewModelScope.launch {
        // Signed in needs a valid token and the person it was minted for. Either alone is signed out.
        val kept = withContext(Dispatchers.IO) { app.secrets.get(USER_KEY) }
        val user = withContext(Dispatchers.IO) {
            kept?.takeIf { api.credentials.current() != null }
                ?.let { runCatching { FoundryJson.decodeFromString<SignedInUser>(it) }.getOrNull() }
        }
        // Their sign-in ran out while the app was closed, so nothing was here to clear up after them.
        if (user == null && kept != null) eraseTraces()
        me = if (user == null) null else api.cachedMe() ?: Me.provisional(user)
        val client = if (user == null) withContext(Dispatchers.IO) { app.portal.current() } else null
        lock.open(isSignedIn = user != null || client != null)
        phase = if (user != null) Phase.SignedIn(user) else if (client != null) Phase.Client(client) else Phase.SignedOut
    }

    init {
        // A credential refused deep inside any request returns the whole app to sign-in at once.
        viewModelScope.launch { api.credentials.invalidated.collect { endSession(byPerson = false) } }
        viewModelScope.launch { api.twoFactorSetupNeeded.collect { if (user != null) twoFactorSetup = it } }
        viewModelScope.launch { app.portal.invalidated.collect { if (portalSession != null) endSession(byPerson = false) } }
    }

    fun can(permission: String) = me?.can(permission) == true

    /** A product this business has and this person may open. */
    fun sees(module: String) = me?.let { it.can(module) && it.hasProduct(module) } == true
    val isInternal: Boolean get() = me?.role != "GUEST"
    val canOpenClients: Boolean get() = me?.canOpenClients == true
    val canUseBackstage: Boolean get() = isInternal && sees("backstage")

    /** Monitors are served as part of Portal, so a business without Portal has none. */
    val canSeeMonitors: Boolean get() = isInternal && can("monitors") && me?.hasProduct("clients") == true

    val canUseAtlas: Boolean get() = me?.canUseAtlas == true

    /**
     * One box for everyone: the team's own sign-in first, then a client's. Someone who is neither
     * hears what the first said. [code] goes with it once Foundry has asked for one.
     */
    suspend fun signIn(email: String, password: String, code: String? = null) {
        val address = email.trim()
        val refusal = try {
            return complete(api.send(SignIn.password(address, password, code)))
        } catch (error: ApiError.Rejected) {
            // Asked for a code, they're one of the team: trying their portal too would only spend one
            // of the few tries they get.
            if (code != null) throw error
            error
        }
        val portal = try { app.portalApi.portalSignIn(address, password) } catch (_: ApiError.Rejected) { throw refusal }
        when (portal) {
            is PortalSignIn.Client -> complete(portal.session)
            PortalSignIn.Staff -> throw refusal
        }
    }

    private suspend fun complete(client: PortalSession) {
        opening.join()
        withContext(Dispatchers.IO) { app.portal.store(client) }
        phase = Phase.Client(client)
    }

    /** Opens one of the client's wikis; null goes back to the list of them. */
    fun choose(wiki: PortalSession.Wiki?) {
        val session = portalSession?.copy(chosen = wiki?.token) ?: return
        phase = Phase.Client(session)
        viewModelScope.launch(Dispatchers.IO) { app.portal.store(session) }
    }

    /** The browser's sign-in hands back the same 30-day token the iPhone and Mac apps use. */
    suspend fun signIn(token: String) {
        store(token)
        try {
            val me = api.me()
            finish(SignedInUser(me.id, me.email, me.name, me.role, me.permissions), me)
        } catch (error: ApiError) {
            api.credentials.clear()
            throw error
        }
    }

    private suspend fun complete(response: SignInResponse) {
        store(response.token)
        finish(response.user, null)
        refresh()
    }

    private suspend fun store(token: String) {
        opening.join()
        try {
            withContext(Dispatchers.IO) { api.credentials.store(token) }
        } catch (_: CredentialStore.Refused) {
            throw ApiError.Rejected("Foundry sent a sign-in this app can\u2019t use. Update the app and try again.")
        }
    }

    private suspend fun finish(user: SignedInUser, known: Me?) {
        withContext(Dispatchers.IO) { app.secrets.set(USER_KEY, FoundryJson.encodeToString(user)) }
        me = known ?: Me.provisional(user)
        codeStep = null
        phase = Phase.SignedIn(user)
    }

    /** Offline or a blip: keep what we had. A refused credential has already signed out. */
    suspend fun refresh() {
        if (user == null) return
        try {
            me = api.me()
            // It answered, so two-factor is set up, or no longer asked for.
            twoFactorSetup = null
        } catch (_: ApiError) { }
    }

    fun signOut() { viewModelScope.launch { endSession(byPerson = true) } }

    private suspend fun endSession(byPerson: Boolean) {
        // Their sign-in running out mustn't cut a meeting short: that recording goes on until it's stopped.
        recordings.stop(alsoRecording = byPerson)
        phase = Phase.SignedOut
        lock.clear()
        me = null
        twoFactorSetup = null
        codeStep = null
        pending = null
        wantsNewToDo = false
        wantsSearch = false
        wantsNewTask = false
        sharing = null
        toDoWords = null
        wantsRecording = false
        clientBook.clear()
        bell.clear()
        session.viewModelStore.clear()
        dispatch.clear()
        drafts.clear()
        eraseTraces()
    }

    /** Nothing kept for this person outlives their session on this phone. */
    private suspend fun eraseTraces() {
        // Put together while there's still a credential to say it with; sent when everything else has gone.
        val goodbye = withContext(Dispatchers.IO) { Push.farewell(app) }
        withContext(Dispatchers.IO) {
            File(app.cacheDir, "shared").deleteRecursively()
            File(app.cacheDir, "captures").deleteRecursively()
            api.credentials.clear()
            app.portal.clear()
            app.portalApi.cache.clear()
            app.secrets.remove(USER_KEY)
            api.cache.clear()
            prefs.forgetPerson()
        }
        SingletonImageLoader.get(app).run { memoryCache?.clear(); diskCache?.clear() }
        SignedInExtras.clear(app)
        app.getSystemService(NotificationManager::class.java).cancelAll()
        CookieManager.getInstance().removeAllCookies(null)
        if (goodbye != null) viewModelScope.launch { goodbye() }
    }

    private companion object { const val USER_KEY = "session.user.v1" }
}

class Session : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

/** One model for every page that asks, until sign-out: Home and the lists behind its figures show the same thing. */
@Composable
inline fun <reified T : ViewModel> sessionModel(crossinline make: (AppModel) -> T): T {
    val app = LocalApp.current
    return viewModel(app.session, key = "${app.portalSession?.fingerprint ?: app.user?.id}:${T::class.java.name}") { make(app) }
}

val LocalApp = staticCompositionLocalOf<AppModel> { error("No AppModel") }
