package dev.lotwise.core.model

/**
 * A number of lots. 1 lot is 100 shares (SPEC.md §4.3).
 *
 * The constructor throws for a negative number. 0 is a real value, for example the lots that remain
 * of a filled order. The range of one order, 1 to 50,000, is not checked here: the order checks
 * report it as a problem, so this type can hold a number outside it.
 */
@JvmInline
value class Lots(val value: Int) : Comparable<Lots> {
    init {
        TODO()
    }

    /** Throws when the sum does not fit an Int. */
    operator fun plus(other: Lots): Lots = TODO()

    /** Throws when [other] is more than these lots. */
    operator fun minus(other: Lots): Lots = TODO()

    override fun compareTo(other: Lots): Int = TODO()
}

/** The value of [lots] at this price, without a fee. Throws when it does not fit a Long. */
operator fun Price.times(lots: Lots): Rupiah = TODO()
