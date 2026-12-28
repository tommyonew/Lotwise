package dev.lotwise.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.OrderAnswer.Accepted
import dev.lotwise.core.data.OrderAnswer.ChangedMeanwhile
import dev.lotwise.core.data.OrderAnswer.NoConnection
import dev.lotwise.core.data.OrderAnswer.Refused
import dev.lotwise.core.data.OrderAnswer.Unknown
import dev.lotwise.core.data.RejectReason.NeverReceived
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Position
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the app learns about its orders after a drop of the link or a new start, on the real database
 * and the real simulated exchange.
 *
 * With this seed, the first live session starts with a reference of 1,000 and 500 lots to buy at
 * 1,000. The price moves by at most one step of 5 in each 250 ms. So an order at 850 cannot fill in
 * the 2 seconds after which the link is back: the first try to connect comes after 1.2 at most.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OrderRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    private val database = openDatabase(queryContext = dispatcher)

    @After
    fun close() = database.close()

    @Test
    fun `an order whose reply got lost becomes what the exchange made of it`() =
        runTest(dispatcher) {
            val app = start()
            app.faults.loseNextReply()
            // The exchange fills it at once, but the app hears nothing of that.
            assertEquals(Unknown, app.place("a", buy(1_000, 10)))
            assertEquals(OrderState.Sending, app.now().order("a").order.state)

            advanceTimeBy(2.seconds)

            // The example of SPEC.md §4.3: 10 lots at 1,000 cost 1,001,500.
            val now = app.now()
            assertEquals(OrderState.Filled, now.order("a").order.state)
            assertEquals(Rupiah(98_998_500), now.account.availableCash)
            now.account.assertNothingIsLost()
            app.assertStoredAsAtExchange("a")
            assertEquals(Accepted, app.place("a", buy(1_000, 10)))
        }

    @Test
    fun `an order that never reached the exchange is rejected and never sent again`() =
        runTest(dispatcher) {
            val app = start()
            app.faults.dropLink(1.seconds)
            assertEquals(Unknown, app.place("a", buy(850, 10)))
            // It holds 850,000 and the fee 1,275.
            assertEquals(Rupiah(851_275), app.now().account.heldCash)

            advanceTimeBy(1.minutes)

            val now = app.now()
            assertEquals(OrderState.Rejected, now.order("a").order.state)
            assertEquals(NeverReceived, now.order("a").rejectReason)
            assertEquals(Rupiah(100_000_000), now.account.availableCash)
            assertEquals(Refused(NeverReceived), app.place("a", buy(850, 10)))
            assertNull(app.remote("a"))
        }

    @Test
    fun `a fill from while the link was down is there after the next connection`() =
        runTest(dispatcher) {
            val app = start()
            app.place("a", buy(1_000, 501))
            // The exchange has only 500 lots for it at first, and the app knows that.
            assertEquals(Lots(500), app.now().order("a").order.filledLots)

            app.faults.dropLink(1.minutes)
            advanceTimeBy(1.minutes)
            assertEquals(OrderState.Partial, app.now().order("a").order.state)
            advanceTimeBy(1.minutes)

            // The offers come back down one step at a time, so the last lot costs 1,000 as well:
            // 50,100,000 and the fee 75,150.
            val now = app.now()
            assertEquals(OrderState.Filled, now.order("a").order.state)
            assertEquals(Rupiah(49_824_850), now.account.cash)
            now.account.assertNothingIsLost()
            app.assertStoredAsAtExchange("a")
            val last = database.orders.read().fills.last()
            assertTrue("$last", last.at > NOON && last.at < NOON + 1.minutes)
        }

    @Test
    fun `missed fills with one reading of the clock are stored in the order they happened`() {
        // This one runs everything at once, without a queue. So a request can have the time of a market
        // step and still come before it.
        val dispatcher = UnconfinedTestDispatcher()
        runTest(dispatcher) {
            val database = openDatabase(queryContext = dispatcher)
            // With this seed, the best offer is 1,000 at first. Just before step 1,098 it is 1,100, and
            // that step makes 1,100 the best bid.
            val app = OrderApp(this, database, dispatcher, seed = 1_304, stocks(1_000))
            app.startEvents()
            app.place("own", buy(1_000, 10))
            advanceTimeBy(250.milliseconds * 1_098)
            assertEquals(Accepted, app.place("sell", sell(1_100, 10)))
            app.faults.loseNextReply()
            // It fills at once, and then the step fills the sell while the link is down.
            assertEquals(Unknown, app.place("buy", buy(1_100, 10)))

            advanceTimeBy(2.seconds)

            // The buy costs 1,101,650, so 20 lots have a basis of 2,103,150. The sell brings 1,097,250
            // and removes half of that basis, 1,051,575. If it came first, it would remove only the
            // 1,001,500 of the first 10 lots, and the profit would be 95,750.
            val account = app.now().account
            assertEquals(Rupiah(45_675), account.realisedProfit)
            val position = Position(CODE, Lots(10), Rupiah(1_051_575), heldLots = Lots(0))
            assertEquals(listOf(position), account.positions)
            app.assertStoredAsAtExchange("own", "sell", "buy")
            val time = NOON + 250.milliseconds * 1_098
            val fills = database.orders.read().fills.drop(1)
            assertEquals(listOf(orderId("buy"), orderId("sell")), fills.map { it.clientOrderId })
            assertEquals(listOf(time, time + 1.milliseconds), fills.map { it.at })
            database.close()
        }
    }

    @Test
    fun `a new process ends the orders of the old one and keeps their fills`() =
        runTest(dispatcher) {
            val old = start()
            old.place("own", buy(1_000, 10))
            old.now()
            old.place("open", sell(1_250, 4))
            // The 490 lots that are left, and 10 that nobody offers.
            old.place("partial", buy(1_000, 500))
            old.now()
            old.faults.loseNextReply()
            old.place("sending", buy(850, 10))
            val before = old.now()
            assertEquals(
                listOf(OrderState.Sending, OrderState.Partial, OrderState.Open, OrderState.Filled),
                before.orders.map { it.order.state },
            )
            old.end()

            val app = OrderApp(this, database, dispatcher, SEED, stocks(1_000))
            assertEquals(before, app.now())
            app.startEvents()

            val now = app.now()
            assertEquals(
                listOf(
                    OrderState.Rejected to NeverReceived,
                    OrderState.Expired to null,
                    OrderState.Expired to null,
                    OrderState.Filled to null,
                ),
                now.orders.map { it.order.state to it.rejectReason },
            )
            // 1,001,500 for the first 10 lots, and 49,000,000 + 73,500 for the 490.
            val position = Position(CODE, Lots(500), Rupiah(50_075_000), heldLots = Lots(0))
            assertEquals(listOf(position), now.account.positions)
            assertEquals(Rupiah(49_925_000), now.account.availableCash)
            now.account.assertNothingIsLost()

            assertEquals(Accepted, app.place("new", sell(1_005, 500)))
            for (id in listOf("open", "partial", "sending")) assertNull(app.remote(id))
        }

    @Test
    fun `an amend with a lost reply counts if the exchange got it, and otherwise not`() =
        runTest(dispatcher) {
            val app = start()
            app.place("got", buy(850, 10))
            app.place("lost", buy(850, 10))

            // 20 lots at 855 hold 1,710,000 and the fee 2,565. The other 10 at 850 hold 851,275.
            app.exchange.loseNextAmend()
            assertEquals(Unknown, app.amend("got", 855, 20))
            assertEquals(NoConnection, app.place("new", buy(850, 1)))
            advanceTimeBy(2.seconds)
            assertEquals(Rupiah(2_563_840), app.now().account.heldCash)
            app.assertStoredAsAtExchange("got", "lost")

            app.faults.dropLink(0.seconds)
            assertEquals(Unknown, app.amend("lost", 855, 20))
            assertEquals(NoConnection, app.place("new", buy(850, 1)))
            advanceTimeBy(2.seconds)
            assertEquals(Rupiah(2_563_840), app.now().account.heldCash)
            app.assertStoredAsAtExchange("got", "lost")

            assertEquals(Accepted, app.place("new", buy(850, 1)))
        }

    /**
     * The example of NOTES.md. The fee is 0.15%: 5 lots hold 500,750 at 1,000, and 505,757.5 rounded
     * up at 1,010. The 10 lots of the old ticket would hold 1,011,515.
     */
    @Test
    fun `an amend based on the lots before a lost one is not sent, and with the new ones it is`() =
        runTest(dispatcher) {
            val app = start(price = 1_100)
            app.place("a", buy(1_000, 10))
            app.loseAmend("a", 1_000, 5)

            assertEquals(
                ChangedMeanwhile(terms(1_000, 5)),
                app.amend("a", terms(1_000, 10), 1_010, 10),
            )
            assertEquals(Rupiah(500_750), app.now().account.heldCash)
            app.assertStoredAsAtExchange("a")

            assertEquals(Accepted, app.amend("a", terms(1_000, 5), 1_010, 5))
            assertEquals(Rupiah(505_758), app.now().account.heldCash)
            app.assertStoredAsAtExchange("a")
        }

    @Test
    fun `an amend of a sell that is based on an old price is not sent either`() =
        runTest(dispatcher) {
            val app = start()
            app.place("own", buy(1_000, 10))
            app.now()
            app.place("a", sell(1_200, 4))
            app.loseAmend("a", 1_210, 4)

            assertEquals(
                ChangedMeanwhile(terms(1_210, 4)),
                app.amend("a", terms(1_200, 4), 1_200, 6),
            )
            assertEquals(Lots(6), app.now().account.availableLots(CODE))
            app.assertStoredAsAtExchange("own", "a")

            assertEquals(Accepted, app.amend("a", terms(1_210, 4), 1_210, 6))
            assertEquals(Lots(4), app.now().account.availableLots(CODE))
            app.assertStoredAsAtExchange("own", "a")
        }

    @Test
    fun `an amend that could not be stored counts as soon as somebody wants to place an order`() =
        runTest(dispatcher) {
            val app = start()
            app.place("a", buy(850, 10))
            app.now()
            // Nobody hears the event of the amend, and the link does not break.
            app.stopEvents()
            database.whileFull { app.amend("a", 855, 20) }
            assertEquals(Rupiah(851_275), app.now().account.heldCash)

            assertEquals(Accepted, app.place("new", buy(850, 10)))

            // 1,712,565 for the amended order and 851,275 for the new one.
            assertEquals(Rupiah(2_563_840), app.now().account.heldCash)
            app.assertStoredAsAtExchange("a", "new")
        }

    @Test
    fun `what happened while nobody listened is stored as soon as somebody does`() =
        runTest(dispatcher) {
            val app = start()
            app.stopEvents()
            app.place("a", buy(1_000, 10))
            assertEquals(OrderState.Open, app.now().order("a").order.state)

            // The connection is still open, so there is no new one.
            app.startEvents()

            assertEquals(OrderState.Filled, app.now().order("a").order.state)
            app.assertStoredAsAtExchange("a")
        }

    /**
     * The app is visible, and nothing has happened yet in the session of the class comment. When its
     * [price] starts at 1,100 instead, no order at 1,010 can fill in those 2 seconds.
     */
    private fun TestScope.start(price: Int = 1_000): OrderApp {
        val app = OrderApp(this, database, dispatcher, SEED, stocks(price))
        app.startEvents()
        return app
    }

    /**
     * The exchange accepts this amend, but its answer gets lost. The link is back now, but nobody has
     * asked yet what became of it.
     */
    private suspend fun OrderApp.loseAmend(id: String, price: Int, lots: Int) {
        now()
        exchange.loseNextAmend()
        assertEquals(Unknown, amend(id, price, lots))
        stopEvents()
        dispatcher.scheduler.advanceTimeBy(2.seconds)
    }

    private companion object {
        const val SEED = 22_338L

        fun stocks(price: Int) = listOf(testStock(CODE, price, trades = 200))
    }
}
