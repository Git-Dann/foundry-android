package uk.co.gitwork.foundry.home

import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy.Companion.detailPane
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy.Companion.listPane
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.account.AccountScreen
import uk.co.gitwork.foundry.agenda.AgendaScreen
import uk.co.gitwork.foundry.messages.MessageScreen
import uk.co.gitwork.foundry.messages.MessagesScreen
import uk.co.gitwork.foundry.monitors.MonitorsScreen
import uk.co.gitwork.foundry.notifications.NotificationsScreen
import uk.co.gitwork.foundry.people.PeopleScreen
import uk.co.gitwork.foundry.people.PersonScreen
import uk.co.gitwork.foundry.shell.AccountRoute
import uk.co.gitwork.foundry.shell.CalendarRoute
import uk.co.gitwork.foundry.shell.HomeRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.MessageRoute
import uk.co.gitwork.foundry.shell.MessagesRoute
import uk.co.gitwork.foundry.shell.MonitorsRoute
import uk.co.gitwork.foundry.shell.NeedsYouAboutRoute
import uk.co.gitwork.foundry.shell.NeedsYouRoute
import uk.co.gitwork.foundry.shell.NotificationsRoute
import uk.co.gitwork.foundry.shell.PeopleRoute
import uk.co.gitwork.foundry.shell.PersonRoute
import uk.co.gitwork.foundry.shell.StandupsRoute
import uk.co.gitwork.foundry.shell.YourTasksRoute
import uk.co.gitwork.foundry.ui.EmptyState

/** The pages this area draws. A list and what it opens sit side by side on a wide screen. */
fun EntryProviderScope<NavKey>.homeEntries() {
    entry<HomeRoute> { HomeScreen() }
    entry<NeedsYouRoute> { NeedsYouScreen() }
    entry<NeedsYouAboutRoute> { NeedsYouAboutScreen(it.key, it.name) }
    entry<YourTasksRoute> { YourTasksScreen() }
    entry<StandupsRoute> { StandupsScreen() }
    entry<CalendarRoute> { AgendaScreen() }
    entry<NotificationsRoute> { NotificationsScreen() }
    entry<MessagesRoute>(metadata = listPane("messages") { EmptyState("Choose a message") }) { MessagesScreen() }
    entry<MessageRoute>(metadata = detailPane("messages")) { MessageScreen(it.id) }
    entry<PeopleRoute>(metadata = listPane("people") { EmptyState("Choose a person") }) { PeopleScreen() }
    entry<PersonRoute>(metadata = detailPane("people")) { PersonScreen(it.recordId) }
    entry<MonitorsRoute> { MonitorsScreen() }
    entry<AccountRoute> { AccountScreen(LocalNavigator.current::back) }
}
