package dev.lotwise.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.OrderAnswer.Problems
import dev.lotwise.core.data.OrderAnswer.Refused
import dev.lotwise.core.exchange.StockSnapshot
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.model.maxOrderLots
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Random requests on the real database and the real simulated exchange, while the market runs. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OrderRandomTest {
    private val dispatcher = StandardTestDispatcher()

    @Test
    fun `whatever the user does, the account is possible and the orders are as at the exchange`() =
        runTest(dispatcher) {
            val counts = sortedMapOf<String, Int>()
            // Many short runs, because every step reads the whole history of its run.
            for (seed in 1L..8L) {
                val database = openDatabase(queryContext = dispatcher)
                val app = OrderApp(this, database, dispatcher, seed, STOCKS)
                app.startEvents()
                val user = RandomUser(this, app, Random(seed), counts)
                repeat(60) { user.doSomething() }
                user.waitForTheEndOfTheSession()
                // Not from the start: an order that ends while nobody hears it keeps its cash, and
                // soon the user could not do anything any more.
                user.leavesTheApp = true
                repeat(20) { user.doSomething() }
                user.waitForTheEndOfTheSession()
                app.end()
                database.close()
            }

            // The rules say nothing about a case that never comes up.
            for (case in CASES) assertTrue("$case: $counts", counts.getOrDefault(case, 0) >= 3)
        }

    private class RandomUser(
        private val test: TestScope,
        private val app: OrderApp,
        private val random: Random,
        private val counts: MutableMap<String, Int>,
    ) {
        /** Whether the events are off now and then. */
        var leavesTheApp = false

        private var orders = 0

        /**
         * The orders with an event that nobody heard. The app knows too little of them until their
         * next event.
         */
        private val behind = mutableSetOf<String>()

        /** The orders that were final and as at the exchange. Only a [fullCheck] looks at them. */
        private val settled = mutableSetOf<String>()

        suspend fun doSomething() {
            // For a second or so on average, and now and then for minutes.
            val pause = if (random.nextInt(20) == 0) 60_000 else 3_000
            test.advanceTimeBy(random.nextInt(pause).milliseconds)
            if (leavesTheApp && random.nextInt(10) == 0) {
                if (app.hearsEvents) app.stopEvents() else comeBack()
            }
            // Some come at the same moment. All of them are drafted with what the user sees now.
            val now = check()
            val requests = List(random.nextInt(1, 4)) { randomRequests(now) }.flatten()
            requests.map { test.async { it() } }.awaitAll()
            check()
        }

        /** Every order that is still open gets its last event here. */
        suspend fun waitForTheEndOfTheSession() {
            if (!app.hearsEvents) comeBack()
            // At the far limits, so that some orders are certainly still open at the end.
            for ((code) in STOCKS) {
                val limits = limits(code)
                place(buy(limits.lower.value, lots = 1, code))
                place(sell(limits.upper.value, lots = 1, code))
            }
            test.advanceTimeBy(10.minutes)
            fullCheck()
            for ((order) in app.now().orders) {
                val isBehind = order.clientOrderId.value in behind
                assertTrue("$order", order.state.isFinal || isBehind)
                order.count("${order.state}")
                if (order.state.isFinal && order.filledLots in Lots(1)..<order.lots) {
                    order.count("${order.state} after a fill")
                }
            }
        }

        private suspend fun comeBack() {
            // Finds the orders with an event that was missed until now.
            check()
            app.startEvents()
        }

        private suspend fun fullCheck() {
            settled.clear()
            check()
        }

        private suspend fun check(): OrdersAndAccount {
            // Throws when the account cannot have happened.
            val now = app.now()
            val account = now.account
            // P1 of SPEC.md §4.4.
            val bases = account.positions.fold(Rupiah(0)) { sum, it -> sum + it.basis }
            assertEquals(Rupiah(100_000_000) + account.realisedProfit, account.cash + bases)

            val stored = app.database.orders.read()
            // The profit depends on it. An event that nobody heard brings its fill later.
            if (!leavesTheApp) assertEquals(stored.fills.sortedBy { it.at }, stored.fills)
            for (id in stored.orders.map { it.clientOrderId.value } - settled) {
                val remote = checkNotNull(app.remote(id)).known()
                val known = stored.known(id)
                if (known == remote) {
                    behind -= id
                    if (known.state.isFinal) settled += id
                } else if (!app.hearsEvents || id in behind) {
                    behind += id
                    // Only fills and the end can be missing.
                    assertEquals(remote.price to remote.lots, known.price to known.lots)
                    assertEquals(remote.fills.take(known.fills.size), known.fills)
                    assertTrue("$known", !known.state.isFinal)
                } else {
                    assertEquals(remote, known)
                }
            }
            return now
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
            val nextLots = randomLots(next, now).value
            val id = "${orders++}"
            val isAmended = random.nextInt(3) == 0
            return listOfNotNull(
                { place(draft, id) },
                suspend {
                    try {
                        count(draft.side, "amend", app.amend(id, next.price, nextLots))
                    } catch (_: IllegalArgumentException) {
                        // Right for an order with problems, because it was never stored.
                        assertNull(app.remote(id))
                    }
                }.takeIf { isAmended },
            )
        }

        private suspend fun place(draft: OrderDraft.New, id: String = "${orders++}") {
            count(draft.side, "place", app.place(id, draft))
        }

        private fun amend(order: Order, now: OrdersAndAccount): suspend () -> Unit {
            val price = randomPrice(order.code)
            val lots = randomLots(OrderDraft.Amend(order, price, order.lots), now)
            return { order.count("amend", app.amend(order.clientOrderId.value, price, lots.value)) }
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
                "amend Accepted",
                "amend Problems",
                "amend FilledMeanwhile",
                "amend NotOpen",
                "cancel Accepted",
                "cancel NotOpen",
                "${OrderState.Filled}",
                "${OrderState.Cancelled} after a fill",
                "${OrderState.Expired}",
            ).map { "$side $it" }
        }
    }
}
