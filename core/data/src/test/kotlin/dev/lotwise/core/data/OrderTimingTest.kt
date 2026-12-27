package dev.lotwise.core.data

import android.database.sqlite.SQLiteException
import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.OrderAnswer.Accepted
import dev.lotwise.core.data.OrderAnswer.FilledMeanwhile
import dev.lotwise.core.data.OrderAnswer.NoConnection
import dev.lotwise.core.data.OrderAnswer.NotOpen
import dev.lotwise.core.data.OrderAnswer.Problems
import dev.lotwise.core.data.OrderAnswer.Refused
import dev.lotwise.core.data.OrderAnswer.Unknown
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.MarketEvent.OrderChanged
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.OrderBook
import dev.lotwise.core.exchange.OrderRequest
import dev.lotwise.core.exchange.Quote
import dev.lotwise.core.exchange.RefusalReason
import dev.lotwise.core.exchange.RemoteFill
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.SimExchangeClient
import dev.lotwise.core.exchange.StockSnapshot
import dev.lotwise.core.exchange.SubmitResult
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderProblem.NotEnoughCash
import dev.lotwise.core.model.OrderProblem.OutsideLimits
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The repository with an exchange whose answers and events come from the test, so that they come in
 * every order in which a real link can bring them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OrderTimingTest {
    private val dispatcher = StandardTestDispatcher()
    private val database = openDatabase(queryContext = dispatcher)
    private val clock = VirtualClock(dispatcher.scheduler)
    private val exchange = ScriptedExchange(clock)

    @After
    fun close() = database.close()

    @Test
    fun `an event waits until the answer of the amend before it is stored`() = runTest(dispatcher) {
        val repository = start()
        repository.place(A, buy(1_000, 10))
        val answer = exchange.holdAnswer()
        val amended = async { repository.amend(A, 1_000, Lots(20)) }
        runCurrent()

        // 15 of the 20 new lots. For the 10 lots that are still stored, that is too much.
        exchange.tell(remote(A, OrderState.Partial, 1_000, 20, fill(1, 1_000, 15)))
        runCurrent()
        assertEquals(Lots(10), repository.now().order("a").order.remainingLots)

        answer.complete(SubmitResult.Accepted)
        assertEquals(Accepted, amended.await())
        assertEquals(Lots(5), repository.now().order("a").order.remainingLots)
    }

    @Test
    fun `a new order waits until the new hold of an amend is stored`() = runTest(dispatcher) {
        val repository = start()
        repository.place(A, buy(1_000, 10))
        val answer = exchange.holdAnswer()
        val amended = async { repository.amend(A, 1_000, Lots(600)) }
        runCurrent()
        val placed = async { repository.place(B, buy(1_000, 600)) }
        runCurrent()
        assertFalse(placed.isCompleted)

        answer.complete(SubmitResult.Accepted)

        // 600 lots at 1,000 cost 60,000,000 and the fee 90,000, and 39,910,000 are left.
        assertEquals(Accepted, amended.await())
        val problem = NotEnoughCash(Rupiah(20_180_000), heldByOthers = Rupiah(60_090_000))
        assertEquals(Problems(persistentListOf(problem)), placed.await())
        assertEquals(Rupiah(39_910_000), repository.now().account.availableCash)
    }

    @Test
    fun `a request runs to its end although its caller is gone`() = runTest(dispatcher) {
        val repository = start()
        val requests = listOf<suspend () -> OrderAnswer>(
            { repository.place(A, buy(1_000, 10)) },
            { repository.amend(A, 995, Lots(20)) },
        )
        for (request in requests) {
            val answer = exchange.holdAnswer()
            val caller = launch { request() }
            runCurrent()
            caller.cancel()
            runCurrent()
            answer.complete(SubmitResult.Accepted)
            runCurrent()
        }

        val order = repository.now().order("a").order
        assertEquals(OrderState.Open, order.state)
        assertEquals(Price(995) to Lots(20), order.limitPrice to order.lots)
    }

    @Test
    fun `a request whose caller is gone still holds up events and other requests`() =
        runTest(dispatcher) {
            val repository = start()
            repository.place(A, buy(1_000, 10))
            val answer = exchange.holdAnswer()
            val caller = launch { repository.amend(A, 1_000, Lots(20)) }
            runCurrent()
            caller.cancel()

            exchange.tell(remote(A, OrderState.Partial, 1_000, 20, fill(1, 1_000, 15)))
            val placed = async { repository.place(B, buy(1_000, 1)) }
            runCurrent()
            assertFalse(placed.isCompleted)
            assertEquals(listOf(A, A), exchange.requests)
            assertEquals(Lots(10), repository.now().order("a").order.remainingLots)

            answer.complete(SubmitResult.Accepted)
            assertEquals(Accepted, placed.await())
            val order = repository.now().order("a").order
            assertEquals(Lots(15) to Lots(20), order.filledLots to order.lots)
        }

    @Test
    fun `after an amend with a lost reply nothing is spent until its result is known`() =
        runTest(dispatcher) {
            val repository = start()
            repository.place(A, buy(1_000, 10))
            repository.place(B, buy(1_000, 10))
            exchange.answer = { throw LinkDown() }
            assertEquals(Unknown, repository.amend(A, 995, Lots(20)))
            exchange.answer = { SubmitResult.Accepted }
            val requests = exchange.requests.toList()

            assertEquals(NoConnection, repository.place(orderId("c"), buy(1_000, 1)))
            assertEquals(NoConnection, repository.amend(A, 1_000, Lots(11)))
            assertEquals(NoConnection, repository.amend(B, 1_000, Lots(11)))
            assertEquals(requests, exchange.requests)

            // The 15 lots do not fit the 10 that are stored, so only the other order takes its fill:
            // 10 lots at 1,000 for 1,001,500. The first one still holds the same amount.
            exchange.tell(remote(A, OrderState.Partial, 995, 20, fill(1, 995, 15)))
            exchange.tell(remote(B, OrderState.Filled, 1_000, 10, fill(1, 1_000, 10)))
            val now = repository.now()
            assertEquals(listOf(B, A), now.orders.map { it.order.clientOrderId })
            assertEquals(OrderState.Open, now.order("a").order.state)
            assertEquals(Price(1_000) to Lots(10), now.order("a").order.run { limitPrice to lots })
            assertEquals(OrderState.Filled, now.order("b").order.state)
            assertEquals(Rupiah(98_998_500), now.account.cash)
            assertEquals(Rupiah(1_001_500), now.account.heldCash)

            // These two spend nothing.
            assertEquals(Accepted, repository.place(B, buy(1_000, 10)))
            assertEquals(Accepted, repository.cancel(A))
        }

    @Test
    fun `after an accepted amend that cannot be stored nothing is spent either`() =
        runTest(dispatcher) {
            val repository = start()
            repository.place(A, buy(995, 10))
            // As if the disk was full at that moment.
            database.useWriterConnection {
                it.executeSQL(
                    """
                    CREATE TRIGGER disk_full BEFORE UPDATE OF limitPrice, lots ON orders
                    BEGIN SELECT RAISE(ABORT, 'disk full'); END
                    """,
                )
            }
            try {
                repository.amend(A, 995, Lots(900))
                fail("The amend was stored")
            } catch (_: SQLiteException) {
                // What a full disk throws as well.
            }
            assertEquals(Lots(10), repository.now().order("a").order.lots)
            val requests = exchange.requests.toList()

            // 900 lots at 995 cost 89,684,325. The exchange can use that for the first order, but
            // only 10 lots of it are stored. A second order like that would need 179,368,650.
            assertEquals(NoConnection, repository.place(B, buy(995, 900)))
            assertEquals(NoConnection, repository.amend(A, 995, Lots(900)))
            assertEquals(requests, exchange.requests)
        }

    @Test
    fun `a fill from after an amend is not stored when the reply gets lost right behind it`() =
        runTest(dispatcher) {
            // The amend changes only the lots, or only the price of 10 lots at 1,000. The 15 lots of
            // the first case would not even fit what is stored.
            for ((price, lots, filled) in listOf(Triple(1_000, 20, 15), Triple(1_005, 10, 5))) {
                val database = openDatabase(queryContext = dispatcher)
                val exchange = ScriptedExchange(clock)
                val repository = start(database, exchange = exchange)
                repository.place(A, buy(1_000, 10))
                val before = repository.now()
                val answer = exchange.holdAnswer()
                val amended = async { repository.amend(A, price, Lots(lots)) }
                runCurrent()

                val fill = fill(1, price, filled)
                exchange.tell(remote(A, OrderState.Partial, price, lots, fill))
                runCurrent()
                answer.completeExceptionally(LinkDown())

                assertEquals(Unknown, amended.await())
                assertEquals(before, repository.now())
                database.close()
            }
        }

    @Test
    fun `a fill from before an amend with a lost reply is stored in its turn`() =
        runTest(dispatcher) {
            val repository = start()
            // 10 lots at 1,000 cost 1,001,500.
            repository.place(orderId("own"), buy(1_000, 10))
            val own = remote(orderId("own"), OrderState.Filled, 1_000, 10, fill(1, 1_000, 10))
            exchange.tell(own)
            repository.now()
            repository.place(A, buy(1_100, 10))
            repository.place(B, sell(1_100, 10))

            // Both fill, first the buy. The amend is on its way before the app hears of that.
            val answer = exchange.holdAnswer()
            val amended = async { repository.amend(A, 1_105, Lots(10)) }
            runCurrent()
            val fill = fill(1, 1_100, 10)
            exchange.tell(remote(A, OrderState.Filled, 1_100, 10, fill))
            exchange.tell(remote(B, OrderState.Filled, 1_100, 10, fill).copy(side = Side.Sell))
            answer.completeExceptionally(LinkDown())
            assertEquals(Unknown, amended.await())

            // The buy costs 1,101,650, so 20 lots have a basis of 2,103,150, and the sell removes
            // half of it. It brings in 1,100,000 - 2,750 = 1,097,250, and 1,051,575 less is 45,675.
            // With the sell first, the profit would be 1,097,250 - 1,001,500 = 95,750.
            val now = repository.now()
            assertEquals(Rupiah(45_675), now.account.realisedProfit)
            assertEquals(OrderState.Filled, now.order("a").order.state)
            // What the exchange did with the amend is still not known.
            assertEquals(NoConnection, repository.place(orderId("c"), buy(1_000, 1)))
        }

    @Test
    fun `an event from before an amend does not bring the old price and lots back`() =
        runTest(dispatcher) {
            val repository = start()
            repository.place(A, buy(1_000, 10))
            assertEquals(Accepted, repository.amend(A, 995, Lots(20)))

            exchange.tell(remote(A, OrderState.Open, 1_000, 10))

            val order = repository.now().order("a").order
            assertEquals(Price(995) to Lots(20), order.limitPrice to order.lots)
        }

    @Test
    fun `an old event takes neither a fill nor a final state back`() = runTest(dispatcher) {
        val repository = start()
        val first = fill(1, 1_000, 3)
        val open = remote(A, OrderState.Open, 1_000, 10)
        val partial = remote(A, OrderState.Partial, 1_000, 10, first)
        val cancelled = partial.copy(state = OrderState.Cancelled)
        repository.place(A, buy(1_000, 10))

        for ((event, state) in listOf(
            partial to OrderState.Partial,
            open to OrderState.Partial,
            cancelled to OrderState.Cancelled,
            partial to OrderState.Cancelled,
            open to OrderState.Cancelled,
        )) {
            exchange.tell(event)
            val order = repository.now().order("a").order
            assertEquals(state to Lots(3), order.state to order.filledLots)
        }
    }

    @Test
    fun `an event brings the fills of the events that nobody heard`() = runTest(dispatcher) {
        val repository = start()
        repository.place(A, buy(1_000, 10))
        repository.place(B, buy(1_000, 10))
        val fills = arrayOf(fill(1, 1_000, 3), fill(2, 995, 2), fill(3, 990, 1))

        exchange.tell(remote(A, OrderState.Partial, 1_000, 10, fills[0]))
        exchange.tell(remote(A, OrderState.Partial, 1_000, 10, *fills))
        exchange.tell(remote(B, OrderState.Cancelled, 1_000, 10, *fills))

        // 3 lots at 1,000, 2 at 995 and 1 at 990.
        val now = repository.now()
        for (id in listOf("a", "b")) {
            assertEquals(Lots(6), now.order(id).order.filledLots)
            assertEquals(Rupiah(598_000), now.order(id).order.filledValue)
        }
        assertEquals(OrderState.Cancelled, now.order("b").order.state)
        // Each costs 598,000 and the fee 897. The 4 open lots of the first one hold 400,600.
        assertEquals(Rupiah(98_802_206), now.account.cash)
        assertEquals(Rupiah(400_600), now.account.heldCash)
    }

    @Test
    fun `the fills of several orders keep the order in which they happened`() =
        runTest(dispatcher) {
            val repository = start()
            // 10 lots at 1,000 cost 1,001,500.
            repository.place(orderId("own"), buy(1_000, 10))
            val own = remote(orderId("own"), OrderState.Filled, 1_000, 10, fill(1, 1_000, 10))
            exchange.tell(own)
            repository.now()
            repository.place(A, buy(1_100, 10))
            repository.place(B, sell(1_100, 10))

            // Half of the buy fills, then the sell, then the other half. All three events wait for
            // the end of a request.
            val answer = exchange.holdAnswer()
            val placed = async { repository.place(orderId("c"), buy(1_000, 1)) }
            runCurrent()
            val halves = arrayOf(fill(1, 1_100, 5), fill(2, 1_100, 5))
            val sold = remote(B, OrderState.Filled, 1_100, 10, fill(1, 1_100, 10))
            exchange.tell(remote(A, OrderState.Partial, 1_100, 10, halves[0]))
            exchange.tell(sold.copy(side = Side.Sell))
            exchange.tell(remote(A, OrderState.Filled, 1_100, 10, *halves))
            runCurrent()
            answer.complete(SubmitResult.Accepted)
            placed.await()

            // The first half costs 550,825, so 15 lots have a basis of 1,552,325. The sell removes
            // 10 of them for 1,034,883 (.33) and brings in 1,097,250.
            assertEquals(Rupiah(62_367), repository.now().account.realisedProfit)
        }

    @Test
    fun `an event is stored at once, so nobody reads an order that does not fit its fills`() =
        runTest(dispatcher) {
            // On real threads, because in virtual time nobody can come between two writes.
            val database = openDatabase()
            val repository = start(database, threads = Dispatchers.Default)
            val ids = List(100) { orderId("$it") }
            for (id in ids) assertEquals(Accepted, repository.place(id, buy(1_000, 1)))
            for (id in ids) {
                exchange.tell(remote(id, OrderState.Filled, 1_000, 1, fill(1, 1_000, 1)))
            }

            // An order that is still open but has all of its fills makes toOrders throw.
            var stored = database.orders.read()
            while (stored.toOrders().any { it.state == OrderState.Open }) {
                stored = database.orders.read()
            }
            database.close()
        }

    @Test
    fun `the limits come from the reference and not from the last price`() = runTest(dispatcher) {
        // From the reference of 1,000 they are 850 and 1,250. From 1,100 they would be 935 and
        // 1,375, so 900 is only inside the right ones, and 1,300 only inside the wrong ones.
        val repository = start(lastPrice = 1_100)
        val problems = Problems(persistentListOf(OutsideLimits(Price(850), Price(1_250))))

        assertEquals(problems, repository.place(A, buy(1_300, 10)))
        assertEquals(Accepted, repository.place(A, buy(900, 10)))
        assertEquals(problems, repository.amend(A, 1_300, Lots(10)))
        assertEquals(Accepted, repository.amend(A, 895, Lots(10)))
    }

    @Test
    fun `a refused order is stored with its reason, and a refused amend changes nothing`() =
        runTest(dispatcher) {
            val repository = start()
            repository.place(A, buy(1_000, 10))
            val before = repository.now().order("a")

            for (reason in listOf("UnknownStock", "LotsOutOfRange", "OutsideLimits")) {
                val refusal = SubmitResult.Refused(RefusalReason.valueOf(reason))
                val expected = Refused(RejectReason.valueOf(reason))
                exchange.answer = { refusal }
                assertEquals(expected, repository.place(orderId(reason), buy(1_000, 10)))
                assertEquals(expected, repository.place(orderId(reason), buy(1_000, 10)))
                assertEquals(expected, repository.amend(A, 995, Lots(20)))

                val rejected = repository.now().order(reason)
                assertEquals(OrderState.Rejected, rejected.order.state)
                assertEquals(expected.reason, rejected.rejectReason)
            }

            assertEquals(before, repository.now().order("a"))
            assertEquals(Rupiah(1_001_500), repository.now().account.heldCash)
        }

    @Test
    fun `an amend or a cancel that comes too late changes nothing`() = runTest(dispatcher) {
        val repository = start()
        repository.place(A, buy(1_000, 10))
        val before = repository.now()

        for ((reason, answer) in listOf(
            RefusalReason.FilledLotsDiffer to FilledMeanwhile,
            RefusalReason.LotsAlreadyFilled to FilledMeanwhile,
            RefusalReason.OrderIsFinal to NotOpen,
            RefusalReason.UnknownOrder to NotOpen,
        )) {
            exchange.answer = { SubmitResult.Refused(reason) }
            assertEquals(answer, repository.amend(A, 995, Lots(20)))
        }
        for (reason in listOf(RefusalReason.OrderIsFinal, RefusalReason.UnknownOrder)) {
            exchange.answer = { SubmitResult.Refused(reason) }
            assertEquals(NotOpen, repository.cancel(A))
        }
        exchange.answer = { throw LinkDown() }
        assertEquals(Unknown, repository.cancel(A))

        assertEquals(before, repository.now())
        // A cancel cannot raise the hold, so its lost reply holds up nobody.
        exchange.answer = { SubmitResult.Accepted }
        assertEquals(Accepted, repository.place(B, buy(1_000, 10)))
    }

    @Test
    fun `an order that is on its way or final can be neither amended nor cancelled`() =
        runTest(dispatcher) {
            val repository = start()
            val reason = RejectReason.NeverReceived
            val rows = listOf(
                orderRow("sending", OrderState.Sending, lots = 10),
                orderRow("filled", OrderState.Filled, lots = 1),
                orderRow("cancelled", OrderState.Cancelled, lots = 10),
                orderRow("expired", OrderState.Expired, lots = 10),
                orderRow("rejected", OrderState.Rejected, lots = 10, reason = reason),
            )
            rows.forEach { database.orders.insert(it) }
            database.orders.insertFills(listOf(fillRow("filled", 1, lots = 1, price = 1_000)))

            for (row in rows) {
                assertEquals(NotOpen, repository.amend(row.clientOrderId, 1_000, Lots(20)))
                assertEquals(NotOpen, repository.cancel(row.clientOrderId))
            }
            assertEquals(emptyList<ClientOrderId>(), exchange.requests)

            // The same ids again get what is known of them.
            val answers = rows.map { repository.place(it.clientOrderId, buy(1_000, 1)) }
            assertEquals(listOf(Unknown, Accepted, Accepted, Accepted, Refused(reason)), answers)
            assertEquals(emptyList<ClientOrderId>(), exchange.requests)
        }

    @Test
    fun `an order on its way becomes what the next event says, also a rejected one`() =
        runTest(dispatcher) {
            val repository = start()
            exchange.answer = { throw LinkDown() }
            for (id in listOf(A, B)) {
                assertEquals(Unknown, repository.place(id, buy(1_000, 10)))
            }

            exchange.tell(remote(A, OrderState.Open, 1_000, 10))
            val reason = RefusalReason.OutsideLimits
            exchange.tell(remote(B, OrderState.Rejected, 1_000, 10).copy(reason = reason))

            val now = repository.now()
            assertEquals(OrderState.Open, now.order("a").order.state)
            assertEquals(RejectReason.OutsideLimits, now.order("b").rejectReason)
            assertEquals(Rupiah(1_001_500), now.account.heldCash)
        }

    @Test
    fun `the newest order comes first, also when the clock was set back`() = runTest(dispatcher) {
        val reason = RejectReason.NeverReceived
        val rejected = orderRow("b", OrderState.Rejected, lots = 1, reason = reason)
        database.orders.insert(orderRow("a", OrderState.Open, lots = 1))
        database.orders.insert(rejected.copy(createdAt = NOON - 1.hours))

        val repository = start()
        repository.place(orderId("c"), buy(1_000, 1))

        val expected =
            listOf("c" to (NOON to null), "b" to (NOON - 1.hours to reason), "a" to (NOON to null))
        val actual = repository.now().orders.map {
            it.order.clientOrderId.value to (it.createdAt to it.rejectReason)
        }
        assertEquals(expected, actual)
        // The session of the snapshot.
        assertEquals(7L, database.orders.read().orders.last().sessionId)
    }

    @Test
    fun `an unknown stock or order is a mistake of the caller`() = runTest(dispatcher) {
        val repository = start()
        val calls = listOf<suspend () -> Any>(
            { repository.place(A, buy(1_000, 1, code = OTHER_CODE)) },
            { repository.amend(A, 1_000, Lots(1)) },
            { repository.cancel(A) },
        )
        for ((i, call) in calls.withIndex()) {
            try {
                call()
            } catch (_: IllegalArgumentException) {
                continue
            }
            fail("Call $i accepted something that is not there")
        }
        // A mistake does not hold up the next one.
        assertEquals(Accepted, repository.place(A, buy(1_000, 1)))
    }

    @Test
    fun `the account is not computed where it is collected, which can be the main thread`() =
        runTest(dispatcher) {
            val computation = HeldDispatcher()
            val seen = record(start(computation = computation).ordersAndAccount)
            assertEquals(0, seen.updates.size)

            computation.release()
            runCurrent()
            assertEquals(Rupiah(100_000_000), seen.last.account.cash)
        }

    /** The app is visible, and the exchange has told the reference of [CODE], which is 1,000. */
    private suspend fun TestScope.start(
        database: LotwiseDatabase = this@OrderTimingTest.database,
        exchange: ScriptedExchange = this@OrderTimingTest.exchange,
        threads: CoroutineContext = dispatcher,
        computation: CoroutineDispatcher = dispatcher,
        lastPrice: Int = 1_000,
    ): OrderRepository {
        // As in the app, a request that throws does not end the others.
        val scope = backgroundScope + SupervisorJob(backgroundScope.coroutineContext.job) + threads
        val connection = ExchangeConnection(exchange, scope, clock, Random(1), setOf(CODE))
        val repository =
            DefaultOrderRepository(connection, exchange, database, clock, scope, computation)
        backgroundScope.launch { repository.applyOrderEvents() }
        runCurrent()
        val quote = Price(lastPrice).let { Quote(it, Price(1_000), it, it, it, Rupiah(0)) }
        val stock = StockSnapshot(quote, OrderBook(emptyList(), emptyList()), emptyList())
        exchange.events.send(Snapshot(1, sessionId = 7, mapOf(CODE to stock)))
        connection.updates.first()
        return repository
    }

    /** The orders and the account after everything that happens at once. */
    private suspend fun OrderRepository.now(): OrdersAndAccount {
        dispatcher.scheduler.runCurrent()
        return ordersAndAccount.first()
    }

    /** An exchange that does what the test says. It never looks at a request. */
    private class ScriptedExchange(clock: Clock) :
        ExchangeClient by SimExchangeClient(1, 1, clock, stocks = emptyList()) {
        val events = Channel<MarketEvent>(Channel.UNLIMITED)

        /** The order of each request that has arrived. */
        val requests = mutableListOf<ClientOrderId>()

        /** What it says to every request. */
        var answer: suspend () -> SubmitResult = { SubmitResult.Accepted }

        private var seq = 1L

        /** From now on every request waits for this answer. */
        fun holdAnswer(): CompletableDeferred<SubmitResult> =
            CompletableDeferred<SubmitResult>().also { answer = it::await }

        fun tell(order: RemoteOrder) {
            events.trySend(OrderChanged(++seq, order))
        }

        override suspend fun connect() = Unit

        override fun events(codes: Set<StockCode>): Flow<MarketEvent> = events.receiveAsFlow()

        override suspend fun submit(order: OrderRequest): SubmitResult =
            request(order.clientOrderId)

        override suspend fun amend(
            id: ClientOrderId,
            knownFilledLots: Lots,
            price: Price,
            lots: Lots,
        ): SubmitResult = request(id)

        override suspend fun cancel(id: ClientOrderId): SubmitResult = request(id)

        private suspend fun request(id: ClientOrderId): SubmitResult {
            requests += id
            return answer()
        }
    }

    /** Runs nothing until it is released. */
    private class HeldDispatcher : CoroutineDispatcher() {
        private val waiting = mutableListOf<Runnable>()

        private var isReleased = false

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (isReleased) block.run() else waiting += block
        }

        fun release() {
            isReleased = true
            waiting.forEach { it.run() }
        }
    }

    private companion object {
        val A = orderId("a")
        val B = orderId("b")

        fun remote(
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

        fun fill(fillNo: Int, price: Int, lots: Int) =
            RemoteFill(fillNo, Price(price), Lots(lots), NOON)
    }
}
