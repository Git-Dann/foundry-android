package uk.co.gitwork.foundry

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import org.junit.Test
import uk.co.gitwork.foundry.lock.AppLock
import uk.co.gitwork.foundry.lock.LockPage
import uk.co.gitwork.foundry.lock.lockSettings
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.EmailSignIn
import uk.co.gitwork.foundry.session.SignInScreen
import uk.co.gitwork.foundry.shell.AccountRoute
import uk.co.gitwork.foundry.shell.HomeRoute
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.welcome.Welcome

private val SAMPLE = """
# Launch plan
The **booking fix** goes out on _Thursday_. See [the board](https://example.com) or run `npm test`.

- Card payments
  - Saved cards
- [x] Copy signed off
- [ ] Prices checked

1. Freeze
2. Ship

> Nothing goes out on a Friday.

| Platform | Ready | Owner |
|---|---|---|
| iPhone | Yes | Priya |
| Android | Nearly, one crash left | Theo |

## What happens if it fails?
We roll back.
""".trim()

class ShellShots(look: Look) : ScreenshotTest(look) {
    @Test fun account() = shot("account", AccountRoute)
    @Test fun menu() = shot("menu", HomeRoute) { compose.onNode(hasContentDescription("Menu", substring = true)).performClick() }
    @Test fun search() = shot("search", HomeRoute) {
        compose.onNode(hasSetTextAction()).performClick()
        settle()
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("har")
        Thread.sleep(400)
    }
    @Test fun markdown() = shot("markdown") {
        Box(Modifier.padding(16.dp)) { MarkdownText(SAMPLE, folds = true) }
    }
    @Test fun signIn() = shot("sign-in") { SignInScreen() }
    @Test fun code() = shot("code") {
        app.codeStep = AppModel.CodeStep("sam@northwind.example", "sample", "Enter the code from your authenticator app.")
        EmailSignIn {}
    }
    @Test fun twoFactorSetup() = shot("two-factor-setup", HomeRoute) {
        Samples.needsTwoFactor = true
        try { onMain { app.refresh() }; settle() } finally { Samples.needsTwoFactor = false }
    }
    @Test fun locked() = shot("locked") { LockPage() }
    @Test fun lockSettings() = shot("lock-settings") {
        LaunchedEffect(Unit) { app.lock.prompt = { _, _ -> AppLock.Answer.Yes }; app.lock.set(true, compose.activity) }
        LazyColumn { lockSettings() }
    }
    @Test fun welcome0() = shot("welcome0") { Welcome("Dana", 0) {} }
    @Test fun welcome1() = shot("welcome1") { Welcome("Dana", 1) {} }
    @Test fun welcome2() = shot("welcome2") { Welcome("Dana", 2) {} }
    @Test fun welcome3() = shot("welcome3") { Welcome("Dana", 3) {} }
    @Test fun welcome4() = shot("welcome4") { Welcome("Dana", 4) {} }
    @Test fun welcome5() = shot("welcome5") { Welcome("Dana", 5) {} }
}
