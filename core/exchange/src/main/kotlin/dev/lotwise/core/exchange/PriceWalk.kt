package dev.lotwise.core.exchange

import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Price

/**
 * The price of one [stock], market step by market step (SPEC.md §5.2).
 *
 * It starts at [price], which must be inside the daily limits of [reference].
 */
internal class PriceWalk(
    seed: Long,
    private val stock: Stock,
    reference: Price = stock.startPrice,
    price: Price = reference,
) {
    /** The price of the last trade. */
    val price: Price
        get() = TODO()

    val limits: DailyLimits
        get() = TODO()

    /** Runs one market step. Returns the price of the trade, or null when the stock did not trade. */
    fun step(): Price? = TODO()

    /** Makes the last price the new reference, as at the end of a session (SPEC.md §5.4). */
    fun resetReference(): Unit = TODO()
}
