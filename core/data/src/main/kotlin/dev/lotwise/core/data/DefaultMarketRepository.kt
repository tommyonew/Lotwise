package dev.lotwise.core.data

import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.STOCKS
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

internal class DefaultMarketRepository(
    private val connection: ExchangeConnection,
    private val client: ExchangeClient,
    private val dao: MarketDao,
    private val clock: Clock,
    scope: CoroutineScope,
    stocks: List<Stock> = STOCKS,
) : MarketRepository {
    override val stocks: ImmutableList<StockInfo> get() = TODO()

    override val quotes: Flow<Latest<ImmutableMap<StockCode, StockQuote>>> get() = TODO()

    override fun stock(code: StockCode): Flow<Latest<StockDetails>> = TODO()

    override fun candles(code: StockCode): Flow<ImmutableList<StockCandle>> = TODO()

    override val watchlist: Flow<ImmutableSet<StockCode>> get() = TODO()

    override suspend fun addToWatchlist(code: StockCode) = TODO()

    override suspend fun removeFromWatchlist(code: StockCode) = TODO()

    override suspend fun saveLastPrices() = TODO()

    override suspend fun saveLastPricesAtSessionEnds() = TODO()
}
