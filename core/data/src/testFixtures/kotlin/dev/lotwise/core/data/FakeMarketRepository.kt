package dev.lotwise.core.data

import dev.lotwise.core.model.StockCode
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update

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

    private val details = MutableStateFlow(persistentMapOf<StockCode, StockDetails>())

    private val candles = MutableStateFlow(persistentMapOf<StockCode, ImmutableList<StockCandle>>())

    override val quotes: Flow<Latest<ImmutableMap<StockCode, StockQuote>>> =
        combine(details, downSince) { details, downSince ->
            val quotes = details.mapValues { it.value.quote }.toImmutableMap()
            Latest(quotes.takeIf { it.isNotEmpty() }, downSince)
        }

    override fun stock(code: StockCode): Flow<Latest<StockDetails>> {
        requireKnown(code)
        return combine(details, downSince) { details, downSince ->
            Latest(details[code], downSince)
        }
    }

    override fun candles(code: StockCode): Flow<ImmutableList<StockCandle>> {
        requireKnown(code)
        return candles.mapNotNull { it[code] }
    }

    /** Sets what [stock] brings, and its quote among the [quotes]. */
    fun setStock(code: StockCode, details: StockDetails) {
        requireKnown(code)
        this.details.update { it.putting(code, details) }
    }

    /** Sets a quote and keeps the book and the trades, which are empty at first. */
    fun setQuote(code: StockCode, quote: StockQuote) {
        val known = details.value[code] ?: stockDetails(quote)
        setStock(code, known.copy(quote = quote))
    }

    fun setCandles(code: StockCode, candles: List<StockCandle>) {
        requireKnown(code)
        this.candles.update { it.putting(code, candles.toImmutableList()) }
    }

    override suspend fun addToWatchlist(code: StockCode) {
        requireKnown(code)
        watchlist.update { (it + code).toImmutableSet() }
    }

    override suspend fun removeFromWatchlist(code: StockCode) {
        requireKnown(code)
        watchlist.update { (it - code).toImmutableSet() }
    }

    /** Does nothing, because no feature calls it. */
    override suspend fun saveLastPrices() = Unit

    /** Does nothing until it is cancelled, because no feature calls it. */
    override suspend fun saveLastPricesAtSessionEnds() = awaitCancellation()

    private fun requireKnown(code: StockCode) {
        require(stocks.any { it.code == code }) { "There is no stock $code" }
    }
}
