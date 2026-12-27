package dev.lotwise.core.exchange

import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah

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
)
