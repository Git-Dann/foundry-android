package uk.co.gitwork.foundry

import android.appwidget.AppWidgetManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import uk.co.gitwork.foundry.account.PhoneExtrasSheet
import uk.co.gitwork.foundry.samples.Samples

/** Foundry outside the app, as Account offers it. */
class ExtrasShots(look: Look) : ScreenshotTest(look) {
    @Test fun extras() {
        shadowOf(AppWidgetManager.getInstance(ApplicationProvider.getApplicationContext())).setRequestPinAppWidgetSupported(true)
        onMain { Samples.signIn!!(app); app.refresh() }
        shot("extras") { PhoneExtrasSheet {} }
    }
}
