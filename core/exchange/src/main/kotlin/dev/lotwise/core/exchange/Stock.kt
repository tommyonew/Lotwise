package dev.lotwise.core.exchange

import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode

/**
 * An invented company on the simulated exchange (SPEC.md §5.2, D-01).
 *
 * [tradesPer1000Steps] says how busy the stock is: in so many of 1,000 market steps it trades, on
 * average. The constructor throws when this is not a number from 1 to 1,000.
 */
data class Stock(
    val code: StockCode,
    val name: String,
    val sector: Sector,
    val startPrice: Price,
    internal val tradesPer1000Steps: Int,
) {
    init {
        require(tradesPer1000Steps in 1..1_000) {
            "A stock cannot trade in $tradesPer1000Steps of 1,000 steps"
        }
    }
}

enum class Sector {
    Agriculture,
    Consumer,
    Energy,
    Finance,
    Health,
    Materials,
    Media,
    Mining,
    Property,
    Technology,
    Telecom,
    Transport,
}
