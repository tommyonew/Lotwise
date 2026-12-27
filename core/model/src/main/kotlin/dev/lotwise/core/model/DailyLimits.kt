package dev.lotwise.core.model

/**
 * The lowest and the highest price of one day (SPEC.md §4.2). Both come from [reference], the
 * previous close.
 *
 * The constructor throws when the upper limit does not fit an Int.
 */
data class DailyLimits(val reference: Price) {
    val lower: Price

    val upper: Price

    init {
        // A Long, because a high price times a percentage does not fit an Int.
        val base = reference.value.toLong()
        val up = when {
            reference.value <= 200 -> 35
            reference.value <= 5_000 -> 25
            else -> 20
        }

        // ceilToStep takes a whole number, so a remainder must already be rounded up here.
        lower = Price.ceilToStep((base * 85 + 99) / 100)
        upper = checkNotNull(Price.floorToStep(base * (100 + up) / 100)) {
            "The upper limit is above the reference, so it is never below 50"
        }
    }

    /** Whether [price] is inside the limits. Both limits themselves are inside. */
    operator fun contains(price: Price): Boolean = price in lower..upper
}
