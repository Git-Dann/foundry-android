package uk.co.gitwork.foundry.shell

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.DrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Google's drawer already opens for a swipe anywhere on a tab's own page, except on something that scrolls sideways,
 * which keeps every swipe for itself. This hands one back: a swipe that starts with the carousel at its first card has
 * nothing to scroll, so it opens the menu. One that scrolled the carousel back to its start stops there.
 */
@Composable
fun Modifier.opensMenu(drawer: DrawerState, isOn: Boolean): Modifier {
    val scope = rememberCoroutineScope()
    val on by rememberUpdatedState(isOn)
    val far = with(LocalDensity.current) { 32.dp.toPx() }
    val swipe = remember(drawer, far) { MenuSwipe(far, { on && drawer.isClosed }) { scope.launch { drawer.open() } } }
    return pointerInput(swipe) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); swipe.begin() } }
        .nestedScroll(swipe)
}

/** What's left of a sideways swipe once the thing under the finger has had its share. */
internal class MenuSwipe(private val far: Float, private val isOn: () -> Boolean, private val open: () -> Unit) : NestedScrollConnection {
    private var hasScrolled = false
    private var hasOpened = false
    private var pulled = 0f

    /** A finger went down. */
    fun begin() { hasScrolled = false; hasOpened = false; pulled = 0f }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (consumed.x != 0f) hasScrolled = true
        if (hasScrolled || available.x == 0f || !isOn() && !hasOpened) return Offset.Zero
        pulled += available.x
        if (pulled >= far && !hasOpened) { hasOpened = true; open() }
        // Taken, so the carousel doesn't stretch as the menu comes out.
        return if (available.x > 0) Offset(available.x, 0f) else Offset.Zero
    }
}
