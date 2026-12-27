package dev.lotwise.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.OrderAnswer.Accepted
import dev.lotwise.core.data.OrderAnswer.FilledMeanwhile
import dev.lotwise.core.data.OrderAnswer.NoConnection
import dev.lotwise.core.data.OrderAnswer.NotOpen
import dev.lotwise.core.data.OrderAnswer.Problems
import dev.lotwise.core.data.OrderAnswer.Refused
import dev.lotwise.core.data.OrderAnswer.Unknown
import dev.lotwise.core.exchange.BookLevel
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderProblem.LotsOutOfRange
import dev.lotwise.core.model.OrderProblem.NotEnoughCash
import dev.lotwise.core.model.OrderProblem.NotEnoughLots
import dev.lotwise.core.model.OrderProblem.OffStep
import dev.lotwise.core.model.OrderProblem.OutsideLimits
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Position
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The repository on the real database and the real simulated exchange.
 *
 * The seed is one of few whose first live session starts like this: the reference is 1,000, so the
 * limits are 850 and 1,250. There are 191 lots to sell to at 995 and 500 lots to buy at 1,000. This
 * stays so as long as a test does not let the time go on.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OrderRepositoryTest {
    private val dispatcher = StandardTestDispatcher()
    private val database = openDatabase(queryContext = dispatcher)

    @After
    fun close() = database.close()

    @Test
    fun `of two orders at the same moment for 60 percent of the cash each, one is accepted`() =
        runTest(dispatcher) {
            val app = start()

            // 603 lots at 995 cost 59,998,500 and the fee 89,998 (89,997.75): 60,088,498.
            val answers = listOf("a", "b").map { async { app.place(it, buy(995, 603)) } }.awaitAll()

            // Two of them are 20,176,996 more than there is.
            val problem = NotEnoughCash(Rupiah(20_176_996), heldByOthers = Rupiah(60_088_498))
            assertEquals(setOf(Accepted, Problems(persistentListOf(problem))), answers.toSet())
            assertEquals(1, app.now().orders.size)
            assertEquals(1, listOf("a", "b").count { app.remote(it) != null })
            assertEquals(Rupiah(39_911_502), app.now().account.availableCash)
        }

    @Test
    fun `of two sells at the same moment for 60 percent of the lots each, one is accepted`() =
        runTest(dispatcher) {
            val app = start()
            app.place("buy", buy(1_000, 10))
            app.now()

            val answers = listOf("a", "b").map {
                async { app.place(it, sell(1_005, 6)) }
            }.awaitAll()

            val problem = NotEnoughLots(missing = Lots(2), heldByOthers = Lots(6))
            assertEquals(setOf(Accepted, Problems(persistentListOf(problem))), answers.toSet())
            assertEquals(Lots(4), app.now().account.availableLots(CODE))
        }

    @Test
    fun `the check and the insert are one transaction`() = runTest(dispatcher) {
        val app = start()

        // Two repositories do not wait for each other. Only the database is the same.
        val answers = listOf(app.repository, app.newRepository())
            .mapIndexed { i, it -> async { it.place(orderId("$i"), buy(995, 603)) } }
            .awaitAll()

        assertEquals(1, answers.count { it == Accepted })
        assertEquals(1, app.now().orders.size)
    }

    @Test
    fun `fill events turn held cash into a position, and a position into cash`() =
        runTest(dispatcher) {
            val app = start()

            // The example of SPEC.md §4.3: 10 lots at 1,000 cost 1,001,500.
            assertEquals(Accepted, app.place("buy", buy(1_000, 10)))
            val bought = app.now()
            assertEquals(OrderState.Filled, bought.order("buy").order.state)
            assertEquals(Rupiah(98_998_500), bought.account.availableCash)
            val position = Position(CODE, Lots(10), Rupiah(1_001_500), heldLots = Lots(0))
            assertEquals(listOf(position), bought.account.positions)

            // 10 lots at 995 bring in 995,000 minus the fee 2,488 (2,487.5) = 992,512.
            assertEquals(Accepted, app.place("sell", sell(995, 10)))
            val sold = app.now()
            assertEquals(Rupiah(99_991_012), sold.account.cash)
            assertEquals(Rupiah(-8_988), sold.account.realisedProfit)
            assertEquals(emptyList<Position>(), sold.account.positions)
            app.assertStoredAsAtExchange("buy", "sell")
        }

    @Test
    fun `an amend can use the cash that the order itself holds`() = runTest(dispatcher) {
        val app = start()
        // 99,798,500 and the fee 149,698 (149,697.75). One lot more would be too much.
        assertEquals(Accepted, app.place("a", buy(995, 1_003)))
        assertEquals(Rupiah(99_948_198), app.now().account.heldCash)

        // The example of SPEC.md §4.5: 998 lots at 1,000 cost 99,949,700.
        assertEquals(Accepted, app.amend("a", 1_000, 998))

        // The exchange fills 500 of them at once for 50,000,000 and the fee 75,000.
        val amended = app.now()
        assertEquals(OrderState.Partial, amended.order("a").order.state)
        assertEquals(Rupiah(49_925_000), amended.account.cash)
        assertEquals(Rupiah(49_874_700), amended.account.heldCash)
        app.assertStoredAsAtExchange("a")
    }

    @Test
    fun `an amend that is based on old fills is refused, and after the event it can succeed`() =
        runTest(dispatcher) {
            val app = start()

            // The case of NOTES.md. All three are on their way before the app hears of the fill of
            // 500 lots at 1,000. Without the fill, 1,174 lots at 850 cost 99,939,685.
            val placed = async { app.place("a", buy(1_000, 900)) }
            val amends = listOf(1_174, 1_000).map { async { app.amend("a", 850, it) } }
            assertEquals(Accepted, placed.await())
            assertEquals(listOf(FilledMeanwhile, FilledMeanwhile), amends.awaitAll())

            // Paid: 50,000,000 + 75,000. Held for 400 lots at 1,000: 40,000,000 + 60,000.
            val filled = app.now()
            assertEquals(Lots(500), filled.order("a").order.filledLots)
            assertEquals(Rupiah(49_925_000), filled.account.cash)
            assertEquals(Rupiah(40_060_000), filled.account.heldCash)

            // Now 674 more lots at 850 hold 57,290,000 and 85,935 of fees.
            val problem = NotEnoughCash(Rupiah(7_450_935), heldByOthers = Rupiah(0))
            assertEquals(Problems(persistentListOf(problem)), app.amend("a", 850, 1_174))
            // And 500 more hold 42,500,000 and 63,750.
            assertEquals(Accepted, app.amend("a", 850, 1_000))
            assertEquals(Rupiah(42_563_750), app.now().account.heldCash)
            app.assertStoredAsAtExchange("a")
        }

    @Test
    fun `a cancel frees what is left of the order and keeps its fills`() = runTest(dispatcher) {
        val app = start()
        app.place("a", buy(1_000, 900))

        assertEquals(Accepted, app.cancel("a"))

        val cancelled = app.now()
        assertEquals(OrderState.Cancelled, cancelled.order("a").order.state)
        assertEquals(Lots(500), cancelled.order("a").order.filledLots)
        assertEquals(Rupiah(49_925_000), cancelled.account.availableCash)
        app.assertStoredAsAtExchange("a")
        assertEquals(NotOpen, app.cancel("a"))
        assertEquals(NotOpen, app.amend("a", 1_000, 901))
    }

    @Test
    fun `the answer to a cancel alone frees nothing, because fills can be missing`() =
        runTest(dispatcher) {
            val app = start()
            app.stopEvents()
            app.place("a", buy(1_000, 900))

            assertEquals(Accepted, app.cancel("a"))

            // At the exchange, 500 lots are bought. The app holds the cash until it knows that:
            // 90,000,000 + 135,000.
            val now = app.now()
            assertEquals(OrderState.Open, now.order("a").order.state)
            assertEquals(Rupiah(90_135_000), now.account.heldCash)
        }

    @Test
    fun `an order is sent once, and its id gets the first answer again`() = runTest(dispatcher) {
        val app = start()
        val answers = List(2) { async { app.place("a", buy(995, 10)) } }.awaitAll()
        assertEquals(listOf(Accepted, Accepted), answers)
        assertEquals(Accepted, app.place("a", sell(1, 0)))
        assertEquals(1, app.now().orders.size)
        assertEquals(995 to 10, app.now().order("a").order.run { limitPrice.value to lots.value })

        // Two that never reached the exchange. They must not reach it now, because the app may have
        // told the user already that they never did.
        val reason = RejectReason.NeverReceived
        database.orders.insert(orderRow("never", OrderState.Rejected, lots = 1, reason = reason))
        database.orders.insert(orderRow("sending", OrderState.Sending, lots = 1))
        assertEquals(Refused(reason), app.place("never", buy(995, 1)))
        assertEquals(Unknown, app.place("sending", buy(995, 1)))
        for (id in listOf("never", "sending")) assertNull(app.remote(id))
    }

    @Test
    fun `an order whose reply got lost stays on its way until the exchange tells more`() =
        runTest(dispatcher) {
            val app = start()
            app.faults.loseNextReply()

            assertEquals(Unknown, app.place("a", buy(850, 10)))

            // It holds 850,000 and the fee 1,275.
            assertEquals(OrderState.Sending, app.now().order("a").order.state)
            assertEquals(Rupiah(851_275), app.now().account.heldCash)
            assertEquals(NotOpen, app.amend("a", 850, 11))
            assertEquals(NotOpen, app.cancel("a"))

            // The link is back after a second or so, and the next event is the end of the session.
            advanceTimeBy(10.minutes)
            assertEquals(OrderState.Expired, app.now().order("a").order.state)
            assertEquals(Rupiah(0), app.now().account.heldCash)
            app.assertStoredAsAtExchange("a")
        }

    @Test
    fun `an order that is sent while the link is down stays on its way and is never sent again`() =
        runTest(dispatcher) {
            val app = start()
            app.faults.dropLink(10.seconds)
            assertEquals(Unknown, app.place("a", buy(850, 10)))
            advanceTimeBy(1.minutes)

            assertEquals(Unknown, app.place("a", buy(850, 10)))
            assertEquals(OrderState.Sending, app.now().order("a").order.state)
            assertNull(app.remote("a"))
        }

    @Test
    fun `without a snapshot the limits are not known, and later the last one is enough`() =
        runTest(dispatcher) {
            val app = OrderApp(this, database, dispatcher, SEED, STOCKS)
            database.orders.insert(orderRow("old", OrderState.Open, lots = 1))
            assertEquals(NoConnection, app.place("a", buy(995, 10)))
            assertEquals(NoConnection, app.amend("old", 995, 10))
            assertEquals(listOf("old"), app.now().orders.map { it.order.clientOrderId.value })

            app.startEvents()
            app.stopEvents()
            // The connection closes, but the link to the exchange stays up.
            advanceTimeBy(1.minutes)
            assertEquals(Accepted, app.place("a", buy(850, 10)))
        }

    @Test
    fun `an order with problems gets all of them, and is neither stored nor sent`() =
        runTest(dispatcher) {
            val app = start()

            // 50,001 lots at 1,253 are worth 6,265,125,300, and the fee is 9,397,688 (.45).
            val problems = persistentListOf(
                LotsOutOfRange(Lots(1), Lots(50_000)),
                OffStep(Price(1_250), Price(1_255)),
                OutsideLimits(Price(850), Price(1_250)),
                NotEnoughCash(Rupiah(6_174_522_988), heldByOthers = Rupiah(0)),
            )
            assertEquals(Problems(problems), app.place("a", buy(1_253, 50_001)))
            assertEquals(emptyList<PlacedOrder>(), app.now().orders)
            assertNull(app.remote("a"))

            // The id is still free. An amend with problems changes nothing either.
            assertEquals(Accepted, app.place("a", buy(995, 10)))
            assertEquals(Problems(problems), app.amend("a", 1_253, 50_001))
            assertEquals(Lots(10), app.now().order("a").order.lots)
            app.assertStoredAsAtExchange("a")
        }

    /** The app is visible, and nothing has happened yet in the session of the class comment. */
    private suspend fun TestScope.start(): OrderApp {
        val app = OrderApp(this, database, dispatcher, SEED, STOCKS)
        app.startEvents()
        val snapshot = checkNotNull(app.connection.lastSnapshot) {
            "applyOrderEvents has not opened the connection"
        }
        val (quote, book) = snapshot.stocks.getValue(CODE)
        assertEquals(Price(1_000), quote.reference)
        assertEquals(BookLevel(Price(995), Lots(191)), book.bestBid)
        assertEquals(BookLevel(Price(1_000), Lots(500)), book.bestOffer)
        assertEquals(Rupiah(100_000_000), app.now().account.availableCash)
        return app
    }

    private suspend fun OrderApp.assertStoredAsAtExchange(vararg ids: String) {
        val stored = database.orders.read()
        for (id in ids) assertEquals(remote(id)?.known(), stored.known(id))
    }

    private companion object {
        const val SEED = 22_338L

        val STOCKS = listOf(testStock(CODE, price = 1_000, trades = 200))
    }
}
