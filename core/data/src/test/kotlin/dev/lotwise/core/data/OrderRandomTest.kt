package dev.lotwise.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.OrderAnswer.Accepted
import dev.lotwise.core.data.OrderAnswer.ChangedMeanwhile
import dev.lotwise.core.data.OrderAnswer.FilledMeanwhile
import dev.lotwise.core.data.OrderAnswer.Problems
import dev.lotwise.core.data.OrderAnswer.Refused
import dev.lotwise.core.data.RejectReason.NeverReceived
import dev.lotwise.core.exchange.LinkState
import dev.lotwise.core.exchange.StockSnapshot
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.model.maxOrderLots
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Random requests on the real database and the real simulated exchange, while the market runs, the
 * link breaks, callers go away and the process ends.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OrderRandomTest {
    private val dispatcher = StandardTestDispatcher()

    @Test
    fun `whatever happens, the account is possible and the orders are as at the exchange`() =
        runTest(dispatcher) {
            val counts = sortedMapOf<String, Int>()
            // Many short runs, because every step reads the whole history of its run.
            for (seed in 1L..12L) {
                val database = openDatabase(queryContext = dispatcher)
                val user = RandomUser(this, database, dispatcher, Random(seed), counts)
                repeat(3) {
                    user.startTheApp()
                    repeat(25) { user.doSomething() }
                    // Otherwise the next process finds orders in every state.
                    if (it == 1) user.waitForTheEndOfTheSession()
                    user.endTheApp()
                }
                database.close()
            }

            // The rules say nothing about a case that never comes up.
            for (case in CASES) assertTrue("$case: $counts", counts.getOrDefault(case, 0) >= 3)
        }

    private class RandomUser(
        private val test: TestScope,
        private val database: LotwiseDatabase,
        private val dispatcher: TestDispatcher,
        private val random: Random,
        private val counts: MutableMap<String, Int>,
    ) {
        private lateinit var app: OrderApp

        private var orders = 0

        /** The number of the first order of this process. Its exchange knows none from before. */
        private var firstOrder = 0

        /** The orders that were final and as at the exchange. They are not looked at again. */
        private val settled = mutableSetOf<String>()

        /** All terms that the user has seen of each order. */
        private val seen = mutableMapOf<String, MutableSet<OrderTerms>>()

        /** The order of each amend that can be on its way now. */
        private val amending = mutableListOf<String>()

        suspend fun startTheApp() {
            app = OrderApp(test, database, dispatcher, random.nextLong(), STOCKS)
            firstOrder = orders
            comeBack()
        }

        /** In the middle of some requests. */
        suspend fun endTheApp() {
            val callers = randomRequests(app.now()).map { test.launch { it() } }
            letALittleHappen()
            app.end()
            callers.joinAll()
        }

        suspend fun doSomething() {
            // For a second or so on average, and now and then for minutes.
            val pause = if (random.nextInt(20) == 0) 60_000 else 3_000
            test.advanceTimeBy(random.nextInt(pause).milliseconds)
            when (random.nextInt(30)) {
                in 0..2 -> leave()
                in 3..5 -> app.faults.loseNextReply()
                in 6..8 -> app.exchange.loseNextAmend()
                9 -> dropLink()
                else -> if (!app.hearsEvents && random.nextInt(4) == 0) comeBack()
            }

            // Some come at the same moment. All of them are drafted with what the user sees now.
            val now = check()
            amending.clear()
            val requests = List(random.nextInt(1, 4)) { randomRequests(now) }.flatten()
            val callers = requests.map { test.launch { it() } }
            when (random.nextInt(8)) {
                0 -> {
                    letALittleHappen()
                    callers.random(random).cancel()
                }

                1 -> {
                    letALittleHappen()
                    dropLink()
                }
            }
            callers.joinAll()
            check()
        }

        /** Every order that is still open ends here. */
        suspend fun waitForTheEndOfTheSession() {
            if (!app.hearsEvents) comeBack()
            // At the far limits, so that some orders are certainly still open at the end.
            for ((code) in STOCKS) {
                val limits = limits(code)
                place(buy(limits.lower.value, lots = 1, code))
                place(sell(limits.upper.value, lots = 1, code))
            }
            test.advanceTimeBy(10.minutes)
            for ((order) in check().orders) assertTrue("$order", order.state.isFinal)
        }

        /** From now on nobody hears the events. Sometimes the session ends in the meantime. */
        private suspend fun leave() {
            app.stopEvents()
            if (random.nextInt(3) > 0) return
            test.advanceTimeBy(10.minutes)
            // The app still knows only the old limits, and mostly one of the two is outside now.
            for ((code) in STOCKS) {
                val (lower, upper) = limits(code).run { lower.value to upper.value }
                for (draft in listOf(
                    buy(lower, lots = 1, code),
                    buy(upper, lots = 1, code),
                    sell(lower, lots = 1, code),
                    sell(upper, lots = 1, code),
                )) {
                    val id = "${orders++}"
                    place(draft, id)
                    amendNew(id, draft, draft.copy(price = lower + upper - draft.price))
                }
            }
        }

        /** Sometimes two listen, and sometimes the link breaks before they know everything. */
        private suspend fun comeBack() {
            repeat(random.nextInt(1, 3)) { app.beginEvents() }
            if (random.nextInt(3) == 0) {
                letALittleHappen()
                dropLink()
            }
            // Until there was a connection.
            while (app.connection.lastSnapshot == null) test.advanceTimeBy(1.seconds)
        }

        private fun dropLink() = app.faults.dropLink(random.nextInt(2_000).milliseconds)

        /** Lets the others run, but not until they are done. */
        private suspend fun letALittleHappen() = repeat(random.nextInt(60)) { yield() }

        private suspend fun check(): OrdersAndAccount {
            // Throws when the account cannot have happened.
            val now = app.now()
            now.account.assertNothingIsLost()
            for ((order) in now.orders) {
                seen.getOrPut(order.clientOrderId.value) { mutableSetOf() } += order.terms
            }

            val stored = database.orders.read()
            // The profit depends on it.
            assertEquals(stored.fills.sortedBy { it.at }, stored.fills)
            // Without a link nobody can compare, and without the events the app is behind.
            if (!app.hearsEvents || app.exchange.link.value == LinkState.Down) return now
            for (id in stored.orders.map { it.clientOrderId.value } - settled) {
                val known = stored.known(id)
                val remote = app.remote(id)
                if (remote != null) assertEquals(remote.known(), known)
                if (known.state.isFinal) {
                    settled += id
                    now.order(id).count(isKnown = remote != null)
                } else {
                    // An exchange of an older process may have had it, but this one never will.
                    assertNotNull("$known", remote)
                }
            }
            return now
        }

        /** How an order ended, and whether the exchange of this process has it. */
        private fun PlacedOrder.count(isKnown: Boolean) {
            val end = "${rejectReason ?: order.state}"
            order.count(end)
            if (order.filledLots in Lots(1)..<order.lots) order.count("$end after a fill")
            if (!isKnown) order.count("$end without the exchange")
            // Only an order of this process can be compared with what the exchange has received.
            if (order.clientOrderId.value.toInt() >= firstOrder) {
                assertEquals("$this", isKnown, rejectReason != NeverReceived)
            }
        }

        private fun randomRequests(now: OrdersAndAccount): List<suspend () -> Unit> {
            // Partly filled ones are rare, so they come first.
            val open = now.orders.map { it.order }.filter { it.state.isAtExchange }
                .shuffled(random).maxByOrNull { it.state }
            return when {
                open == null || random.nextInt(2) == 0 -> newOrder(now)
                random.nextInt(3) > 0 -> listOf(amend(open, now))
                else -> listOf { open.count("cancel", app.cancel(open.clientOrderId.value)) }
            }
        }

        /** A new order, and sometimes an amend right behind it that knows nothing of its fills. */
        private fun newOrder(now: OrdersAndAccount): List<suspend () -> Unit> {
            val owned = now.account.positions.randomOrNull(random)
            val code = STOCKS.random(random).code
            val template = if (owned != null && random.nextBoolean()) {
                sell(randomPrice(owned.code), 1, owned.code)
            } else {
                buy(randomPrice(code), 1, code)
            }
            val draft = template.copy(lots = randomLots(template, now))
            val next = template.copy(price = randomPrice(draft.code))
                .let { it.copy(lots = randomLots(it, now)) }
            val id = "${orders++}"
            val isAmended = random.nextInt(3) == 0
            if (isAmended) amending += id
            return listOfNotNull(
                { place(draft, id) },
                suspend { amendNew(id, draft, next) }.takeIf { isAmended },
            )
        }

        private suspend fun amendNew(id: String, first: OrderDraft.New, next: OrderDraft.New) {
            try {
                val shown = OrderTerms(Price(first.price), first.lots)
                amend(id, next.side, shown, next.price, next.lots)
            } catch (_: IllegalArgumentException) {
                // Right for an order with problems, because it was never stored.
                assertNull(database.orders.find(orderId(id)))
            }
        }

        private suspend fun place(draft: OrderDraft.New, id: String = "${orders++}") {
            count(draft.side, "place", app.place(id, draft))
        }

        private fun amend(order: Order, now: OrdersAndAccount): suspend () -> Unit {
            val price = randomPrice(order.code)
            val lots = randomLots(OrderDraft.Amend(order, price, order.lots), now)
            val id = order.clientOrderId.value
            amending += id
            // Sometimes the user has not looked at the order again.
            val isOld = random.nextInt(3) == 0
            val shown = if (isOld) seen.getValue(id).random(random) else order.terms
            return { amend(id, order.side, shown, price, lots) }
        }

        private suspend fun amend(
            id: String,
            side: Side,
            shown: OrderTerms,
            price: Int,
            lots: Lots,
        ) {
            val answer = app.amend(id, shown, price, lots.value)
            count(side, "amend", answer)
            // Another amend can have changed the order again.
            if (amending.count { it == id } > 1) return
            val now = checkNotNull(database.orders.find(orderId(id)))
                .let { OrderTerms(it.limitPrice, it.lots) }
            when (answer) {
                is ChangedMeanwhile -> {
                    assertEquals(now, answer.now)
                    assertNotEquals(now, shown)
                }

                is Problems -> assertEquals(now, shown)

                Accepted, FilledMeanwhile, is Refused ->
                    assertEquals(app.exchange.termsBefore[orderId(id)], shown)

                else -> Unit
            }
        }

        /** Mostly all that the user can afford, because then a wrong hold shows at once. */
        private fun randomLots(draft: OrderDraft, now: OrdersAndAccount): Lots {
            val most = maxOrderLots(draft, now.account).value
            return when (random.nextInt(8)) {
                0 -> Lots(most + 1)
                in 1..4 -> Lots(maxOf(1, most))
                else -> Lots(random.nextInt(most + 1) + 1)
            }
        }

        /** Mostly a price of the last known book, so that some orders fill and others wait. */
        private fun randomPrice(code: StockCode): Int {
            val levels = stock(code).book.run { bids + offers }.map { it.price }
            // Now and then not on a step or outside the limits.
            if (random.nextInt(20) == 0) return limits(code).upper.value + 1
            return levels.random(random).value
        }

        private fun limits(code: StockCode) = DailyLimits(stock(code).quote.reference)

        private fun stock(code: StockCode): StockSnapshot =
            checkNotNull(app.connection.lastSnapshot).stocks.getValue(code)

        private fun Order.count(request: String, answer: OrderAnswer) = count(side, request, answer)

        private fun count(side: Side, request: String, answer: OrderAnswer) {
            val name = when (answer) {
                is Problems -> "Problems"
                is Refused -> "Refused"
                is ChangedMeanwhile -> "ChangedMeanwhile"
                else -> "$answer"
            }
            counts.merge("$side $request $name", 1, Int::plus)
        }

        private fun Order.count(case: String) {
            counts.merge("$side $case", 1, Int::plus)
        }
    }

    private companion object {
        val STOCKS = listOf(
            testStock(StockCode("CHEAP"), price = 60, trades = 30),
            testStock(StockCode("MIDDL"), price = 1_000, trades = 50),
            testStock(StockCode("COSTL"), price = 4_980, trades = 100),
        )

        val CASES = Side.entries.flatMap { side ->
            listOf(
                "place Accepted",
                "place Problems",
                "place Refused",
                "place Unknown",
                "place NoConnection",
                "amend Accepted",
                "amend Problems",
                "amend FilledMeanwhile",
                "amend ChangedMeanwhile",
                "amend NotOpen",
                "amend Refused",
                "amend Unknown",
                "amend NoConnection",
                "cancel Accepted",
                "cancel NotOpen",
                "cancel Unknown",
                "${OrderState.Filled}",
                "${OrderState.Cancelled} after a fill",
                "${OrderState.Expired}",
                "${OrderState.Expired} without the exchange",
                "$NeverReceived without the exchange",
            ).map { "$side $it" }
        }
    }
}
