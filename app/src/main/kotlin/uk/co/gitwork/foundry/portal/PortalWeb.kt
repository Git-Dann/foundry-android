package uk.co.gitwork.foundry.portal

import androidx.activity.compose.BackHandler
import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalPageMenu
import uk.co.gitwork.foundry.ui.pageBarColours
import uk.co.gitwork.foundry.wiki.WikiModel
import uk.co.gitwork.foundry.wiki.webId

/** Whether an address may load beside the client's sign-in: their wiki on Foundry, and nothing else. */
internal fun staysInWiki(address: String, base: HttpUrl): Boolean {
    val url = address.toHttpUrlOrNull() ?: return false
    // OkHttp has already worked out any "..", so the first segment is where it really goes.
    return url.isHttps && url.host == base.host && url.port == base.port && url.pathSegments.first() == "wiki" && url.pathSegments.size > 2
}

/** A section only the web draws, signed in with the same session. Links out of the wiki open in the browser. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PortalWebPage(model: WikiModel, wiki: ClientWiki, section: WikiSectionId) {
    val app = LocalApp.current
    val session = app.portalSession ?: return
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    // Back goes through the pages they opened here first, then leaves.
    var web by remember { mutableStateOf<WebView?>(null) }
    var goesBack by remember { mutableStateOf(false) }
    BackHandler(goesBack) { web?.goBack() }
    val address = remember(section) { model.webUrl(section.webId(wiki)) }
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(section.title) }, navigationIcon = { LocalPageMenu.current?.invoke() ?: BackButton(LocalNavigator.current::back) }, colors = pageBarColours())
        },
        containerColor = FoundryTheme.page,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (failed) EmptyState("Couldn\u2019t load ${section.title}", "Check your connection, then try again in a moment.", action = "Try again") { failed = false; loading = true; attempt++ }
            else androidx.compose.runtime.key(attempt) {
                AndroidView(
                    factory = {
                        WebView(it).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val link = request.url.toString()
                                    if (staysInWiki(link, model.api.baseUrl)) return false
                                    if (request.hasGesture()) openWeb(context, link)
                                    return true
                                }
                                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { goesBack = view.canGoBack() }
                                override fun onPageFinished(view: WebView, url: String) { loading = false }
                                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) { if (request.isForMainFrame) failed = true }
                                // The site's own error page is no use here.
                                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) { if (request.isForMainFrame) failed = true }
                            }
                            val jar = CookieManager.getInstance()
                            jar.setAcceptCookie(true)
                            jar.setAcceptThirdPartyCookies(this, false)
                            session.webCookies.forEach { cookie -> jar.setCookie(model.api.baseUrl.toString(), cookie) }
                            loadUrl(address)
                            web = this
                        }
                    },
                    modifier = Modifier.fillMaxSize(), onRelease = { web = null; goesBack = false; it.destroy() },
                )
            }
            if (loading && !failed) LoadingState()
        }
    }
}
