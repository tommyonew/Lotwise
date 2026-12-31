package dev.lotwise.core.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * The colours of prices (SPEC.md D-13), from [LotwiseTheme.prices].
 *
 * [up], [down], [unchanged] and [stale] are for text and drawings, and never the only signal.
 * [flashUp] and [flashDown] are backgrounds. Each text is readable on each of these backgrounds.
 *
 * [stale] is for the last prices while the link is down (SPEC.md §7).
 */
@Immutable
data class PriceColors(
    val up: Color,
    val down: Color,
    val unchanged: Color,
    val stale: Color,
    val flashUp: Color,
    val flashDown: Color,
) {
    fun of(direction: PriceDirection, isStale: Boolean = false): Color = when {
        isStale -> stale
        direction == PriceDirection.Up -> up
        direction == PriceDirection.Down -> down
        else -> unchanged
    }

    /** For a price without a direction. A live one has the colour of the text around it. */
    fun ofPlain(isStale: Boolean): Color = if (isStale) stale else Color.Unspecified
}
