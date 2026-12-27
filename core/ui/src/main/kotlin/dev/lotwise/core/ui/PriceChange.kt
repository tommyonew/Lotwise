package dev.lotwise.core.ui

import androidx.compose.runtime.Immutable
import dev.lotwise.core.model.Price
import kotlin.math.abs

enum class PriceDirection { Up, Down, Unchanged }

/** How far the [last] price is from the [reference], the previous close. */
@Immutable
data class PriceChange(val last: Price, val reference: Price) {
    /** It comes from the prices, so that a change which rounds to 0.00% still has a direction. */
    val direction: PriceDirection
        get() = when {
            last > reference -> PriceDirection.Up
            last < reference -> PriceDirection.Down
            else -> PriceDirection.Unchanged
        }

    /**
     * The change in hundredths of a percent, negative for a fall. A half is rounded away from zero.
     * Throws when it does not fit an Int, which no change inside the daily limits comes near to.
     */
    val basisPoints: Int
        get() {
            val difference = last.value.toLong() - reference.value
            val size = (abs(difference) * 10_000 + reference.value / 2) / reference.value
            return Math.toIntExact(if (difference < 0) -size else size)
        }
}
