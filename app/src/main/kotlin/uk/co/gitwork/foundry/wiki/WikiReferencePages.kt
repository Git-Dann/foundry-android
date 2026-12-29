package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import uk.co.gitwork.foundry.core.model.MarkdownMark
import uk.co.gitwork.foundry.core.model.WikiPageDraft
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import java.time.Instant
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Api
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.Brand
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.ClientWiki.ApiDocs
import uk.co.gitwork.foundry.core.model.ClientWiki.Platform
import uk.co.gitwork.foundry.core.model.WikiFiles
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.core.text.Markdown
import uk.co.gitwork.foundry.core.text.preview
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.BrandMark
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.Fact
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.rememberFileOpener

// Pages

@Composable
fun TextPagesPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    val pages = wiki.textPages.pages
    val writes = model.rights.files
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) TextPageForm(model, null) { adding = false }
    DetailPage("Pages", navigator::back, floatingActionButton = { if (writes) AddButton("New page") { adding = true } }) { padding ->
        WikiList(padding, { model.load() }, writes, empty = if (pages.isEmpty()) "No pages yet" to "Notes, rules and anything worth keeping, written by you or ${if (model.isClient) "the team" else "the client"}." else null) {
            cards(pages, "pages") { page, cell ->
                WikiCard(cell, { navigator.open(WikiPageRoute(model.slug, WikiSectionId.PAGES, page.id)) }) {
                    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                    Text(page.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(page.firstWords, Modifier.padding(top = 4.dp), quiet, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    Text(listOfNotNull(page.updatedAt?.let(::day), "Team only".takeIf { page.teamOnly == true }).joinToString(" \u00B7 "), Modifier.padding(top = 12.dp), quiet, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

internal val ClientWiki.TextPage.firstWords: String
    get() = Markdown.preview(content.orEmpty()).removePrefix(title).trim().ifEmpty { "No additional text" }

@Composable
fun TextPagePage(model: WikiModel, wiki: ClientWiki, id: String) {
    val page = wiki.textPages.pages.firstOrNull { it.id == id } ?: return GonePage("Pages")
    val by = (page.updatedByName ?: page.createdByName)?.let { "Edited by $it, " } ?: "Edited "
    val navigator = LocalNavigator.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    ReaderPage(page.title, page.content.orEmpty(), page.updatedAt?.let { by + ago(it) }, if (model.isClient) null else model.webUrl("pages", page.id), folds = true) {
        if (model.rights.files) {
            IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, "Edit") }
            OverflowMenu(listOf(MenuAction("Delete page", Icons.Rounded.Delete, destructive = true) { deleting = true }))
        }
    }
    if (editing) TextPageForm(model, page) { editing = false }
    if (deleting) ConfirmDialog(
        "Delete \u201C${page.title.ifBlank { "Untitled" }}\u201D?",
        if (model.isClient) "It goes for the team too. They can put it back if you change your mind." else "It goes for ${model.name} too. You can put it back on the web.", "Delete", onDismiss = { deleting = false },
    ) {
        deleting = false
        model.now { deletePage(id) }
        navigator.back()
    }
}

/** Words with a button for each mark they can have. */
@Composable
internal fun MarkdownEditor(words: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
    Row(Modifier.padding(horizontal = PageMargin)) {
        listOf(
            Triple(MarkdownMark.HEADING, Icons.Rounded.Title, "Heading"), Triple(MarkdownMark.BOLD, Icons.Rounded.FormatBold, "Bold"),
            Triple(MarkdownMark.BULLETS, Icons.AutoMirrored.Rounded.FormatListBulleted, "Bulleted list"), Triple(MarkdownMark.NUMBERS, Icons.Rounded.FormatListNumbered, "Numbered list"),
        ).forEach { (mark, icon, label) ->
            IconButton({
                val marked = mark.applied(words.text, words.selection.min, words.selection.max)
                onChange(TextFieldValue(marked.text, TextRange(marked.start, marked.end)))
            }) { Icon(icon, label) }
        }
    }
    OutlinedTextField(
        words, onChange, Modifier.fillMaxWidth().padding(horizontal = PageMargin), label = { Text("Page") }, minLines = 10,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

/** A page's title and words, with a button for each mark it can have. Only what's changed is sent, and never over someone's newer words. */
@Composable
private fun TextPageForm(model: WikiModel, editing: ClientWiki.TextPage?, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf(editing?.title.orEmpty()) }
    var words by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(editing?.content.orEmpty())) }
    var teamOnly by rememberSaveable { mutableStateOf(editing?.teamOnly == true) }
    // As it was when the form opened, whatever arrives while it's open.
    val base by rememberSaveable(stateSaver = savedForm()) { mutableStateOf(editing?.updatedAt?.toString()) }
    val wasTitle = rememberSaveable { editing?.title.orEmpty() }
    val wasWords = rememberSaveable { editing?.content.orEmpty() }
    val wasTeamOnly = rememberSaveable { editing?.teamOnly == true }
    FormScreen(
        if (editing == null) "New page" else "Edit page", "Save", onDismiss, edited = title != wasTitle || words.text != wasWords || teamOnly != wasTeamOnly, canSave = title.isNotBlank(),
        onSave = {
            model.savePage(editing?.id, WikiPageDraft(
                title = title.trim().takeIf { editing == null || it != wasTitle }, content = words.text.takeIf { editing == null || it != wasWords },
                baseUpdatedAt = base?.let(Instant::parse), teamOnly = teamOnly.takeIf { !model.isClient && it != wasTeamOnly },
            ))
        },
    ) {
        TextFieldRow("Title", title, { title = it })
        MarkdownEditor(words) { words = it }
        if (!model.isClient) SwitchRow("Team only", teamOnly, supporting = "Kept off ${model.name}\u2019s copy") { teamOnly = it }
    }
}

// Docs

@Composable
fun DocsPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    val pages = wiki.visibleDocPages
    DetailPage("Docs", navigator::back) { padding ->
        WikiList(padding, { model.load() }, empty = if (pages.isEmpty()) "No docs yet" to "Docs written on the web appear here." else null) {
            cards(pages, "docs") { page, cell ->
                val endpoints = page.apiDocs?.endpoints?.size ?: 0
                WikiCard(cell, { navigator.open(WikiPageRoute(model.slug, WikiSectionId.DOCS, page.id)) }) {
                    CardHead(start = { Icon(page.icon, null, tint = MaterialTheme.colorScheme.primary) })
                    CardWords(page.displayTitle, if (endpoints > 0) (if (endpoints == 1) "1 endpoint" else "$endpoints endpoints") else page.updatedAt?.let { "Updated ${ago(it)}" })
                }
            }
        }
    }
}

private val ClientWiki.DocPage.icon: ImageVector get() = when {
    apiDocs != null -> Icons.Rounded.Api
    section == "ia" -> Icons.Rounded.AccountTree
    else -> Icons.AutoMirrored.Rounded.MenuBook
}

/** A doc to read, the API reference, or one of its endpoints. */
@Composable
fun DocPage(model: WikiModel, wiki: ClientWiki, id: String, endpoint: String?) {
    val page = wiki.visibleDocPages.firstOrNull { it.id == id } ?: return GonePage("Docs")
    val url = model.webUrl(page.section)
    val api = page.apiDocs ?: return ReaderPage(page.displayTitle, page.markdown.orEmpty(), page.updatedAt?.let { "Updated ${ago(it)}" }, url)
    if (endpoint != null) return api.endpoints?.firstOrNull { it.id == endpoint }?.let { EndpointPage(it) } ?: GonePage("Endpoint")
    val navigator = LocalNavigator.current
    ApiPage(model, page.displayTitle, api, url) { part -> navigator.open(WikiPageRoute(model.slug, WikiSectionId.DOCS, id, part)) }
}

@Composable
private fun ApiPage(model: WikiModel, title: String, docs: ApiDocs, url: String, open: (endpoint: String) -> Unit) {
    val context = LocalContext.current
    val copy = rememberCopy()
    val endpoints = docs.endpoints.orEmpty()
    DetailPage(title, LocalNavigator.current::back, actions = { ShareButton(url, title) }) { padding ->
        WikiList(padding, { model.load() }, empty = if (endpoints.isEmpty() && docs.description.isNullOrBlank()) "No endpoints yet" to "They\u2019re added on the web." else null) {
            if (!docs.description.isNullOrBlank()) item("about") { TextCard(Modifier.padding(bottom = 16.dp)) { MarkdownText(docs.description.orEmpty()) } }
            item("facts") {
                val website = webAddress(docs.websiteUrl)
                Column {
                    Facts(listOf(
                        Fact("Environment", docs.environment?.replaceFirstChar(Char::uppercase)), Fact("Version", docs.specVersion),
                        website?.let { Fact(docs.websiteLabel?.ifBlank { null } ?: "Website", hostOf(it)) { openWeb(context, it) } },
                    ))
                }
            }
            val servers = docs.servers.orEmpty()
            if (servers.isNotEmpty()) header("Servers")
            group(servers, { "server:${it.url}" }) { server, position ->
                GroupRow(position = position, overline = server.label?.ifBlank { null }?.let { { Text(it) } }, onClick = { copy("Server", server.url) }) { Code(server.url) }
            }
            endpoints.groupBy { it.tag?.ifBlank { null } ?: "Endpoints" }.forEach { (tag, rows) ->
                header(tag)
                group(rows, { it.id }) { endpoint, position ->
                    GroupRow(
                        position = position, overline = { Method(endpoint.method) }, supporting = endpoint.summary?.ifBlank { null }?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
                        trailing = if (endpoint.auth == true) { { Icon(Icons.Rounded.Lock, "Needs authentication") } } else null,
                        onClick = { open(endpoint.id) },
                    ) { Code(endpoint.path) }
                }
            }
        }
    }
}

@Composable
private fun Code(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)

@Composable
private fun Method(method: String) = Text(
    method.uppercase(), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
    color = when (method.uppercase()) {
        "GET" -> MaterialTheme.colorScheme.primary
        "POST" -> FoundryTheme.severity.success
        "PUT", "PATCH" -> FoundryTheme.severity.warning
        "DELETE" -> FoundryTheme.severity.danger
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    },
)

@Composable
private fun EndpointPage(endpoint: ApiDocs.ApiEndpoint) {
    DetailPage(endpoint.path, LocalNavigator.current::back) { padding ->
        WikiList(padding, {}) {
            item("about") {
                TextCard(Modifier.padding(bottom = 16.dp)) {
                    Method(endpoint.method)
                    SelectionContainer { Code(endpoint.path) }
                    endpoint.summary?.ifBlank { null }?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            item("facts") { Column { Facts("Authentication" to if (endpoint.auth == true) "Required" else "None", "Operation" to endpoint.operationId) } }
            val parameters = endpoint.parameters.orEmpty()
            if (parameters.isNotEmpty()) header("Parameters")
            group(parameters, { it.id }) { parameter, position ->
                GroupRow(
                    position = position, overline = { Text(listOfNotNull(parameter.location?.replaceFirstChar(Char::uppercase), "required".takeIf { parameter.required == true }).joinToString(", ")) },
                    supporting = parameter.description?.ifBlank { null }?.let { { Text(it) } },
                ) { Code(parameter.name) }
            }
            listOf("Request body" to endpoint.requestBody, "Response" to endpoint.responseExample).forEach { (title, text) ->
                if (text.isNullOrBlank()) return@forEach
                header(title)
                item(title) { TextCard { SelectionContainer(Modifier.horizontalScroll(rememberScrollState())) { Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, softWrap = false) } } }
            }
        }
    }
}

// Platforms

@Composable
fun PlatformsPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    val platforms = wiki.platforms.platforms
    DetailPage("Platforms", navigator::back) { padding ->
        WikiList(padding, { model.load() }, empty = if (platforms.isEmpty()) "No platforms" to if (model.isClient) "Your apps and sites appear here." else "Platforms added in Portal appear here." else null) {
            cards(platforms, "platforms") { platform, cell ->
                val where = platform.url?.ifBlank { null }?.let(::hostOf) ?: platform.platformType?.ifBlank { null } ?: "No link yet"
                WikiCard(cell, { navigator.open(WikiPageRoute(model.slug, WikiSectionId.PLATFORMS, platform.id)) }) {
                    CardHead(start = { ToolMark(Brand.of(platform.url) ?: Brand.ofPlatform(platform.platformType), platformIcon(platform.platformType)) }) {
                        if (platform.hasLogins == true) Icon(Icons.Rounded.Lock, "Sign-in details held by Gitwork", Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    CardWords(platform.name, listOfNotNull(where, platform.renewsOn?.let { "Renews ${utcDay(it)}" }).joinToString("\n"), lines = 3)
                }
            }
        }
    }
}

@Composable
fun PlatformPage(model: WikiModel, wiki: ClientWiki, id: String) {
    val platform = wiki.platforms.platforms.firstOrNull { it.id == id } ?: return GonePage("Platforms")
    val links = platform.webLinks
    DetailPage(platform.name, LocalNavigator.current::back, subtitle = platform.platformType?.ifBlank { null }) { padding ->
        WikiList(padding, { model.load() }) {
            if (links.isNotEmpty()) header("Links")
            group(links, { it.toString() }) { (title, link), position -> LinkRow(title, link, position) }
            platform.renewsOn?.let { on ->
                header("Renewal")
                item("renewal") { Column { Facts("Renews" to Dates.full(utcDate(on)), "Note" to platform.renewalNote) } }
            }
            header("Sign-in details")
            item("logins") {
                GroupRow(if (platform.hasLogins == true) "Gitwork holds sign-in details" else "No sign-in details held", leading = if (platform.hasLogins == true) { { Icon(Icons.Rounded.Lock, null) } } else null)
                GroupNote(if (model.isClient) "Kept safe by the team. They\u2019re never shown here." else "Sign-in details are never sent to the wiki. The team reads them in Portal.")
            }
        }
    }
}

internal val Platform.webLinks: List<Pair<String, String>>
    get() = (listOf("Production" to url, "Staging" to stagingUrl, "Repository" to repoUrl) + links.orEmpty().map { it.label.ifBlank { "Link" } to it.url })
        .mapNotNull { (title, link) -> webAddress(link)?.let { title to it } }

/** What it is, from where it lives, then from what it's called. */
private fun platformIcon(type: String?): ImageVector {
    val kind = type.orEmpty().trim().uppercase().replace('_', ' ')
    return when {
        kind in listOf("AMAZON FIRE TV", "FIRETV", "FIRE TV") -> Icons.Rounded.Tv
        kind.startsWith("ANALYTICS") -> Icons.Rounded.Analytics
        "API" in kind || "BACKEND" in kind -> Icons.Rounded.Api
        kind in listOf("ADMIN PANEL", "ADMIN") -> Icons.Rounded.AdminPanelSettings
        kind in listOf("MOBILE APP", "MOBILE") -> Icons.Rounded.Smartphone
        else -> Icons.Rounded.Language
    }
}

/** A tool's own logo, or an icon of what it is when it isn't anyone's. */
@Composable
private fun ToolMark(brand: Brand?, icon: ImageVector) =
    if (brand != null) BrandMark(brand, size = 36.dp) else Icon(icon, null, Modifier.size(32.dp), MaterialTheme.colorScheme.primary)

// Resources

@Composable
fun ResourcesPage(model: WikiModel, wiki: ClientWiki) {
    val api = LocalApp.current.api
    val context = LocalContext.current
    val opener = rememberFileOpener()
    val documents = wiki.documents.documents
    DetailPage("Resources", LocalNavigator.current::back) { padding ->
        WikiList(padding, { model.load() }, empty = if (documents.isEmpty()) "No resources" to "Files and links added on the web appear here." else null) {
            cards(documents, "resources") { document, cell ->
                val path = WikiFiles.document(model.door, document.id)
                val url = if (document.isFile) null else api.absoluteUrl(document.url)
                WikiCard(
                    cell, if (document.isFile) ({ opener.open(path, document.fileName ?: document.title) }) else url?.let { { openWeb(context, it) } },
                    url?.let { linkActions(document.title, it) }.orEmpty(),
                ) {
                    CardHead(start = { ToolMark(if (document.isFile) null else Brand.of(document.url), document.icon) }) {
                        if (opener.busy == path) LoadingIndicator(Modifier.size(24.dp)) else if (url != null) WebArrow()
                    }
                    CardWords(document.title, listOfNotNull(document.words.joinToString(" \u00B7 ").ifEmpty { null }, document.addedAt?.let(::day)).joinToString("\n"), lines = 3)
                }
            }
        }
    }
}

private val ClientWiki.Document.site: String get() = host ?: url?.let(::hostOf).orEmpty()

internal val ClientWiki.Document.words: List<String> get() = when (kind.uppercase()) {
    "FOUNDRY" -> listOf("Foundry document")
    "FILE" -> listOfNotNull(fileName, fileSize?.let(::fileSize))
    else -> listOfNotNull(site.ifEmpty { null })
}

internal fun fileSize(bytes: Long): String = when {
    bytes < 1000 -> "$bytes bytes"
    bytes < 1_000_000 -> "${bytes / 1000} kB"
    else -> "%.1f MB".format(bytes / 1_000_000.0)
}

private val ClientWiki.Document.icon: ImageVector get() = when (kind.uppercase()) {
    "FOUNDRY" -> Icons.Rounded.Description
    "FILE" -> when (fileName.orEmpty().substringAfterLast('.', "").lowercase()) {
        "pdf" -> Icons.Rounded.PictureAsPdf
        "png", "jpg", "jpeg", "heic", "gif", "webp" -> Icons.Rounded.Image
        "zip" -> Icons.Rounded.FolderZip
        "xls", "xlsx", "csv", "numbers" -> Icons.Rounded.TableChart
        "ppt", "pptx", "key" -> Icons.Rounded.Slideshow
        "mp4", "mov" -> Icons.Rounded.Movie
        "doc", "docx", "txt", "md" -> Icons.Rounded.Description
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }
    else -> Icons.Rounded.Link
}
