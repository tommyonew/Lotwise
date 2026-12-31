package dev.lotwise.feature.market

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * Where the tabs, the search and the sort are (SPEC.md §7). They stay above the [list]. Only where
 * less than two rows fit below them, they scroll away with it.
 *
 * There, the list has the whole space, and leaves some free for them above its first row. They lie on
 * that and move with the row. So they are always at the same place in the composition, and neither a
 * scroll nor the keyboard ends the typing in the search.
 */
@Stable
internal class ControlsPlace(val list: LazyListState) {
    private var lengths by mutableStateOf(Lengths())

    /** What the list leaves free for them above its first row. */
    val spaceInList get() = if (lengths.isLow) lengths.controls else 0

    /** What is left below them, while nothing is scrolled away. */
    val spaceBelow get() = lengths.visible - lengths.controls

    /** How far they are scrolled away. */
    val scrolledAway: Int
        get() {
            if (!lengths.isLow) return 0
            val first = list.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.index == 0 }
            return if (first == null) lengths.controls else minOf(-first.offset, lengths.controls)
        }

    /** The same, but null when the user sees nothing of them, or when they do not scroll away. */
    fun startOffset(): Int? = scrolledAway.takeIf { lengths.isLow && it < lengths.controls }

    /** Before the list is measured, because its size depends on it. */
    fun update(new: Lengths, isInUse: () -> Boolean) = Snapshot.withoutReadObservation {
        val old = lengths
        // The list can be anywhere when the user taps the search and the keyboard makes the window low.
        // And when it is not low any more, no row may be left behind the controls.
        val startsAgain =
            if (new.isLow) isInUse() && new.covered > old.covered else scrolledAway < old.controls
        if (new.isLow != old.isLow && startsAgain) list.requestScrollToItem(0)
        lengths = new
    }

    /** Scrolls back to what is from [top] to [bottom] in the controls, if it is out of sight. */
    suspend fun show(top: Float, bottom: Float) {
        val isInSight = top >= scrolledAway && bottom <= scrolledAway + lengths.visible
        if (!lengths.isLow || isInSight) return
        list.scrollToItem(0, maxOf(0, bottom.roundToInt() - lengths.visible))
    }

    /** In pixels. A scroll changes none of them, so a window does not get low by that. */
    data class Lengths(
        val controls: Int = 0,
        /** The space for the controls and the list. */
        val space: Int = 0,
        /** What a bar or the keyboard covers of it at the bottom. */
        val covered: Int = 0,
        val row: Int = 0,
    ) {
        val visible get() = space - covered

        /** Whether less than two rows fit below the controls. */
        val isLow get() = visible - controls < 2 * row
    }
}

/**
 * The [content] is the controls and the list, in this order. The [bottom] is what a bar or the keyboard
 * covers of the list. The controls are [isInUse] while one of them has the focus.
 */
@Composable
internal fun ControlsAndList(
    place: ControlsPlace,
    bottom: Dp,
    rowHeight: Dp,
    isInUse: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) = Layout(
    content = content,
    // Without the group, TalkBack would read the bar of the app before the list.
    modifier = modifier.clipToBounds().semantics { isTraversalGroup = true },
) { (controls, list), constraints ->
    val (width, height) = constraints.maxWidth to constraints.maxHeight
    val above = controls.measure(Constraints(maxWidth = width))
    val lengths =
        ControlsPlace.Lengths(above.height, height, bottom.roundToPx(), rowHeight.roundToPx())
    place.update(lengths, isInUse)
    val listHeight = if (lengths.isLow) height else height - above.height
    val below = list.measure(Constraints.fixed(width, listHeight))
    layout(width, height) {
        val start = Alignment.CenterHorizontally.align(above.width, width, layoutDirection)
        // The keys go through them in this order. The controls still get the touches on them.
        above.place(start, -place.scrolledAway, zIndex = 1f)
        below.place(0, height - listHeight)
    }
}

/** For the list. TalkBack reads it after the controls that lie on it, and scrolls by a whole page. */
internal fun Modifier.belowControls(place: ControlsPlace) = semantics {
    traversalIndex = 1f
    // By itself, the list does not count the space of the controls, and that can be all there is.
    getScrollViewportLength {
        place.list.layoutInfo.run { viewportSize.height - afterContentPadding }.toFloat()
    }
}

/** For a message in place of the rows: at least as high as the space, to be in the middle of it. */
internal fun Modifier.fillSpaceBelow(place: ControlsPlace) = layout { message, constraints ->
    val placeable = message.measure(constraints.copy(minHeight = maxOf(0, place.spaceBelow)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** Reads the space of the controls while the list is measured, which is after them. */
@Composable
internal fun rememberListPadding(place: ControlsPlace, bottom: Dp): PaddingValues {
    val density = LocalDensity.current
    return remember(place, bottom, density) {
        object : PaddingValues by PaddingValues(bottom = bottom) {
            override fun calculateTopPadding() = with(density) { place.spaceInList.toDp() }
        }
    }
}

/**
 * For the controls. Where they lie on the list, it gets their touches too, so that a finger on them can
 * scroll it. And they come back when a key moves the focus to one of them, or types into the search.
 */
internal data class OnList(val place: ControlsPlace) : ModifierNodeElement<OnListNode>() {
    override fun create() = OnListNode(place)

    override fun update(node: OnListNode) {
        node.place = place
    }
}

internal class OnListNode(var place: ControlsPlace) :
    Modifier.Node(),
    PointerInputModifierNode,
    BringIntoViewModifierNode {
    override fun sharePointerInputWithSiblings() = true

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) = Unit

    override fun onCancelPointerInput() = Unit

    override suspend fun bringIntoView(
        childCoordinates: LayoutCoordinates,
        boundsProvider: () -> Rect?,
    ) {
        val bounds = boundsProvider() ?: return
        val inControls = requireLayoutCoordinates().localPositionOf(
            childCoordinates,
            bounds.topLeft,
        )
        place.show(inControls.y, inControls.y + bounds.height)
    }
}
