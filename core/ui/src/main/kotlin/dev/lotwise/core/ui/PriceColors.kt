package dev.lotwise.core.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** The colours that carry a meaning (SPEC.md D-13). */
@Immutable
data class PriceColors(
    val up: Color,
    val down: Color,
    val unchanged: Color,
    val flashUp: Color,
    val flashDown: Color,
) {
    fun of(direction: PriceDirection): Color = TODO()
}
