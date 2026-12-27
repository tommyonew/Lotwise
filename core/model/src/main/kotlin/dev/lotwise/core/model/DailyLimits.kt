package dev.lotwise.core.model

/**
 * The lowest and the highest price of one day (SPEC.md §4.2). Both come from [reference], the
 * previous close.
 */
data class DailyLimits(val reference: Price) {
    val lower: Price get() = TODO()

    val upper: Price get() = TODO()

    /** Whether [price] is inside the limits. Both limits themselves are inside. */
    operator fun contains(price: Price): Boolean = TODO()
}
