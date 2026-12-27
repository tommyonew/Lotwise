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
        require(value >= 0) { "$value is not a number of lots" }
    }

    /** Throws when the sum does not fit an Int. */
    operator fun plus(other: Lots): Lots = Lots(Math.addExact(value, other.value))

    /** Throws when [other] is more than these lots. */
    operator fun minus(other: Lots): Lots = Lots(value - other.value)

    override fun compareTo(other: Lots): Int = value.compareTo(other.value)
}

private const val SHARES_PER_LOT = 100L

/** The value of [lots] at this price, without a fee. Throws when it does not fit a Long. */
operator fun Price.times(lots: Lots): Rupiah = valueOf(value, lots)

/** The same for a [price] that need not be a valid one. */
internal fun valueOf(price: Int, lots: Lots): Rupiah =
    Rupiah(Math.multiplyExact(price * SHARES_PER_LOT, lots.value.toLong()))
