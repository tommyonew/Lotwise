package dev.lotwise.core.exchange

import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.random.Random

/**
 * The price of one [stock], market step by market step (SPEC.md §5.2).
 *
 * It starts at [price], and the constructor throws when that is outside the daily limits of
 * [reference]. The same [seed] and stock always give the same prices.
 */
internal class PriceWalk(
    seed: Long,
    private val stock: Stock,
    reference: Price = stock.startPrice,
    price: Price = reference,
) {
    private val random = randomOf(seed, stock.code)

    /** The price of the last trade. */
    var price: Price = price
        private set

    var limits: DailyLimits = DailyLimits(reference)
        private set

    init {
        require(price in limits) { "$price is outside $limits" }
    }

    /** Runs one market step. Returns the price of the trade, or null when the stock did not trade. */
    fun step(): Price? {
        if (random.nextInt(1_000) >= stock.tradesPer1000Steps) return null

        val lean = lean()
        val chance = random.nextInt(1_000)
        val next = when {
            chance < MOVES_EACH_WAY - lean -> price.stepUp()
            chance < 2 * MOVES_EACH_WAY -> price.stepDown()
            else -> price
        }
        if (next in limits) price = next
        return price
    }

    /** Makes the last price the new reference, as at the end of a session (SPEC.md §5.4). */
    fun resetReference() {
        limits = DailyLimits(price)
    }

    /**
     * How many of 1,000 trades go down instead of up because of the distance to the reference. It is
     * negative below the reference.
     *
     * The distance is a part of the reference and not of the way to the limit. The upper limit is
     * farther away than the lower one, so prices would climb a little in every session.
     */
    private fun lean(): Int {
        val reference = limits.reference.value
        // A Long, because the product does not fit an Int for a high price.
        return (LEAN * (price.value - reference) / reference).toInt()
    }

    private companion object {
        /** At the reference, so many of 1,000 trades move the price up, and as many down. */
        const val MOVES_EACH_WAY = 300

        /**
         * The strength of the lean. It stays below [MOVES_EACH_WAY] up to the highest limit, 35%
         * above the reference, so that both ways are possible at every price.
         */
        const val LEAN = 700L

        /**
         * A prime above the number of all codes, 26^5. So a stock never gets the number that another
         * stock has with a neighbouring seed.
         */
        const val MORE_THAN_ALL_CODES = 11_881_379L

        /** Every stock has its own generator, so that adding one does not change the others. */
        fun randomOf(seed: Long, code: StockCode): Random {
            val codeNumber = code.value.fold(0L) { number, letter -> number * 26 + (letter - 'A') }
            return Random(seed * MORE_THAN_ALL_CODES + codeNumber)
        }
    }
}
