package dev.lotwise.core.exchange

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.selects.select

/**
 * The simulated exchange behind a link that can break (SPEC.md §5). It is safe to use from several
 * threads at once.
 *
 * [firstSessionId] is the id of the start-up session. It begins with the [savedPrices], and with the
 * start price of a stock that has none. The link breaks only through [faults].
 */
class SimExchangeClient(
    seed: Long,
    firstSessionId: Long,
    clock: Clock,
    savedPrices: Map<StockCode, Price> = emptyMap(),
    faults: FaultControl = FaultControl(clock),
    stocks: List<Stock> = STOCKS,
) : ExchangeClient {
    private val exchange = SimExchange(seed, firstSessionId, clock, savedPrices, stocks)

    private val feed = EventFeed()

    private val breakableLink = faults.link

    private val knownCodes = stocks.map { it.code }.toSet()

    override val link: StateFlow<LinkState> = breakableLink.state

    /**
     * Runs the exchange until the caller is cancelled, whether the link is up or not. Before its
     * start-up session is over, nobody can [connect].
     *
     * Throws when it is called a second time.
     */
    suspend fun run(): Nothing = exchange.run { updates -> feed.tell(market = this, updates) }

    /** Waits until the start-up session is over, unless the link drops in the meantime. */
    override suspend fun connect(): Unit = orCancelled {
        val connection = breakableLink.newConnection()
        select {
            exchange.startUp.onJoin {}
            connection.onJoin {}
        }
        breakableLink.open(connection)
    }

    override fun events(codes: Set<StockCode>): Flow<MarketEvent> {
        // A copy, because the caller may still change its own set.
        val wanted = codes.toSet().onEach(::requireKnown)
        return flow {
            orCancelled {
                val reader = EventFeed.Reader(wanted)
                // Closed and not cancelled: events from before the drop still reach the reader, and
                // the LinkDown comes after them.
                val onDrop = breakableLink.connection()
                    .invokeOnCompletion { reader.channel.close(LinkDown()) }
                try {
                    exchange.withMarket { feed.open(reader, it) }
                    emitAll(reader.channel)
                } finally {
                    feed.close(reader)
                    onDrop.dispose()
                }
            }
        }
    }

    override suspend fun candles(code: StockCode): List<Candle> {
        requireKnown(code)
        return request { exchange.withMarket { it.candles(code) } }
    }

    override suspend fun submit(order: OrderRequest): SubmitResult = request { connection ->
        exchange.submit(order, onTurn = connection::requireUp) { answer ->
            if (answer == SubmitResult.Accepted) breakableLink.onReply(connection)
        }
    }

    override suspend fun amend(id: ClientOrderId, price: Price, lots: Lots): SubmitResult =
        request { connection -> exchange.amend(id, price, lots, onTurn = connection::requireUp) }

    override suspend fun amend(
        id: ClientOrderId,
        knownFilledLots: Lots,
        price: Price,
        lots: Lots,
    ): SubmitResult = TODO()

    override suspend fun cancel(id: ClientOrderId): SubmitResult =
        request { connection -> exchange.cancel(id, onTurn = connection::requireUp) }

    override suspend fun orderState(id: ClientOrderId): RemoteOrder? =
        request { exchange.orderState(id) }

    private suspend fun <T> request(send: suspend (connection: Job) -> T): T = orCancelled {
        val connection = breakableLink.connection()
        val answer = send(connection)
        // The link broke after the exchange had received the request, so the reply is lost.
        connection.requireUp()
        answer
    }

    /** Runs [block]. When it throws [LinkDown], a cancelled caller ends as cancelled instead. */
    private suspend fun <T> orCancelled(block: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        try {
            return block()
        } catch (e: LinkDown) {
            currentCoroutineContext().ensureActive()
            throw e
        }
    }

    private fun requireKnown(code: StockCode) {
        require(code in knownCodes) { "The exchange has no stock $code" }
    }
}
