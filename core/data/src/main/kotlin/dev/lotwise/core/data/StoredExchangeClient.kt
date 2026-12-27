package dev.lotwise.core.data

import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.LinkState
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.OrderRequest
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.STOCKS
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.exchange.SubmitResult
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The exchange of this process, which starts from what the database has (SPEC.md §5.4). */
internal class StoredExchangeClient(
    private val dao: MarketDao,
    private val scope: CoroutineScope,
    private val seed: Long,
    private val clock: Clock,
    private val faults: FaultControl,
    private val stocks: List<Stock> = STOCKS,
) : ExchangeClient {
    override val link: StateFlow<LinkState> get() = TODO()

    override suspend fun connect() = TODO()

    override fun events(codes: Set<StockCode>): Flow<MarketEvent> = TODO()

    override suspend fun candles(code: StockCode) = TODO()

    override suspend fun submit(order: OrderRequest): SubmitResult = TODO()

    override suspend fun amend(id: ClientOrderId, price: Price, lots: Lots): SubmitResult = TODO()

    override suspend fun cancel(id: ClientOrderId): SubmitResult = TODO()

    override suspend fun orderState(id: ClientOrderId): RemoteOrder? = TODO()
}
