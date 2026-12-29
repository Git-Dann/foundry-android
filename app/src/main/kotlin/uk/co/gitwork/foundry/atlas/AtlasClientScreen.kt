package uk.co.gitwork.foundry.atlas

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.AtlasApi
import uk.co.gitwork.foundry.core.model.AtlasEvidence
import uk.co.gitwork.foundry.core.model.AtlasFolder
import uk.co.gitwork.foundry.core.model.AtlasReply
import uk.co.gitwork.foundry.core.model.AtlasSource
import uk.co.gitwork.foundry.core.model.atlas
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.dispatch.AboveKeyboard
import uk.co.gitwork.foundry.dispatch.QuestionBox
import uk.co.gitwork.foundry.dispatch.Thinking
import uk.co.gitwork.foundry.dispatch.chatWidth
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.AtlasFolderRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.pageBarColours
import java.time.ZoneId

/**
 * Ask Atlas about one client. The answer is the passages themselves, with where and when each was
 * said. On a phone with Gemini Nano, a short reading of them sits above.
 */
@Composable
fun AtlasClientScreen(slug: String, name: String) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val atlas = sessionModel { AtlasModel(it.api) }
    val model = viewModel(key = "atlas:$slug") { AtlasAskModel(app.api, slug) }
    LaunchedEffect(slug) { atlas.loadDirectory() }
    val reading = remember(slug) { AtlasReading() }
    val found = model.answer?.valueOrNull
    LaunchedEffect(found) { reading.write(model.asked, name, found) }
    val directory = atlas.directory.valueOrNull
    val client = directory?.clients?.firstOrNull { it.slug == slug }

    AboveKeyboard {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(name.ifEmpty { client?.name ?: "Atlas" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { BackButton(navigator::back) }, colors = pageBarColours(),
                )
            },
            bottomBar = {
                Box(Modifier.fillMaxWidth().background(FoundryTheme.page), Alignment.Center) {
                    QuestionBox(model.draft, "Ask Atlas", model.isAsking, model::ask, model::stop, Modifier.widthIn(max = chatWidth))
                }
            },
            containerColor = FoundryTheme.page, contentWindowInsets = WindowInsets(0),
        ) { padding ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                when (val answer = model.answer) {
                    null -> if (model.isAsking) {
                        header(model.asked, key = "asked")
                        item("working") { Thinking("Checking its sources\u2026", "Atlas") { AtlasMark(size = 28.dp, isLive = true) } }
                    } else item("empty") {
                        EmptyState(
                            "Ask about ${name.ifEmpty { "this client" }}",
                            if (directory?.online == false) AtlasApi.AWAY else "Atlas finds what was said and agreed in calls, Slack, the wiki, documents and tasks, and shows you where.",
                            Modifier.fillParentMaxHeight(0.5f), mark = { AtlasMark(size = 64.dp) },
                        )
                    }
                    is Loadable.Failed -> {
                        header(model.asked, key = "asked")
                        item("failed") { GroupRow(answer.error.message, titleLines = 4, trailing = { TextButton({ model.ask(model.asked) }) { Text("Try again") } }) }
                    }
                    is Loadable.Ready -> {
                        header(model.asked, key = "asked")
                        if (reading.isShown) {
                            item("answer") { ShortAnswer(reading, Modifier.animateItem()) }
                            header("Sources")
                        }
                        if (answer.value.isEmpty()) item("nothing") { GroupNote("Nothing found. Try a project\u2019s name or a more exact phrase.") }
                        group(answer.value) { passage, position ->
                            GroupRow(
                                Modifier.animateItem(), position, supporting = { Text(passage.source) },
                                leading = AtlasSource.of(passage.type)?.let { source -> { SourceMark(source, size = 32.dp) } },
                            ) { SelectionContainer { Text(passage.text) } }
                        }
                    }
                    Loadable.Loading -> {}
                }
                if (client != null) {
                    header("Last 4 weeks")
                    val figures = listOf("Tasks in" to client.created, "Tasks done" to client.done, "Open now" to client.open)
                    group(figures, { it.first }) { (label, value), position -> GroupRow(label, Modifier.animateItem(), position, trailing = { Text("%,d".format(value)) }) }
                    if (client.linked) {
                        header("Files")
                        item("folder") { GroupRow("Drive folder") { navigator.open(AtlasFolderRoute(slug, "", client.name)) } }
                    }
                }
            }
        }
    }
}

private val AtlasEvidence.source: String
    get() = listOfNotNull(typeLabel, title, date?.let { Dates.short(it.atZone(ZoneId.systemDefault()).toLocalDate()) }).joinToString(" \u00B7 ")

/** A client's Drive folder, looked through with the person's own Google access. */
@Composable
fun AtlasFolderScreen(slug: String, folder: String, title: String) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    var state by remember { mutableStateOf<Loadable<AtlasFolder>>(Loadable.Loading) }
    var reads by remember { mutableIntStateOf(0) }
    LaunchedEffect(reads) {
        state = try {
            (app.api.atlas(AtlasApi.folder(slug, folder)) as? AtlasReply.Folder)?.let { Loadable.Ready(it.folder) }
                ?: Loadable.Failed(ApiError.Rejected("Connect Google Drive to Foundry on the web to look through this folder."))
        } catch (failure: ApiError) { Loadable.Failed(failure) }
    }
    DetailPage(title, navigator::back) { padding ->
        LoadableContent(state, { state = Loadable.Loading; reads++ }, Modifier.padding(padding)) { contents ->
            if (contents.items.isEmpty()) EmptyState("Empty folder", modifier = Modifier.padding(padding))
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                group(contents.items) { item, position ->
                    val id = item.id
                    GroupRow(item.name, position = position, leading = { Icon(if (id != null) Icons.Rounded.Folder else icon(item.kind), null) }, onClick = if (id == null) null else ({ navigator.open(AtlasFolderRoute(slug, id, item.name)) }))
                }
                if (contents.limited) item("limited") { GroupNote("Only part of this folder. Open Drive for the rest.") }
            }
        }
    }
}

private fun icon(kind: String): ImageVector = when (kind) {
    "image" -> Icons.Rounded.Image
    "video" -> Icons.Rounded.Movie
    "pdf" -> Icons.Rounded.PictureAsPdf
    "doc" -> Icons.Rounded.Description
    "sheet" -> Icons.Rounded.TableChart
    "slides" -> Icons.Rounded.Slideshow
    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}
