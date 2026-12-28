package dev.lotwise.core.data

import android.database.sqlite.SQLiteException
import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.Sector
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.exchange.SubmitResult
import dev.lotwise.core.model.Account
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.random.Random
import kotlin.time.Duration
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
import org.junit.Assert.assertEquals
import org.junit.Assert.fail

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

    val exchange =
        LossyExchange(
            StoredExchangeClient(database.market, scope, seed, clock, faults, stocks),
            faults,
        )

    val connection =
        ExchangeConnection(exchange, scope, clock, Random(1), stocks.map { it.code }.toSet())

    val repository = newRepository()

    private val events = mutableListOf<Job>()

    val hearsEvents: Boolean get() = events.isNotEmpty()

    /** Another repository on the same database and the same exchange. */
    fun newRepository() =
        DefaultOrderRepository(connection, exchange, database, clock, scope, dispatcher)

    /** The app becomes visible: it connects, and from now on it hears what happens to the orders. */
    fun startEvents() {
        beginEvents()
        test.runCurrent()
    }

    /** Like [startEvents], but nothing has happened yet when it returns. */
    fun beginEvents() {
        events += test.backgroundScope.launch { repository.applyOrderEvents() }
    }

    /** The app is no longer visible. Requests still work, but nobody hears the events. */
    fun stopEvents() {
        cancelEvents()
        test.runCurrent()
    }

    private fun cancelEvents() {
        events.forEach { it.cancel() }
        events.clear()
    }

    /** The process ends at once, and with it the exchange and every request. */
    suspend fun end() {
        cancelEvents()
        scope.coroutineContext.job.cancelAndJoin()
    }

    /** The orders and the account after everything that happens at once. */
    suspend fun now(): OrdersAndAccount {
        test.runCurrent()
        return repository.ordersAndAccount.first()
    }

    suspend fun remote(id: String): RemoteOrder? = exchange.orderState(orderId(id))

    suspend fun assertStoredAsAtExchange(vararg ids: String) {
        val stored = database.orders.read()
        for (id in ids) assertEquals(remote(id)?.known(), stored.known(id))
    }

    suspend fun place(id: String, draft: OrderDraft.New): OrderAnswer.ToPlace =
        repository.place(orderId(id), draft)

    suspend fun amend(id: String, price: Int, lots: Int): OrderAnswer.ToAmend =
        repository.amend(orderId(id), price, Lots(lots))

    suspend fun amend(id: String, shown: OrderTerms, price: Int, lots: Int): OrderAnswer.ToAmend =
        repository.amend(orderId(id), shown, price, Lots(lots))

    suspend fun cancel(id: String): OrderAnswer.ToCancel = repository.cancel(orderId(id))
}

/** An amend by a user who has seen the terms that are stored now. */
internal suspend fun OrderRepository.amend(
    id: ClientOrderId,
    price: Int,
    lots: Lots,
): OrderAnswer.ToAmend =
    amend(id, ordersAndAccount.first().order(id.value).order.terms, price, lots)

/**
 * The [exchange] on a link that can also break between an amend and its answer. [FaultControl] can do
 * that only for a new order.
 */
internal class LossyExchange(
    private val exchange: ExchangeClient,
    private val faults: FaultControl,
) : ExchangeClient by exchange {
    private var losesNextAmend = false

    /** The terms of each order just before the last amend that has reached the exchange. */
    val termsBefore = mutableMapOf<ClientOrderId, OrderTerms>()

    /** The next accepted amend still brings its event, but the link breaks before its answer. */
    fun loseNextAmend() {
        losesNextAmend = true
    }

    override suspend fun amend(
        id: ClientOrderId,
        knownFilledLots: Lots,
        price: Price,
        lots: Lots,
    ): SubmitResult {
        exchange.orderState(id)?.let { termsBefore[id] = OrderTerms(it.limitPrice, it.lots) }
        val result = exchange.amend(id, knownFilledLots, price, lots)
        if (losesNextAmend && result == SubmitResult.Accepted) {
            losesNextAmend = false
            faults.dropLink(Duration.ZERO)
            throw LinkDown()
        }
        return result
    }
}

/**
 * Runs a [request] while the disk is too full to store the price and the lots of an order that is
 * there already. The request must fail because of that.
 */
internal suspend fun LotwiseDatabase.whileFull(request: suspend () -> Unit) {
    useWriterConnection {
        it.executeSQL(
            """
            CREATE TRIGGER disk_full BEFORE UPDATE OF limitPrice, lots ON orders
            BEGIN SELECT RAISE(ABORT, 'disk full'); END
            """,
        )
    }
    assertCannotStore(request)
    useWriterConnection { it.executeSQL("DROP TRIGGER disk_full") }
}

/** For one of several requests in the same [whileFull]. */
internal suspend fun assertCannotStore(request: suspend () -> Unit) {
    try {
        request()
    } catch (_: SQLiteException) {
        // What a full disk throws as well.
        return
    }
    fail("The disk was not too full")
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

/** P1 of SPEC.md §4.4. */
internal fun Account.assertNothingIsLost() {
    val bases = positions.fold(Rupiah(0)) { sum, it -> sum + it.basis }
    assertEquals(Rupiah(100_000_000) + realisedProfit, cash + bases)
}
