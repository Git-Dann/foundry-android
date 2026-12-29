package uk.co.gitwork.foundry.widgets

import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.model.MonitorBoard
import uk.co.gitwork.foundry.core.model.NeedsYou
import uk.co.gitwork.foundry.core.model.NeedsYouAction
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.mywork.MyWorkItem
import java.time.Duration
import java.time.Instant

/** What the widget picker draws, so it never has to show a person's own work before they've chosen a widget. */
internal object Invented {
    val needsYou: NeedsYou get() {
        fun item(id: String, title: String, client: String, minutes: Long, action: NeedsYouAction?) =
            NeedsYouItem(id, "requests", NeedsYouItem.Severity.WARN, title, clientName = client, since = Instant.now() - Duration.ofMinutes(minutes), actions = listOfNotNull(action))
        return NeedsYou(
            listOf(
                item("1", "Booking API is down", "Harbour Health", 12, NeedsYouAction.Acknowledge("", "")),
                item("2", "Change the banner photo", "Northside Cycles", 95, NeedsYouAction.CreateTask("", "")),
                item("3", "Ready for you to review", "Orchard Foods", 200, null),
            ), emptyList(), emptyList(), Instant.now(),
        )
    }

    fun today(now: Instant = Instant.now()) = Today(
        meetings = listOf(AgendaEvent("m", "Weekly catch-up", now + Duration.ofMinutes(5), now + Duration.ofMinutes(35), allDay = false, meetLink = "https://meet.example.com")),
        toDos = listOf(MyWorkItem("a", "Send the workshop notes"), MyWorkItem("b", "Book the train", dueTime = "16:00")),
    )

    val monitors: MonitorBoard get() {
        fun client(name: String, status: String) = MonitorBoard.Client(
            name, name, name, listOf(MonitorBoard.Monitor("$name-1", "Website", "", "production", status, stale = false)),
        )
        return MonitorBoard(listOf(client("Harbour Health", "UP"), client("Northside Cycles", "UP"), client("Orchard Foods", "UP")), emptyList(), Instant.now())
    }
}
