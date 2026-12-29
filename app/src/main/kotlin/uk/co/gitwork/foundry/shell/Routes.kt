package uk.co.gitwork.foundry.shell

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.model.WikiSectionId

/**
 * Every page in the app. A page is opened by adding its route to the [Navigator]; the area it
 * belongs to draws it (`homeEntries()`, `clientEntries()`…). Routes are saved with the app's state,
 * so they hold ids and names, never whole records.
 */
interface Route : NavKey

/** The tabs' own pages, in the order the bar shows them. */
@Serializable data object HomeRoute : Route
@Serializable data object WorkRoute : Route
@Serializable data object ClientsRoute : Route
@Serializable data object NotesRoute : Route
@Serializable data object DispatchRoute : Route

// Home
@Serializable data object NeedsYouRoute : Route
/** What one client needs of you: its key, and its name for the title. */
@Serializable data class NeedsYouAboutRoute(val key: String, val name: String) : Route
@Serializable data object YourTasksRoute : Route
@Serializable data object StandupsRoute : Route
@Serializable data object NotificationsRoute : Route
@Serializable data object MessagesRoute : Route
@Serializable data class MessageRoute(val id: String) : Route
@Serializable data object CalendarRoute : Route
@Serializable data object PeopleRoute : Route
@Serializable data class PersonRoute(val recordId: String) : Route
@Serializable data object MonitorsRoute : Route
@Serializable data object AccountRoute : Route
@Serializable data object AtlasRoute : Route
@Serializable data object AtlasMapRoute : Route
/** Ask Atlas about one client. */
@Serializable data class AtlasClientRoute(val slug: String, val name: String = "") : Route
/** A folder in the client's Drive; an empty [folder] is the client's own. */
@Serializable data class AtlasFolderRoute(val slug: String, val folder: String, val title: String) : Route

// Work
/** A client's task. [title] shows until the task has loaded. */
@Serializable data class TaskRoute(val id: String, val clientSlug: String, val title: String = "") : Route
@Serializable data class ToDoRoute(val id: String) : Route

// Notes
/** The recording being made now. */
@Serializable data object RecorderRoute : Route
/** A note, or the recording it's still being made from. */
@Serializable data class NoteRoute(val id: String) : Route
@Serializable data class AskNoteRoute(val id: String, val title: String) : Route

// Clients
@Serializable data class ClientRoute(val slug: String, val name: String = "") : Route
@Serializable data class BoardRoute(val slug: String, val name: String = "") : Route
/** A client's wiki, at a section when a link names one ("board", "intake"). */
@Serializable data class WikiRoute(val slug: String, val section: String? = null, val name: String = "") : Route
/** One section of a wiki; or, with [item], one thing in it, and with [part] something inside that. */
@Serializable data class WikiPageRoute(val slug: String, val section: WikiSectionId, val item: String? = null, val part: String? = null) : Route

// A client's own app: their wiki's tabs, and what opens from them
@Serializable data object PortalHomeRoute : Route
@Serializable data object PortalPlanRoute : Route
@Serializable data object PortalRequestsRoute : Route
@Serializable data object PortalChangelogRoute : Route
@Serializable data object PortalAccountRoute : Route
/** Their board, a column at a time. */
@Serializable data object PortalBoardRoute : Route
/** One of their cards, by its id. */
@Serializable data class PortalCardRoute(val id: String) : Route
/** A section only the web draws, inside the app. */
@Serializable data class PortalWebRoute(val section: WikiSectionId) : Route
// Backstage: its own page, or one of the pages inside it.
@Serializable data class BackstageRoute(val area: BackstageArea? = null) : Route
@Serializable enum class BackstageArea { LEAVE, TEAM_LEAVE, EXPENSES, TEAM_EXPENSES, CALENDAR, COMING_UP, ALLOWANCES }

// Documents and Pulse
@Serializable data object DocumentsRoute : Route
@Serializable data class DocumentRoute(val id: String, val title: String = "") : Route
@Serializable data object PulseRoute : Route
@Serializable data class PulseReportRoute(val scanId: String) : Route
