package dev.lotwise.feature.market

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * The [rows] in the order in which the list has to show them now.
 *
 * When new prices change the order, the list stays at the same place. By itself, it would follow its
 * first row to the new place of that row. Another [view] starts at the top.
 *
 * As long as the user sees something above the first row, [startOffset] is how far the list is scrolled.
 * Then that stays at its place too, also when the rows get fewer.
 *
 * While the list is moving, its order waits: Compose can only keep the place by stopping the list.
 */
@Composable
internal fun LazyListState.steadyOrder(
    rows: ImmutableList<MarketRow>,
    view: MarketView,
    startOffset: () -> Int?,
): ImmutableList<MarketRow> {
    val shown = remember { ShownOrder(rows, view) }
    val next = if (isScrollInProgress && view == shown.view) rows.inOrderOf(shown.rows) else rows
    SideEffect {
        val start = startOffset()
        if (view != shown.view) {
            requestScrollToItem(0, start ?: 0)
        } else if (!next.hasOrderOf(shown.rows)) {
            requestScrollToItem(
                index = if (start == null) firstVisibleItemIndex else 0,
                scrollOffset = start ?: firstVisibleItemScrollOffset,
            )
        }
        shown.rows = next
        shown.view = view
    }
    return next
}

private class ShownOrder(var rows: ImmutableList<MarketRow>, var view: MarketView)

private fun List<MarketRow>.hasOrderOf(other: List<MarketRow>) =
    size == other.size && indices.all { this[it].code == other[it].code }

/** These rows as they are when one of them is new, because the [old] ones have no place for it. */
private fun ImmutableList<MarketRow>.inOrderOf(old: List<MarketRow>): ImmutableList<MarketRow> {
    if (hasOrderOf(old)) return this
    val byCode = associateBy { it.code }
    val ordered = old.mapNotNull { byCode[it.code] }
    return if (ordered.size == size) ordered.toImmutableList() else this
}
