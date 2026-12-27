package dev.lotwise.core.data

import dev.lotwise.core.model.StockCode
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A market that a test sets. It starts as still loading, without a star.
 *
 * A stock is known as soon as the test has set its details or its quote.
 */
class FakeMarketRepository(
    override val stocks: ImmutableList<StockInfo> = persistentListOf(stockInfo("AAAAA")),
) : MarketRepository {
    /** Since when the link is down, or null while it is up. */
    val downSince = MutableStateFlow<Instant?>(null)

    override val watchlist = MutableStateFlow<ImmutableSet<StockCode>>(persistentSetOf())

    override val quotes: Flow<Latest<ImmutableMap<StockCode, StockQuote>>> get() = TODO()

    override fun stock(code: StockCode): Flow<Latest<StockDetails>> = TODO()

    override fun candles(code: StockCode): Flow<ImmutableList<StockCandle>> = TODO()

    /** Sets what [stock] brings, and its quote among the [quotes]. */
    fun setStock(code: StockCode, details: StockDetails): Unit = TODO()

    /** Sets a quote and keeps the book and the trades, which are empty at first. */
    fun setQuote(code: StockCode, quote: StockQuote): Unit = TODO()

    fun setCandles(code: StockCode, candles: List<StockCandle>): Unit = TODO()

    override suspend fun addToWatchlist(code: StockCode): Unit = TODO()

    override suspend fun removeFromWatchlist(code: StockCode): Unit = TODO()

    override suspend fun saveLastPrices(): Unit = TODO()

    override suspend fun saveLastPricesAtSessionEnds(): Unit = TODO()
}
