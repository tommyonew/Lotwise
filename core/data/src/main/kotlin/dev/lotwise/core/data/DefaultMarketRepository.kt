package dev.lotwise.core.data

import dev.lotwise.core.data.ConnectionUpdate.Down
import dev.lotwise.core.data.ConnectionUpdate.Event
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.STOCKS
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.transformLatest

/**
 * The [MarketRepository] on the [connection] to the exchange. The [client] is the one of the
 * connection.
 *
 * The [scope] has to run one coroutine at a time. A new collector gets a snapshot and, when the link
 * is down, the drop right after it. On two threads, it could see the old values as live in between.
 */
internal class DefaultMarketRepository(
    private val connection: ExchangeConnection,
    private val client: ExchangeClient,
    private val dao: MarketDao,
    private val clock: Clock,
    scope: CoroutineScope,
    stocks: List<Stock> = STOCKS,
) : MarketRepository {
    override val stocks: ImmutableList<StockInfo> =
        stocks.map { it.toStockInfo() }.toImmutableList()

    // Every event is read at once, but a state flow only gives its newest state to who comes back to
    // it. The first one does so for the pause between two updates, and the second one for a slow
    // collector. conflate() would not do: it gives a waiting collector the first of several changes.
    private val market: Flow<Latest<MarketState>> = connection.updates
        .runningFold(LOADING) { latest, update ->
            when (update) {
                is Event -> Latest(latest.value.after(update.event), downSince = null)
                is Down -> latest.copy(downSince = update.since)
            }
        }
        .stateIn(scope, WHILE_COLLECTED, LOADING)
        .transform { latest ->
            emit(latest)
            // Loading is no change, so the first snapshot does not have to wait for it.
            if (latest != LOADING) delay(LIMIT)
        }
        .stateIn(scope, WHILE_COLLECTED, LOADING)

    override val quotes: Flow<Latest<ImmutableMap<StockCode, StockQuote>>> =
        market.map { Latest(it.value?.quotes, it.downSince) }.distinctUntilChanged()

    override fun stock(code: StockCode): Flow<Latest<StockDetails>> {
        requireKnown(code)
        return market.map { Latest(it.value?.stocks?.getValue(code), it.downSince) }
            .distinctUntilChanged()
    }

    private val candles: Map<StockCode, Lazy<Flow<ImmutableList<StockCandle>>>> =
        stocks.associate { stock ->
            stock.code to lazy {
                candlesOf(stock.code).stateIn(scope, WHILE_COLLECTED, null).filterNotNull()
            }
        }

    override fun candles(code: StockCode): Flow<ImmutableList<StockCandle>> {
        requireKnown(code)
        return candles.getValue(code).value
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun candlesOf(code: StockCode): Flow<ImmutableList<StockCandle>> = connection.updates
        .filter { it is Event && it.event is Snapshot }
        .transformLatest {
            while (true) {
                val candles = try {
                    client.candles(code)
                } catch (_: LinkDown) {
                    // The next snapshot starts this again.
                    break
                }
                emit(candles.map { it.toStockCandle() }.toImmutableList())
                delay(CANDLE_REFRESH)
            }
        }

    override val watchlist: Flow<ImmutableSet<StockCode>> =
        dao.observeWatchlist().map { it.toImmutableSet() }

    override suspend fun addToWatchlist(code: StockCode) {
        requireKnown(code)
        dao.addToWatchlist(WatchlistRow(code, clock.now()))
    }

    override suspend fun removeFromWatchlist(code: StockCode) {
        requireKnown(code)
        dao.removeFromWatchlist(code)
    }

    override suspend fun saveLastPrices() {
        connection.lastSnapshot?.let { save(it) }
    }

    override suspend fun saveLastPricesAtSessionEnds() {
        var last: Snapshot? = null
        connection.updates.collect { update ->
            if (update !is Event) return@collect
            val next = last?.after(update.event) ?: update.event as Snapshot
            // Not by the event: a session can also end while the link is down.
            last?.let { if (it.sessionId < next.sessionId) save(it) }
            last = next
        }
    }

    private suspend fun save(snapshot: Snapshot) = dao.saveLastPrices(
        snapshot.stocks.map { (code, stock) ->
            LastPriceRow(code, stock.quote.price, snapshot.sessionId)
        },
    )

    private fun requireKnown(code: StockCode) {
        require(code in candles) { "There is no stock $code" }
    }

    private companion object {
        val LOADING = Latest<MarketState>(value = null, downSince = null)

        /** The shortest time between two updates for the UI (SPEC.md §6). */
        val LIMIT = 100.milliseconds

        val CANDLE_REFRESH = 1.seconds

        // At once, because the connection stays open for 5 more seconds and remembers everything.
        val WHILE_COLLECTED = SharingStarted.WhileSubscribed(replayExpiration = Duration.ZERO)
    }
}
