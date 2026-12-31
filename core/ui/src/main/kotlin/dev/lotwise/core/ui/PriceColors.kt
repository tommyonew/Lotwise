package dev.lotwise.core.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * The colours of prices (SPEC.md D-13), from [LotwiseTheme.prices].
 *
 * [up], [down] and [unchanged] are for text and drawings, and never the only signal. [flashUp] and
 * [flashDown] are backgrounds. Each text is readable on each of these backgrounds.
 */
@Immutable
data class PriceColors(
    val up: Color,
    val down: Color,
    val unchanged: Color,
    val flashUp: Color,
    val flashDown: Color,
) {
    val stale: Color get() = TODO()

    fun of(direction: PriceDirection, isStale: Boolean = false): Color = when {
        isStale -> TODO()
        direction == PriceDirection.Up -> up
        direction == PriceDirection.Down -> down
        else -> unchanged
    }

    fun ofPlain(isStale: Boolean): Color = TODO()
}
