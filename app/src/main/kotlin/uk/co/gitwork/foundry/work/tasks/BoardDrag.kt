package uk.co.gitwork.foundry.work.tasks

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.layout.LayoutCoordinates
import kotlinx.coroutines.flow.first

/**
 * A card being carried across the board. Google has no component that moves a card between pages of a
 * pager, so the board itself follows the finger: a card's own page can go away underneath it.
 */
@Stable
class BoardDrag<T : Any>(private val find: (id: String) -> T?, private val ids: (lane: String) -> List<String>, private val idOf: (T) -> String) {
    /** On a phone, the one column on show: a card held at the screen's edge is over it, not over the sliver of the next one. */
    var onShow: () -> String? = { null }

    private class Place(val list: LazyListState, val coordinates: LayoutCoordinates)

    /** Where a card would land: before [beforeId], or at the end of the lane. */
    data class Target(val lane: String, val beforeId: String?)

    private val places = mutableMapOf<String, Place>()
    private var board: LayoutCoordinates? = null
    private var grab = Offset.Zero
    private var from: Target? = null
    private var startedAt = Offset.Zero

    var card by mutableStateOf<T?>(null)
        private set
    var size by mutableStateOf(Size.Zero)
        private set
    var target by mutableStateOf<Target?>(null)
        private set
    /** The finger, in the board. */
    var finger by mutableStateOf(Offset.Zero)
        private set
    /** Held but not moved yet: letting go now opens the card's menu instead. */
    var hasMoved by mutableStateOf(false)
        private set
    /** The card on its way to its place after being let go. */
    private var landing by mutableStateOf<Animatable<Offset, *>?>(null)

    val corner: Offset get() = landing?.value ?: (finger - grab)
    val isCarrying: Boolean get() = card != null && landing == null
    val boardSize: Size get() = board?.takeIf { it.isAttached }?.let { Size(it.size.width.toFloat(), it.size.height.toFloat()) } ?: Size.Zero

    fun placeBoard(coordinates: LayoutCoordinates) { board = coordinates }
    fun place(lane: String, list: LazyListState, coordinates: LayoutCoordinates) { places[lane] = Place(list, coordinates) }
    fun forget(lane: String, list: LazyListState) { if (places[lane]?.list === list) places.remove(lane) }

    private fun Place.bounds(): Rect? {
        val board = board?.takeIf { it.isAttached } ?: return null
        return if (coordinates.isAttached) board.localBoundingBoxOf(coordinates, clipBounds = false) else null
    }

    private fun Place.item(key: Any): Rect? {
        val bounds = bounds() ?: return null
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return null
        val top = bounds.top + item.offset - list.layoutInfo.viewportStartOffset
        return Rect(Offset(bounds.left, top), Size(bounds.width, item.size.toFloat()))
    }

    private fun laneAt(x: Float): String? = places.entries.firstOrNull { (_, place) -> place.bounds()?.let { x in it.left..it.right } == true }?.key

    private fun laneUnderFinger(): String? = onShow() ?: laneAt(finger.x)

    /** Picks up the card under the finger. */
    fun pickUp(at: Offset): Boolean {
        if (card != null) return false
        val lane = laneAt(at.x) ?: return false
        val place = places[lane] ?: return false
        val (id, box) = ids(lane).firstNotNullOfOrNull { id -> place.item(id)?.takeIf { at in it }?.let { id to it } } ?: return false
        val picked = find(id) ?: return false
        grab = at - box.topLeft
        size = box.size
        finger = at
        startedAt = at
        hasMoved = false
        target = ids(lane).let { Target(lane, it.getOrNull(it.indexOf(id) + 1)) }
        from = target
        card = picked
        return true
    }

    /** Follows the finger. True when the card would now land somewhere else. */
    fun carry(to: Offset, slop: Float): Boolean {
        finger = to
        if ((to - startedAt).getDistance() > slop) hasMoved = true
        return hasMoved && retarget()
    }

    /** Works out where it would land: before the first card whose middle is below the finger. */
    fun retarget(): Boolean {
        val held = card?.let(idOf) ?: return false
        val lane = laneUnderFinger() ?: return false
        val place = places[lane] ?: return false
        val others = ids(lane).filter { it != held }
        val seen = others.mapNotNull { id -> place.item(id)?.let { id to it } }
        val before = seen.firstOrNull { it.second.center.y > finger.y }?.first
            // Below everything on screen, with more cards further down: before the next one.
            ?: seen.lastOrNull()?.let { last -> others.getOrNull(others.indexOf(last.first) + 1) }
        val next = Target(lane, before)
        return (next != target).also { target = next }
    }

    /** Settles the card into its gap, then says where it went, or null when it didn't move. */
    suspend fun letGo(spec: AnimationSpec<Offset>): Target? {
        val gap = target?.let { places[it.lane]?.item(GAP) }
        if (gap != null) {
            val moving = Animatable(corner, Offset.VectorConverter)
            landing = moving
            moving.animateTo(gap.topLeft, spec)
        }
        return target.takeIf { it != from }
    }

    fun clear() {
        card = null
        target = null
        landing = null
    }

    /** -1 at the board's left edge, 1 at its right, else 0. */
    fun edge(margin: Float): Int = when {
        !isCarrying || !hasMoved -> 0
        finger.x < margin -> -1
        finger.x > boardSize.width - margin -> 1
        else -> 0
    }

    /** Scrolls the column under the finger while the card is held near its top or bottom. */
    suspend fun scrollColumns(margin: Float, step: Float) {
        // Asleep until the finger is near an edge with more beyond it, so a card held still costs nothing.
        while (true) {
            snapshotFlow { edgeUnderFinger(margin) != null }.first { it }
            withFrameNanos {}
            val (list, way) = edgeUnderFinger(margin) ?: continue
            if (list.scrollBy(way * step) != 0f) retarget()
        }
    }

    /** The column to scroll and which way, or null when the finger isn't near an edge with more beyond it. */
    private fun edgeUnderFinger(margin: Float): Pair<LazyListState, Int>? {
        if (!isCarrying || !hasMoved) return null
        val place = laneUnderFinger()?.let { places[it] } ?: return null
        val bounds = place.bounds() ?: return null
        return when {
            finger.y < bounds.top + margin && place.list.canScrollBackward -> place.list to -1
            finger.y > bounds.bottom - margin && place.list.canScrollForward -> place.list to 1
            else -> null
        }
    }

}

/** Stands in the list for the card on its way there. */
internal const val GAP = "gap"

/** Holds, then follows the finger, taking the gesture from the lists and the pager only once a card is held. */
suspend fun PointerInputScope.carryCards(onPickUp: (Offset) -> Boolean, onCarry: (Offset) -> Unit, onLetGo: () -> Unit, onCancel: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        do {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
        } while (change != null && change.pressed && (change.position - down.position).getDistance() <= viewConfiguration.touchSlop)
    } == null
    if (!held || !onPickUp(down.position)) return@awaitEachGesture
    var ended = false
    try {
        while (!ended) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            change.consume()
            if (change.pressed) onCarry(change.position) else ended = true
        }
    } finally {
        if (ended) onLetGo() else onCancel()
    }
}
