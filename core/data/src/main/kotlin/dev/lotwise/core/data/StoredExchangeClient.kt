package dev.lotwise.core.data

import dev.lotwise.core.exchange.Candle
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.LinkState
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.OrderRequest
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.STOCKS
import dev.lotwise.core.exchange.SimExchangeClient
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.exchange.SubmitResult
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * The simulated exchange of this process (SPEC.md §5.4). It starts from the last prices in the
 * database, with the session after the highest one there.
 *
 * The first call starts it, and from then on it runs in [scope]. Every call waits until the database
 * is read. The other parameters are those of the [SimExchangeClient].
 */
internal class StoredExchangeClient(
    private val dao: MarketDao,
    private val scope: CoroutineScope,
    private val seed: Long,
    private val clock: Clock,
    private val faults: FaultControl,
    private val stocks: List<Stock> = STOCKS,
) : ExchangeClient {
    private val mutableLink = MutableStateFlow(LinkState.Down)

    /** It follows the link of the exchange, so it can be a moment behind it. */
    override val link: StateFlow<LinkState> = mutableLink.asStateFlow()

    private val exchange = scope.async(start = CoroutineStart.LAZY) {
        val prices = dao.lastPrices().associate { it.code to it.price }
        val sessionId = (dao.highestSessionId() ?: 0) + 1
        val client = SimExchangeClient(seed, sessionId, clock, prices, faults, stocks)
        // In the scope and not in this block, which would never end then.
        scope.launch { client.run() }
        scope.launch { client.link.collect(mutableLink) }
        client
    }

    override suspend fun connect() = exchange.await().connect()

    override fun events(codes: Set<StockCode>): Flow<MarketEvent> =
        flow { emitAll(exchange.await().events(codes)) }

    override suspend fun candles(code: StockCode): List<Candle> = exchange.await().candles(code)

    override suspend fun submit(order: OrderRequest): SubmitResult = exchange.await().submit(order)

    override suspend fun amend(id: ClientOrderId, price: Price, lots: Lots): SubmitResult =
        exchange.await().amend(id, price, lots)

    override suspend fun amend(
        id: ClientOrderId,
        knownFilledLots: Lots,
        price: Price,
        lots: Lots,
    ): SubmitResult = TODO()

    override suspend fun cancel(id: ClientOrderId): SubmitResult = exchange.await().cancel(id)

    override suspend fun orderState(id: ClientOrderId): RemoteOrder? =
        exchange.await().orderState(id)
}
