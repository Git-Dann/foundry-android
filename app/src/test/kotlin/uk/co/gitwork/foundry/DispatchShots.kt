package uk.co.gitwork.foundry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import kotlinx.coroutines.runBlocking
import uk.co.gitwork.foundry.core.model.Dispatch
import uk.co.gitwork.foundry.core.model.DispatchActionCard
import uk.co.gitwork.foundry.core.model.DispatchEvent
import uk.co.gitwork.foundry.dispatch.ActionCard
import uk.co.gitwork.foundry.dispatch.ActionState
import uk.co.gitwork.foundry.dispatch.DispatchChat
import uk.co.gitwork.foundry.dispatch.Greeting
import uk.co.gitwork.foundry.dispatch.Turn
import uk.co.gitwork.foundry.samples.DISPATCH_ANSWER
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.shell.DispatchRoute
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.ui.ClientChoices
import uk.co.gitwork.foundry.ui.FoundryTheme
import androidx.compose.foundation.background
import java.time.LocalDate

class DispatchShots(look: Look) : ScreenshotTest(look) {
    private fun dispatch(name: String, then: () -> Unit = {}) = shot(name, DispatchRoute, Tab.DISPATCH) {
        // The client last asked about is kept on the phone, so an earlier test's would show up here.
        app.dispatch.start(Dispatch.COMPANY_SLUG, "Whole company")
        settle()
        then()
    }
    private fun tap(description: String) = compose.onAllNodes(hasContentDescription(description, substring = true)).onFirst().performClick()

    @Test fun brief() = dispatch("dispatch-brief")

    @Test fun answered() = dispatch("dispatch-answered") {
        compose.onNode(hasSetTextAction()).performTextInput("What\u2019s left before the booking release?")
        settle()
        tap("Send")
        settle()
    }

    @Test fun thinking() = dispatch("dispatch-thinking") {
        val chat = app.dispatch.chat!!
        chat.apply(DispatchEvent.Status("Reading the board"), chat.begin("What\u2019s left before the booking release?"))
    }

    @Test fun streaming() = dispatch("dispatch-streaming") {
        val chat = app.dispatch.chat!!
        chat.apply(DispatchEvent.Text(DISPATCH_ANSWER.take(190)), chat.begin("What\u2019s left before the booking release?"))
    }

    @Test fun review() = dispatch("dispatch-review") {
        app.dispatch.chat!!.ask("What\u2019s left?")
        settle()
        compose.onNode(hasText("Create task")).performClick()
    }

    @Test fun cardMenu() = dispatch("dispatch-card-menu") {
        app.dispatch.chat!!.ask("What\u2019s left?")
        settle()
        compose.onNode(hasText("Check the prices", substring = true)).performTouchInput { longClick() }
    }

    @Test fun history() = dispatch("dispatch-history") { tap("Earlier chats") }

    @Test fun earlier() = dispatch("dispatch-earlier") { app.dispatch.reopen("d1"); settle() }

    @Test fun picker() = dispatch("dispatch-picker") { tap("Asking about") }

    @Test fun nothingMine() = dispatch("dispatch-nothing-mine") { app.dispatch.start("orchard-lane", "Orchard Lane") }

    @Test fun noBrief() = dispatch("dispatch-no-brief") { app.dispatch.start("closed-down", "Closed down") }

    @Test fun firstTime() {
        runBlocking { Samples.signIn!!(app); app.clientBook.refresh() }
        shot("dispatch-first-time") {
            Column {
                Greeting("Who do you want to ask about?")
                ClientChoices(null, null, {}) {}
            }
        }
    }

    @Test fun cards() = shot("dispatch-cards") {
        val chat = DispatchChat(app.api, CoroutineScope(Dispatchers.Unconfined), "harbour-health", "Harbour Health")
        fun card(id: String, kind: String, title: String, vararg lines: String) = DispatchActionCard(id, kind, title, lines.toList())
        val date = LocalDate.now().plusDays(3)
        Column(Modifier.background(FoundryTheme.page).padding(vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
            ActionCard(Turn.Action(card("1", "create_tasks", "Create 5 tasks on Harbour Health", "Freeze the booking page", "Check the prices", "Write the notes", "Tell the client", "Ship")), chat)
            ActionCard(Turn.Action(card("2", "update_task", "Change \u201CCheckout fails on saved cards\u201D", "status: IN_REVIEW", "dueDate: $date"), ActionState.Working), chat)
            ActionCard(Turn.Action(card("3", "delete_task", "Delete \u201COld banner\u201D", "This can't be undone.")), chat)
            ActionCard(Turn.Action(card("4", "comment", "Comment on \u201CTidy the booking emails\u201D", "The copy is signed off, so this can go out with 2.4."), ActionState.Decided("cancelled", "")), chat)
            ActionCard(Turn.Action(card("5", "slack_post", "Post in #harbour-health", "Release 2.4 is on track for Tuesday."), ActionState.Decided("failed", "Slack didn\u2019t accept the message.")), chat)
        }
    }

    @Test fun reviewUpdate() = dispatch("dispatch-review-update") {
        val chat = app.dispatch.chat!!
        chat.apply(DispatchEvent.Action(DispatchActionCard("u1", "update_task", "Change \u201CCheckout fails\u201D", listOf("status: IN_REVIEW", "dueDate: ${LocalDate.now().plusDays(3)}", "priority: HIGH"))), chat.begin("Move it to review"))
        chat.finish("")
        settle()
        compose.onNode(hasText("Save changes")).performClick()
    }
}
