package dev.lotwise.core.data

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableList

// What a screen gets to know about the market. All of it is immutable.

/**
 * The newest [value] that is known, and since when the link to the exchange is down.
 *
 * | [value] | [downSince] | |
 * |---|---|---|
 * | null | null | still loading |
 * | null | a time | no link, and nothing to show |
 * | there | null | live |
 * | there | a time | stale since then |
 */
data class Latest<out T : Any>(val value: T?, val downSince: Instant?)

/** An invented company on the exchange. */
data class StockInfo(val code: StockCode, val name: String, val sector: StockSector)

enum class StockSector {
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

/**
 * What the running session has done with a stock so far.
 *
 * [price] is the last price, and [reference] is the previous close, from which the daily limits
 * come. [value] is the value of all trades together. Before the first trade of a session, all
 * prices are the [reference].
 */
data class StockQuote(
    val price: Price,
    val reference: Price,
    val open: Price,
    val high: Price,
    val low: Price,
    val value: Rupiah,
)

/** All [lots] that wait at one [price] on one side of a [StockBook]. */
data class PriceLevel(val price: Price, val lots: Lots)

/** The [bids] to buy and the [offers] to sell, each from the best price on. Both can be empty. */
data class StockBook(val bids: ImmutableList<PriceLevel>, val offers: ImmutableList<PriceLevel>)

/**
 * A trade of the market.
 *
 * [number] goes up by at least 1 from trade to trade of a stock, and a trade keeps it over a drop of
 * the link. So it is a key for a list, as long as somebody collects the stock. The time [at] is no
 * key, because the clock of the phone can be set back.
 */
data class StockTrade(val number: Long, val price: Price, val lots: Lots, val at: Instant)

/** One stock with its last [trades], 100 at most, from the newest to the oldest. */
data class StockDetails(
    val quote: StockQuote,
    val book: StockBook,
    val trades: ImmutableList<StockTrade>,
)

/**
 * The trades of the 10 seconds from [start] on. Without a trade, all four prices are the last price
 * before it, and [lots] is 0.
 */
data class StockCandle(
    val start: Instant,
    val open: Price,
    val high: Price,
    val low: Price,
    val close: Price,
    val lots: Lots,
)
