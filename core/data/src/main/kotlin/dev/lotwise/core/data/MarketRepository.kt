package dev.lotwise.core.data

import dev.lotwise.core.model.StockCode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.coroutines.flow.Flow

/**
 * The market and the watchlist (SPEC.md §6).
 *
 * While somebody collects from it, there is a connection to the exchange. All collectors share it.
 * A flow of the market brings at most one update in 100 ms, which holds all changes. The first
 * change after a quiet time comes at once.
 *
 * Every function with a code throws [IllegalArgumentException] when it is not one of the [stocks].
 */
interface MarketRepository {
    /** All stocks, from the cheapest to the most expensive one at the very first start. */
    val stocks: ImmutableList<StockInfo>

    /** The quotes of all [stocks] together. A quote that has not changed stays the same object. */
    val quotes: Flow<Latest<ImmutableMap<StockCode, StockQuote>>>

    fun stock(code: StockCode): Flow<Latest<StockDetails>>

    /**
     * The candles of the session before and of the running one, from the oldest to the unfinished
     * one, about once a second. They have no part in the updates of [stock], so the last candle can
     * be a little older than the quote.
     *
     * The flow brings nothing until the first candles are there, and nothing while the link is down.
     * Whether they are stale is what [stock] says.
     */
    fun candles(code: StockCode): Flow<ImmutableList<StockCandle>>

    /** The stocks with a star, in the order in which the user has added them. */
    val watchlist: Flow<ImmutableSet<StockCode>>

    /** Changes nothing when the stock is there already. */
    suspend fun addToWatchlist(code: StockCode)

    suspend fun removeFromWatchlist(code: StockCode)

    /**
     * Stores the last known prices, so that the next process can start from them. Does nothing when
     * no price is known yet. It needs no collector, so it can be called when the app goes to the
     * background, from a scope that lives on there.
     */
    suspend fun saveLastPrices()

    /**
     * Stores the last prices at the end of every session, until the caller is cancelled. It keeps
     * the connection open, so it should run only while the app is visible.
     */
    suspend fun saveLastPricesAtSessionEnds()
}
