package dev.lotwise.core.data

import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.Sector
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

/**
 * What an app process has for the orders: the [database], the real simulated exchange with these
 * [stocks], the connection and the repository. All of it runs in virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class OrderApp(
    private val test: TestScope,
    val database: LotwiseDatabase,
    private val dispatcher: TestDispatcher,
    seed: Long,
    stocks: List<Stock>,
) {
    private val clock = VirtualClock(dispatcher.scheduler)

    // As in the app, a request that throws does not end the others.
    private val scope =
        test.backgroundScope + SupervisorJob(test.backgroundScope.coroutineContext.job)

    val faults = FaultControl(clock)

    val exchange = StoredExchangeClient(database.market, scope, seed, clock, faults, stocks)

    val connection =
        ExchangeConnection(exchange, scope, clock, Random(1), stocks.map { it.code }.toSet())

    val repository = newRepository()

    private var events: Job? = null

    val hearsEvents: Boolean get() = events != null

    /** Another repository on the same database and the same exchange. */
    fun newRepository() =
        DefaultOrderRepository(connection, exchange, database, clock, scope, dispatcher)

    /** The app becomes visible: it connects, and from now on it hears what happens to the orders. */
    fun startEvents() {
        events = test.backgroundScope.launch { repository.applyOrderEvents() }
        test.runCurrent()
    }

    /** The app is no longer visible. Requests still work, but nobody hears the events. */
    fun stopEvents() {
        events?.cancel()
        events = null
        test.runCurrent()
    }

    /** The process ends, and with it the exchange. */
    suspend fun end() = scope.coroutineContext.job.cancelAndJoin()

    /** The orders and the account after everything that happens at once. */
    suspend fun now(): OrdersAndAccount {
        test.runCurrent()
        return repository.ordersAndAccount.first()
    }

    suspend fun remote(id: String): RemoteOrder? = exchange.orderState(orderId(id))

    suspend fun place(id: String, draft: OrderDraft.New): OrderAnswer.ToPlace =
        repository.place(orderId(id), draft)

    suspend fun amend(id: String, price: Int, lots: Int): OrderAnswer.ToAmend =
        repository.amend(orderId(id), price, Lots(lots))

    suspend fun cancel(id: String): OrderAnswer.ToCancel = repository.cancel(orderId(id))
}

internal fun orderId(id: String) = ClientOrderId(id)

internal fun buy(price: Int, lots: Int, code: StockCode = CODE) =
    OrderDraft.New(code, Side.Buy, price, Lots(lots))

internal fun sell(price: Int, lots: Int, code: StockCode = CODE) =
    OrderDraft.New(code, Side.Sell, price, Lots(lots))

/** A stock that trades in so many of 1,000 market steps. */
internal fun testStock(code: StockCode, price: Int, trades: Int) =
    Stock(code, "Any", Sector.Media, Price(price), trades)

/** What the app and the exchange both know of an order, so that a test can compare the two. */
internal data class KnownOrder(
    val price: Price,
    val lots: Lots,
    val state: OrderState,
    val fills: List<FillRow>,
)

internal fun RemoteOrder.known() = KnownOrder(
    limitPrice,
    lots,
    state,
    fills.map { FillRow(clientOrderId, it.fillNo, it.price, it.lots, it.at) },
)

internal fun OrdersAndFills.known(id: String): KnownOrder {
    val row = orders.single { it.clientOrderId.value == id }
    val fills = fills.filter { it.clientOrderId == row.clientOrderId }
    return KnownOrder(row.limitPrice, row.lots, row.state, fills)
}

internal fun OrdersAndAccount.order(id: String): PlacedOrder =
    orders.single { it.order.clientOrderId.value == id }
