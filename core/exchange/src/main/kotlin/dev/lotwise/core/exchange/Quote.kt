package dev.lotwise.core.exchange

import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.times

/**
 * What a session has done with one stock so far (SPEC.md §7).
 *
 * [price] is the last price, and [reference] is the last price of the session before. [open],
 * [high] and [low] are prices of trades, and [value] is the value of all trades together. So they
 * agree with the candles of the session that have a trade. Before the first trade, all prices are
 * the [reference].
 */
data class Quote(
    val price: Price,
    val reference: Price,
    val open: Price,
    val high: Price,
    val low: Price,
    val value: Rupiah,
) {
    /** A session without a trade. */
    internal constructor(reference: Price) :
        this(reference, reference, reference, reference, reference, Rupiah(0))

    internal fun after(trade: Trade): Quote {
        val isFirst = value == Rupiah(0)
        return copy(
            price = trade.price,
            open = if (isFirst) trade.price else open,
            high = if (isFirst) trade.price else maxOf(high, trade.price),
            low = if (isFirst) trade.price else minOf(low, trade.price),
            value = value + trade.price * trade.lots,
        )
    }
}
