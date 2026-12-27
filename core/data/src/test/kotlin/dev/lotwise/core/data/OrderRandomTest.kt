package dev.lotwise.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.OrderAnswer.Problems
import dev.lotwise.core.data.OrderAnswer.Refused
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
            for (seed in 1L..3L) {
                val database = openDatabase(queryContext = dispatcher)
                val app = OrderApp(this, database, dispatcher, seed, STOCKS)
                app.startEvents()
                val user = RandomUser(this, app, Random(seed), counts)
                repeat(250) { user.doSomething() }
                user.waitForTheEndOfTheSession()
                app.end()
                database.close()
            }

            // The rules say nothing about a case that never comes up.
            for (case in CASES) assertTrue("$case: $counts", counts.getOrDefault(case, 0) >= 5)
        }

    private class RandomUser(
        private val test: TestScope,
        private val app: OrderApp,
        private val random: Random,
        private val counts: MutableMap<String, Int>,
    ) {
        private var orders = 0

        /**
         * The orders with an event that nobody heard. The app knows too little of them until their
         * next event.
         */
        private val behind = mutableSetOf<String>()

        suspend fun doSomething() {
            // For a second or so on average, and now and then for minutes.
            val pause = if (random.nextInt(20) == 0) 60_000 else 3_000
            test.advanceTimeBy(random.nextInt(pause).milliseconds)
            check()

            if (random.nextInt(10) == 0) {
                if (app.hearsEvents) app.stopEvents() else app.startEvents()
            }
            // Some come at the same moment. All of them are drafted with what the user sees now.
            val now = app.now()
            val requests = List(random.nextInt(1, 4)) { randomRequest(now) }
            requests.map { test.async { it() } }.awaitAll()
            check()
        }

        /** Every order that is still open gets its last event here. */
        suspend fun waitForTheEndOfTheSession() {
            if (!app.hearsEvents) app.startEvents()
            check()
            test.advanceTimeBy(10.minutes)
            check()
            for ((order) in app.now().orders) {
                val isBehind = order.clientOrderId.value in behind
                assertTrue("$order", order.state.isFinal || isBehind)
                order.count("${order.state}")
                if (order.state.isFinal && order.filledLots in Lots(1)..<order.lots) {
                    order.count("${order.state} after a fill")
                }
            }
        }

        private suspend fun check() {
            // Throws when the account cannot have happened.
            val account = app.now().account
            // P1 of SPEC.md §4.4.
            val bases = account.positions.fold(Rupiah(0)) { sum, it -> sum + it.basis }
            assertEquals(Rupiah(100_000_000) + account.realisedProfit, account.cash + bases)

            val stored = app.database.orders.read()
            for (id in stored.orders.map { it.clientOrderId.value }) {
                val remote = checkNotNull(app.remote(id)).known()
                val known = stored.known(id)
                if (known == remote) {
                    behind -= id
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
        }

        private fun randomRequest(now: OrdersAndAccount): suspend () -> Unit {
            val open = now.orders.map { it.order }.filter { it.state.isAtExchange }
                .randomOrNull(random)
            return when {
                open == null || random.nextInt(2) == 0 -> newOrder(now)
                random.nextInt(3) > 0 -> amend(open, now)
                else -> ({ open.count("cancel", app.cancel(open.clientOrderId.value)) })
            }
        }

        private fun newOrder(now: OrdersAndAccount): suspend () -> Unit {
            val owned = now.account.positions.randomOrNull(random)
            val code = STOCKS.random(random).code
            val template = if (owned != null && random.nextBoolean()) {
                sell(randomPrice(owned.code), 1, owned.code)
            } else {
                buy(randomPrice(code), 1, code)
            }
            val draft = template.copy(lots = randomLots(template, now))
            val id = "${orders++}"
            return {
                val answer = app.place(id, draft)
                count(draft.side, "place", answer)
            }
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
            val book = checkNotNull(app.connection.lastSnapshot).stocks.getValue(code).book
            val levels = (book.bids + book.offers).map { it.price }
            return (levels.random(random).value) + if (random.nextInt(20) == 0) 1 else 0
        }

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
            testStock(StockCode("CHEAP"), price = 60, trades = 200),
            testStock(StockCode("MIDDL"), price = 1_000, trades = 300),
            testStock(StockCode("COSTL"), price = 4_980, trades = 400),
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
                "${OrderState.Expired} after a fill",
            ).map { "$side $it" }
        }
    }
}
