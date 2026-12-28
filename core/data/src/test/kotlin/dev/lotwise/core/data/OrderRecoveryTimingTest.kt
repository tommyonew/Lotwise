package dev.lotwise.core.data

import androidx.room3.withWriteTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.OrderAnswer.Accepted
import dev.lotwise.core.data.OrderAnswer.NoConnection
import dev.lotwise.core.data.OrderAnswer.Problems
import dev.lotwise.core.data.OrderAnswer.Unknown
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.RefusalReason
import dev.lotwise.core.exchange.RemoteFill
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.SubmitResult
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderProblem.NotEnoughCash
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import kotlin.time.Duration.Companion.seconds
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the repository asks after a new connection or an unclear amend, with an exchange whose answers
 * and events come from the test.
 *
 * Most tests look at the realised profit, because nothing else shows that a fill was stored after a
 * later one. There, 10 lots with a basis of 1,001,500 are owned, 10 more are bought at 1,100 for
 * 1,101,650, and 10 are sold at 1,100 for 1,097,250:
 *
 * - First the buy, then the sell: that removes half of 2,103,150, so the profit is 45,675.
 * - First the sell: that removes 1,001,500, so the profit is 95,750.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OrderRecoveryTimingTest {
    private val dispatcher = StandardTestDispatcher()
    private val database = openDatabase(queryContext = dispatcher)
    private val exchange = ScriptedExchange(VirtualClock(dispatcher.scheduler))

    @After
    fun close() = database.close()

    @Test
    fun `a fill between two answers comes before the later fill of another order`() =
        runTest(dispatcher) {
            // The app asks for the buy and then for the sell, and does that again until nothing is new.
            for (answersBefore in 0..4) {
                val database = openDatabase(queryContext = dispatcher)
                val exchange = ScriptedExchange(VirtualClock(dispatcher.scheduler))
                val repository = startWithBuyAndSell(exchange, database)
                var answers = 0
                exchange.state = { id ->
                    // After so many answers, first the buy fills and then the sell.
                    val hasFilled = answers++ >= answersBefore
                    val buy = if (hasFilled) FILLED_BUY else OPEN_BUY
                    val sell = if (hasFilled) FILLED_SELL else OPEN_SELL
                    if (id == A) buy else sell
                }

                exchange.tellSnapshot()
                repository.now()
                // Nothing new for the app, unless both have filled after its last question.
                exchange.tell(FILLED_BUY)
                exchange.tell(FILLED_SELL)

                val profit = repository.now().account.realisedProfit
                assertEquals("After $answersBefore answers", Rupiah(45_675), profit)
                database.close()
            }
        }

    @Test
    fun `nobody sees only a part of what the answers change`() = runTest(dispatcher) {
        // On real threads, because in virtual time nobody can come between two writes.
        val database = openDatabase()
        val repository =
            startOrders(exchange, database, dispatcher, threads = Dispatchers.Default)
        val ids = List(100) { orderId("$it") }
        for (id in ids) assertEquals(Accepted, repository.place(id, buy(1_000, 1)))
        val filled = ids.map { remote(it, OrderState.Filled, 1_000, 1, fill(1, 1_000, 1)) }
        exchange.has(*filled.toTypedArray())

        exchange.tellSnapshot()

        // An order that is still open but has all of its fills makes toOrders throw.
        do {
            val states = database.orders.read().toOrders().map { it.state }.distinct()
            assertEquals(1, states.size)
        } while (states.single() == OrderState.Open)
        database.close()
    }

    @Test
    fun `missing fills are stored in the order in which they happened`() = runTest(dispatcher) {
        // When one half of the buy comes after the sell, the first one costs 550,825. The sell
        // removes 10 of 15 lots with a basis of 1,552,325, which is 1,034,883 (.33).
        for ((seconds, profit) in listOf(
            Triple(1, 2, 3) to 62_367L,
            // As in one market step: the order that came in first has all of its fills first.
            Triple(1, 3, 2) to 45_675L,
        )) {
            val database = openDatabase(queryContext = dispatcher)
            val exchange = ScriptedExchange(VirtualClock(dispatcher.scheduler))
            val repository = startWithBuyAndSell(exchange, database)
            val (first, sold, second) = seconds
            exchange.has(
                buyOf10(OrderState.Filled, filled(1, 5, first), filled(2, 5, second)),
                sellOf10(OrderState.Filled, filled(1, 10, sold)),
            )

            exchange.tellSnapshot()

            val now = repository.now()
            assertEquals(Rupiah(profit), now.account.realisedProfit)
            now.account.assertNothingIsLost()
            database.close()
        }
    }

    @Test
    fun `when the link breaks in the middle, nothing is stored until the next connection`() =
        runTest(dispatcher) {
            val repository = startWithBuyAndSell()
            val before = repository.now()

            // The buy has filled without a connection, and then the sell with one. Its event is still
            // there when the link is not.
            exchange.state = { id -> if (id == A) FILLED_BUY else throw LinkDown() }
            exchange.tellSnapshot()
            exchange.tell(FILLED_SELL)
            assertEquals(before, repository.now())

            exchange.has(FILLED_BUY, FILLED_SELL)
            exchange.tellSnapshot()
            assertEquals(Rupiah(45_675), repository.now().account.realisedProfit)
        }

    @Test
    fun `an event that does not fit an unclear order makes the app ask at once`() =
        runTest(dispatcher) {
            val repository = startWithBuyAndSell(price = 1_095)
            database.whileFull { repository.amend(A, 1_100, Lots(10)) }

            exchange.has(FILLED_BUY, FILLED_SELL)
            exchange.tell(FILLED_BUY)
            exchange.tell(FILLED_SELL)

            val now = repository.now()
            assertEquals(Rupiah(45_675), now.account.realisedProfit)
            assertEquals(Price(1_100), now.order("a").order.limitPrice)
            assertEquals(Accepted, repository.place(C, buy(1_000, 1)))
        }

    @Test
    fun `when the app cannot ask at such an event, the later ones wait for the next connection`() =
        runTest(dispatcher) {
            val repository = startWithBuyAndSell(price = 1_095)
            exchange.answer = { throw LinkDown() }
            assertEquals(Unknown, repository.amend(A, 1_100, Lots(10)))
            val before = repository.now()

            exchange.tell(FILLED_BUY)
            exchange.tell(FILLED_SELL)
            assertEquals(before, repository.now())

            exchange.has(FILLED_BUY, FILLED_SELL)
            exchange.tellSnapshot()
            assertEquals(Rupiah(45_675), repository.now().account.realisedProfit)
        }

    @Test
    fun `an event from before the answers changes nothing, also after an amend`() =
        runTest(dispatcher) {
            val repository = start()
            repository.place(A, buy(1_000, 10))
            exchange.answer = { throw LinkDown() }
            assertEquals(Unknown, repository.amend(A, 995, Lots(20)))
            val fills = arrayOf(fill(1, 995, 5), fill(2, 995, 5))
            exchange.has(remote(A, OrderState.Partial, 995, 20, *fills))

            exchange.tellSnapshot()
            val recovered = repository.now()
            val order = recovered.order("a").order
            assertEquals(Price(995) to Lots(20), order.limitPrice to order.lots)
            assertEquals(OrderState.Partial to Lots(10), order.state to order.filledLots)

            exchange.tell(remote(A, OrderState.Open, 1_000, 10))
            exchange.tell(remote(A, OrderState.Open, 995, 20))
            exchange.tell(remote(A, OrderState.Partial, 995, 20, fills[0]))
            assertEquals(recovered, repository.now())
        }

    @Test
    fun `an order that the exchange has refused is rejected, whatever lots it has there`() =
        runTest(dispatcher) {
            val repository = start()
            exchange.answer = { throw LinkDown() }
            assertEquals(Unknown, repository.place(A, buy(1_000, 10)))

            val reason = RefusalReason.LotsOutOfRange
            exchange.has(remote(A, OrderState.Rejected, 1_000, 0).copy(reason = reason))
            exchange.tellSnapshot()

            val now = repository.now()
            assertEquals(OrderState.Rejected, now.order("a").order.state)
            assertEquals(RejectReason.LotsOutOfRange, now.order("a").rejectReason)
            assertEquals(Rupiah(0), now.account.heldCash)
        }

    @Test
    fun `an unclear amend of an order that has ended before it holds up nothing for long`() =
        runTest(dispatcher) {
            val repository = startWithBuyAndSell()
            exchange.answer = { throw LinkDown() }
            assertEquals(Unknown, repository.amend(A, 1_105, Lots(10)))
            exchange.answer = { SubmitResult.Accepted }
            exchange.tell(FILLED_BUY)
            assertEquals(OrderState.Filled, repository.now().order("a").order.state)
            assertEquals(NoConnection, repository.place(C, buy(1_000, 1)))

            exchange.has(FILLED_BUY, OPEN_SELL)

            assertEquals(Accepted, repository.place(C, buy(1_000, 1)))
            assertEquals(OrderState.Filled, repository.now().order("a").order.state)
        }

    @Test
    fun `a request that needs the result of an amend asks for it`() = runTest(dispatcher) {
        // 20 lots at 995 cost 1,992,985, and 1 lot at 1,000 costs 100,150. The amend back to 10 lots
        // at 1,000 holds 1,001,500.
        for ((held, request) in listOf<Pair<Long, suspend (OrderRepository) -> OrderAnswer>>(
            2_093_135L to { it.place(C, buy(1_000, 1)) },
            1_001_500L to { it.amend(A, terms(995, 20), 1_000, Lots(10)) },
        )) {
            val database = openDatabase(queryContext = dispatcher)
            val exchange = ScriptedExchange(VirtualClock(dispatcher.scheduler))
            val repository = startOrders(exchange, database, dispatcher)
            repository.place(A, buy(1_000, 10))
            // The link stays up, so no new connection will tell the result.
            database.whileFull { repository.amend(A, 995, Lots(20)) }
            exchange.has(remote(A, OrderState.Open, 995, 20))

            assertEquals(Accepted, request(repository))
            assertEquals(Rupiah(held), repository.now().account.heldCash)
            database.close()
        }
    }

    @Test
    fun `answers that cannot be stored leave the amend unclear`() = runTest(dispatcher) {
        val repository = start()
        repository.place(A, buy(995, 10))
        database.whileFull {
            assertCannotStore { repository.amend(A, 995, Lots(900)) }
            exchange.has(remote(A, OrderState.Open, 995, 900))
            // The first try asks and cannot store the answer. Only 10 lots are stored, so without a
            // new question the second try would find enough cash.
            assertCannotStore { repository.place(B, buy(995, 900)) }
            repository.place(B, buy(995, 900))
        }

        // 900 lots at 995 cost 89,550,000 and the fee 134,325, which is 89,684,325. The first order
        // holds that, so 10,315,675 are left, and the second one needs 79,368,650 more.
        val problem = NotEnoughCash(Rupiah(79_368_650), heldByOthers = Rupiah(89_684_325))
        val answer = repository.place(B, buy(995, 900))
        assertEquals(Problems(persistentListOf(problem)), answer)
        // The new order and its amend. The second order never got there.
        assertEquals(listOf(A, A), exchange.requests)
    }

    @Test
    fun `a listener that goes away before the last answer stores nothing, and the next one asks`() =
        runTest(dispatcher) {
            val repository = startWithBuyAndSell(price = 1_095)
            database.whileFull { repository.amend(A, 1_100, Lots(10)) }
            val before = repository.now()

            exchange.state = { id -> if (id == A) FILLED_BUY else awaitCancellation() }
            val listener = backgroundScope.launch { repository.applyOrderEvents() }
            runCurrent()
            listener.cancel()
            assertEquals(before, repository.now())

            // What the exchange did with the amend is still not known.
            exchange.state = { throw LinkDown() }
            assertEquals(NoConnection, repository.place(C, buy(1_000, 1)))

            exchange.has(FILLED_BUY, FILLED_SELL)
            backgroundScope.launch { repository.applyOrderEvents() }
            assertEquals(Rupiah(45_675), repository.now().account.realisedProfit)
            assertEquals(Accepted, repository.place(C, buy(1_000, 1)))
        }

    @Test
    fun `a request waits until all answers are there and stored`() = runTest(dispatcher) {
        val amended = remote(A, OrderState.Open, 995, 20)
        // The app asks after a new connection, and at an event that does not fit an unclear order.
        for (makeItAsk in listOf<(ScriptedExchange) -> Unit>(
            { it.tellSnapshot() },
            { it.tell(amended) },
        )) {
            val database = openDatabase(queryContext = dispatcher)
            val exchange = ScriptedExchange(VirtualClock(dispatcher.scheduler))
            val repository = startOrders(exchange, database, dispatcher)
            repository.place(A, buy(1_000, 10))
            database.whileFull { repository.amend(A, 995, Lots(20)) }
            // Only the first answer takes long.
            val isAnswered = CompletableDeferred<Unit>()
            var answers = 0
            exchange.state = {
                if (answers++ == 0) isAnswered.await()
                amended
            }
            makeItAsk(exchange)
            runCurrent()
            // No transaction waits for the exchange, so everybody else can write.
            val written = async { database.withWriteTransaction { } }
            runCurrent()
            assertTrue(written.isCompleted)

            // Otherwise the answers from before this amend would bring the old price and lots back.
            val next = async { repository.amend(A, terms(995, 20), 990, Lots(30)) }
            runCurrent()
            isAnswered.complete(Unit)

            assertEquals(Accepted, next.await())
            val order = repository.now().order("a").order
            assertEquals(Price(990) to Lots(30), order.limitPrice to order.lots)
            database.close()
        }
    }

    private suspend fun TestScope.start() = startOrders(exchange, database, dispatcher)

    /**
     * There are 10 lots that cost 1,001,500. The buy [A] at this [price] and the sell [B] at 1,100 are
     * open, both for 10 lots.
     */
    private suspend fun TestScope.startWithBuyAndSell(
        exchange: ScriptedExchange = this@OrderRecoveryTimingTest.exchange,
        database: LotwiseDatabase = this@OrderRecoveryTimingTest.database,
        price: Int = 1_100,
    ): OrderRepository {
        val repository = startOrders(exchange, database, dispatcher)
        val own = orderId("own")
        repository.place(own, buy(1_000, 10))
        exchange.tell(remote(own, OrderState.Filled, 1_000, 10, fill(1, 1_000, 10)))
        repository.now()
        assertEquals(Accepted, repository.place(A, buy(price, 10)))
        assertEquals(Accepted, repository.place(B, sell(1_100, 10)))
        return repository
    }

    /** The orders and the account after everything that happens at once. */
    private suspend fun OrderRepository.now(): OrdersAndAccount {
        dispatcher.scheduler.runCurrent()
        return ordersAndAccount.first()
    }

    private companion object {
        fun filled(fillNo: Int, lots: Int, second: Int): RemoteFill =
            fill(fillNo, 1_100, lots, NOON + second.seconds)

        fun buyOf10(state: OrderState, vararg fills: RemoteFill): RemoteOrder =
            remote(A, state, 1_100, 10, *fills)

        fun sellOf10(state: OrderState, vararg fills: RemoteFill): RemoteOrder =
            remote(B, state, 1_100, 10, *fills).copy(side = Side.Sell)

        val OPEN_BUY = buyOf10(OrderState.Open)
        val OPEN_SELL = sellOf10(OrderState.Open)

        // First the buy, then the sell.
        val FILLED_BUY = buyOf10(OrderState.Filled, filled(1, 10, second = 1))
        val FILLED_SELL = sellOf10(OrderState.Filled, filled(1, 10, second = 2))
    }
}
