package uk.co.gitwork.foundry.dispatch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.Dispatch
import uk.co.gitwork.foundry.core.model.DispatchApi
import uk.co.gitwork.foundry.core.model.DispatchConversationList
import uk.co.gitwork.foundry.core.model.Me
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.Navigator
import uk.co.gitwork.foundry.shell.Tab

/**
 * The Dispatch chat that's open. It belongs to the app, not to the Dispatch tab, so an answer keeps
 * arriving while you look at something else, and the chat is still there when you come back.
 */
class DispatchDesk(private val api: ApiClient, private val prefs: Prefs, private val scope: CoroutineScope) {
    var chat by mutableStateOf<DispatchChat?>(null)
        private set
    var history by mutableStateOf<DispatchConversationList?>(null)
        private set
    /** Nobody to ask about yet: not an Admin, and no client picked on this phone before. */
    var needsClient by mutableStateOf(false)
        private set

    private var opening: Job? = null

    /** Opens on the client last asked about, or the whole company for an Admin. */
    suspend fun open(me: Me?) {
        if (chat != null) return
        val slug = prefs.get(SLUG)
        val name = prefs.get(NAME)
        if (chat != null) return
        when {
            slug != null && name != null -> chat = made(slug, name)
            me?.isAdmin == true -> chat = made(Dispatch.COMPANY_SLUG, WHOLE_COMPANY)
            else -> needsClient = true
        }
    }

    /** Opens about a client, and a task of theirs when one was on screen. Keeps the chat if it's already about them. */
    fun open(clientSlug: String, clientName: String, taskId: String? = null) {
        if (chat?.clientSlug == clientSlug && taskId == null) return
        chat?.stop()
        chat = made(clientSlug, clientName, taskId)
    }

    /** A fresh chat, remembered as the one to open on. */
    fun start(clientSlug: String, clientName: String) {
        remember(clientSlug, clientName)
        chat?.stop()
        chat = made(clientSlug, clientName)
    }

    /** Puts an earlier chat on screen. */
    fun reopen(id: String) {
        opening?.cancel()
        opening = scope.launch {
            val current = chat ?: made("", "")
            current.stop()
            current.load(id)
            if (current.clientSlug.isNotEmpty()) chat = current
        }
    }

    /** Best effort: without it, there are simply no earlier chats to open. */
    suspend fun refreshHistory() {
        if (history == null) history = api.cached(DispatchApi.conversations())
        try { history = api.send(DispatchApi.conversations()) } catch (_: ApiError) { }
    }

    /** Gone at once, and back if Foundry refuses. The one on screen starts again. */
    suspend fun delete(id: String): ApiError? {
        val before = history
        history = before?.copy(conversations = before.conversations.filter { it.id != id })
        try { api.send(DispatchApi.deleteConversation(id)) } catch (failure: ApiError) { history = before; return failure }
        chat?.takeIf { it.conversationId == id }?.let { chat = made(it.clientSlug, it.clientName) }
        return null
    }

    /** Signing out: the chat goes with the person. */
    fun clear() {
        opening?.cancel()
        chat?.stop()
        chat = null
        history = null
        needsClient = false
    }

    private fun made(slug: String, name: String, taskId: String? = null) = DispatchChat(api, scope, slug, name, taskId, ::remember)

    private fun remember(slug: String, name: String) {
        scope.launch { prefs.set(SLUG, slug); prefs.set(NAME, name) }
    }

    companion object {
        const val WHOLE_COMPANY = "Whole company"
        private val SLUG = stringPreferencesKey("dispatch.client.slug")
        private val NAME = stringPreferencesKey("dispatch.client.name")
    }
}

/** "Ask Dispatch" from a client or one of their tasks. */
fun AppModel.askDispatch(navigator: Navigator, clientSlug: String, clientName: String, taskId: String? = null) {
    if (me?.canUseDispatch != true) return
    dispatch.open(clientSlug, clientName, taskId)
    navigator.select(Tab.DISPATCH)
}
