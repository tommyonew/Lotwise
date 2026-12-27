package dev.lotwise.core.data

import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.MarketEvent.OrderChanged
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.OrderBook
import dev.lotwise.core.exchange.OrderRequest
import dev.lotwise.core.exchange.Quote
import dev.lotwise.core.exchange.RemoteFill
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.SimExchangeClient
import dev.lotwise.core.exchange.StockSnapshot
import dev.lotwise.core.exchange.SubmitResult
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

internal val A = orderId("a")
internal val B = orderId("b")
internal val C = orderId("c")

/** An exchange that does what the test says. It never looks at a request. */
internal class ScriptedExchange(clock: Clock) :
    ExchangeClient by SimExchangeClient(1, 1, clock, stocks = emptyList()) {
    private val events = Channel<MarketEvent>(Channel.UNLIMITED)

    /** The order of each request that has arrived. */
    val requests = mutableListOf<ClientOrderId>()

    /** What it says to every request. */
    var answer: suspend () -> SubmitResult = { SubmitResult.Accepted }

    /** What it knows of an order. Until a test sets this, nobody can ask, because the link is down. */
    var state: suspend (ClientOrderId) -> RemoteOrder? = { throw LinkDown() }

    private var seq = 0L

    /** From now on every request waits for this answer. */
    fun holdAnswer(): CompletableDeferred<SubmitResult> =
        CompletableDeferred<SubmitResult>().also { answer = it::await }

    /** The link is up, and from now on it knows only these [orders]. */
    fun has(vararg orders: RemoteOrder) {
        state = { id -> orders.find { it.clientOrderId == id } }
    }

    fun tell(order: RemoteOrder) {
        events.trySend(OrderChanged(++seq, order))
    }

    /** What every new connection starts with. The reference of [CODE] is 1,000. */
    fun tellSnapshot(lastPrice: Int = 1_000) {
        val quote = Price(lastPrice).let { Quote(it, Price(1_000), it, it, it, Rupiah(0)) }
        val stock = StockSnapshot(quote, OrderBook(emptyList(), emptyList()), emptyList())
        events.trySend(Snapshot(++seq, sessionId = 7, mapOf(CODE to stock)))
    }

    override suspend fun connect() = Unit

    override fun events(codes: Set<StockCode>): Flow<MarketEvent> = events.receiveAsFlow()

    override suspend fun submit(order: OrderRequest): SubmitResult = request(order.clientOrderId)

    override suspend fun amend(
        id: ClientOrderId,
        knownFilledLots: Lots,
        price: Price,
        lots: Lots,
    ): SubmitResult = request(id)

    override suspend fun cancel(id: ClientOrderId): SubmitResult = request(id)

    override suspend fun orderState(id: ClientOrderId): RemoteOrder? = state(id)

    private suspend fun request(id: ClientOrderId): SubmitResult {
        requests += id
        return answer()
    }
}

/** A repository on this exchange and the [database]. The app is visible and has a snapshot. */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.startOrders(
    exchange: ScriptedExchange,
    database: LotwiseDatabase,
    dispatcher: TestDispatcher,
    threads: CoroutineContext = dispatcher,
    computation: CoroutineDispatcher = dispatcher,
    lastPrice: Int = 1_000,
): OrderRepository {
    // As in the app, a request that throws does not end the others.
    val scope = backgroundScope + SupervisorJob(backgroundScope.coroutineContext.job) + threads
    val clock = VirtualClock(dispatcher.scheduler)
    val connection = ExchangeConnection(exchange, scope, clock, Random(1), setOf(CODE))
    val repository =
        DefaultOrderRepository(connection, exchange, database, clock, scope, computation)
    backgroundScope.launch { repository.applyOrderEvents() }
    runCurrent()
    exchange.tellSnapshot(lastPrice)
    connection.updates.first()
    return repository
}

/** A buy of [CODE] as the exchange knows it. */
internal fun remote(
    id: ClientOrderId,
    state: OrderState,
    price: Int,
    lots: Int,
    vararg fills: RemoteFill,
) = RemoteOrder(
    id,
    CODE,
    Side.Buy,
    Price(price),
    Lots(lots),
    state,
    reason = null,
    fills.toList(),
)

internal fun fill(fillNo: Int, price: Int, lots: Int, at: Instant = NOON) =
    RemoteFill(fillNo, Price(price), Lots(lots), at)
