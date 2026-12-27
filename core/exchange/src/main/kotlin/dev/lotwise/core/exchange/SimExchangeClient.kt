package dev.lotwise.core.exchange

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class SimExchangeClient(
    seed: Long,
    firstSessionId: Long,
    clock: Clock,
    savedPrices: Map<StockCode, Price> = emptyMap(),
    faults: FaultControl = FaultControl(clock),
    stocks: List<Stock> = STOCKS,
) : ExchangeClient {
    override val link: StateFlow<LinkState> get() = TODO()

    suspend fun run(): Nothing = TODO()

    override suspend fun connect(): Unit = TODO()

    override fun events(codes: Set<StockCode>): Flow<MarketEvent> = TODO()

    override suspend fun candles(code: StockCode): List<Candle> = TODO()

    override suspend fun submit(order: OrderRequest): SubmitResult = TODO()

    override suspend fun amend(id: ClientOrderId, price: Price, lots: Lots): SubmitResult = TODO()

    override suspend fun cancel(id: ClientOrderId): SubmitResult = TODO()

    override suspend fun orderState(id: ClientOrderId): RemoteOrder? = TODO()
}
