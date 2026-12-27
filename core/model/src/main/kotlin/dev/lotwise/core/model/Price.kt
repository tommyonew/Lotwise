package dev.lotwise.core.model

/**
 * A valid price of one share in whole rupiah: at least 50 and on the step of its band (SPEC.md §4.1).
 *
 * The constructor throws for any other number. [floorToStep] and [ceilToStep] turn such a number
 * into a price.
 */
@JvmInline
value class Price(val value: Int) : Comparable<Price> {
    init {
        TODO()
    }

    /** The next valid price above this one. */
    fun stepUp(): Price = TODO()

    /** The next valid price below this one. The lowest price, 50, stays 50. */
    fun stepDown(): Price = TODO()

    override fun compareTo(other: Price): Int = TODO()

    companion object {
        /** The highest valid price that is not above [x], or null when [x] is below 50. */
        fun floorToStep(x: Long): Price? = TODO()

        /** The lowest valid price that is not below [x]. */
        fun ceilToStep(x: Long): Price = TODO()
    }
}
