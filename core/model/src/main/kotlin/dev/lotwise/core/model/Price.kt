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
        require(value >= LOWEST && value % stepAt(value.toLong()) == 0) {
            "$value is not a valid price"
        }
    }

    /** The next valid price above this one. Throws when it does not fit an Int. */
    fun stepUp(): Price = Price(Math.addExact(value, stepAt(value.toLong())))

    /** The next valid price below this one. The lowest price, 50, stays 50. */
    fun stepDown(): Price {
        // On a band edge, the way down has the step of the band below.
        val step = stepAt(value - 1L)
        return Price(maxOf(value - step, LOWEST))
    }

    override fun compareTo(other: Price): Int = value.compareTo(other.value)

    companion object {
        private const val LOWEST = 50

        // Both take a Long, so that a caller can multiply a price first without an overflow.

        /**
         * The highest valid price that is not above [x], or null when [x] is below 50.
         * Throws when the price does not fit an Int.
         */
        fun floorToStep(x: Long): Price? =
            if (x < LOWEST) null else Price(Math.toIntExact(x - x % stepAt(x)))

        /** The lowest valid price that is not below [x]. Throws when it does not fit an Int. */
        fun ceilToStep(x: Long): Price {
            val floor = floorToStep(x) ?: return Price(LOWEST)
            return if (floor.value.toLong() == x) floor else floor.stepUp()
        }

        private fun stepAt(x: Long): Int = when {
            x < 200 -> 1
            x < 500 -> 2
            x < 2_000 -> 5
            x < 5_000 -> 10
            else -> 25
        }
    }
}
