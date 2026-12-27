package dev.lotwise.core.exchange

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import kotlin.time.Instant

/**
 * The trades of one stock in the 10 seconds from [start] on (SPEC.md §5.4).
 *
 * It goes from its first trade, [open], to its last one, [close]. Without a trade, all four prices
 * are the last price before it, and [lots] is 0.
 */
data class Candle(
    val start: Instant,
    val open: Price,
    val high: Price,
    val low: Price,
    val close: Price,
    val lots: Lots,
) {
    /** A candle without a trade. */
    internal constructor(start: Instant, lastPrice: Price) :
        this(start, lastPrice, lastPrice, lastPrice, lastPrice, Lots(0))

    internal fun after(trade: Trade): Candle {
        val isFirst = lots == Lots(0)
        return copy(
            open = if (isFirst) trade.price else open,
            high = if (isFirst) trade.price else maxOf(high, trade.price),
            low = if (isFirst) trade.price else minOf(low, trade.price),
            close = trade.price,
            lots = lots + trade.lots,
        )
    }
}
