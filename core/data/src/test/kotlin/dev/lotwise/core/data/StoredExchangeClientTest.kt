package dev.lotwise.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.LinkState
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.STOCKS
import dev.lotwise.core.exchange.SimExchangeClient
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The simulated exchange, the connection, the repository and the database in virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class StoredExchangeClientTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = VirtualClock(dispatcher.scheduler)

    @Test
    fun `a new process starts from the prices and after the sessions of the last one`() =
        runTest(dispatcher) {
            val old = AppProcess(this, STOCKS.take(2))
            val (first, second) = STOCKS.map { it.code }
            old.repository.addToWatchlist(second)
            val quotes = record(old.repository.quotes)
            old.repository.saveLastPrices()
            val prices = checkNotNull(quotes.last.value).mapValues { (_, quote) -> quote.price }
            assertNotEquals(STOCKS.take(2).associate { it.code to it.startPrice }, prices)
            // The start-up session is 1, and the live one is 2.
            assertEquals(prices.rows(sessionId = 2), old.database.market.lastPrices().toSet())
            val order = orderRow("a", OrderState.Expired, lots = 1, code = first)
            old.database.orders.insert(order.copy(sessionId = 5))
            old.end()

            // The third stock is new, so it has no last price.
            val new = AppProcess(this, STOCKS.take(3))
            assertEquals(setOf(second), new.repository.watchlist.first())
            assertEquals(prices.rows(sessionId = 2), new.database.market.lastPrices().toSet())
            val expected = SimExchangeClient(SEED, 6, clock, prices, stocks = STOCKS.take(3))
            backgroundScope.launch { expected.run() }
            assertEquals(expected.snapshot(), new.exchange.snapshot())
            new.end()
        }

    @Test
    fun `the first process starts with session 1 and the start prices`() = runTest(dispatcher) {
        val app = AppProcess(this, STOCKS.take(2))
        val expected = SimExchangeClient(SEED, 1, clock, stocks = STOCKS.take(2))
        backgroundScope.launch { expected.run() }

        assertEquals(expected.snapshot(), app.exchange.snapshot())
        app.end()
    }

    @Test
    fun `one exchange runs for the whole process and saves the last prices of each session`() =
        runTest(dispatcher) {
            val app = AppProcess(this, STOCKS.take(3))
            val saver = backgroundScope.launch { app.repository.saveLastPricesAtSessionEnds() }
            advanceTimeBy(9.minutes)
            assertEquals(emptyList<LastPriceRow>(), app.database.market.lastPrices())
            advanceTimeBy(1.minutes + 30.seconds)

            // The last price of a session is the reference of the next one.
            val quotes = record(app.repository.quotes)
            val references = checkNotNull(quotes.last.value).mapValues { (_, it) -> it.reference }
            assertEquals(references.rows(sessionId = 2), app.database.market.lastPrices().toSet())
            assertNotEquals(references, quotes.last.value?.mapValues { (_, it) -> it.price })

            // The connection closes, but the exchange goes on.
            saver.cancel()
            quotes.job.cancel()
            advanceTimeBy(20.minutes)
            val later = record(app.repository.quotes)
            app.repository.saveLastPrices()
            val prices = checkNotNull(later.last.value).mapValues { (_, it) -> it.price }
            assertEquals(prices.rows(sessionId = 5), app.database.market.lastPrices().toSet())
            app.end()
        }

    @Test
    fun `the link is that of the exchange, and a drop makes the quotes stale`() =
        runTest(dispatcher) {
            val app = AppProcess(this, STOCKS.take(1))
            assertEquals(LinkState.Down, app.exchange.link.value)
            val quotes = record(app.repository.quotes)
            advanceTimeBy(1.minutes)
            assertEquals(LinkState.Connected, app.exchange.link.value)
            assertEquals(null, quotes.last.downSince)

            val drop = clock.now()
            app.faults.dropLink(1.hours)
            advanceTimeBy(1.seconds)
            assertEquals(LinkState.Down, app.exchange.link.value)
            assertEquals(drop, quotes.last.downSince)
            assertTrue(quotes.last.value?.size == 1)
            app.end()
        }

    /** What the app creates in a process. All of them have the same file. */
    private inner class AppProcess(test: TestScope, stocks: List<Stock>) {
        // As background work of the test. Otherwise a test that fails before the end would run the
        // exchange for ever.
        private val scope = test.backgroundScope + Job(test.backgroundScope.coroutineContext.job)
        val database = openDatabase("test.db", dispatcher)
        val faults = FaultControl(clock)
        val exchange = StoredExchangeClient(database.market, scope, SEED, clock, faults, stocks)
        private val codes = stocks.map { it.code }.toSet()
        val repository = DefaultMarketRepository(
            ExchangeConnection(exchange, scope, clock, Random(1), codes),
            exchange,
            database.market,
            clock,
            scope,
            stocks,
        )

        suspend fun end() {
            scope.coroutineContext.job.cancelAndJoin()
            database.close()
        }
    }

    private companion object {
        const val SEED = 3L

        suspend fun ExchangeClient.snapshot(): MarketEvent {
            connect()
            return events(STOCKS.take(2).map { it.code }.toSet()).first()
        }

        fun Map<StockCode, Price>.rows(sessionId: Long): Set<LastPriceRow> =
            map { (code, price) -> LastPriceRow(code, price, sessionId) }.toSet()
    }
}
