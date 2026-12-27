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
)
