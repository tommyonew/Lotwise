package dev.lotwise.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class MarketDaoTest {
    private val dispatcher = StandardTestDispatcher()
    private val database = openDatabase(queryContext = dispatcher)
    private val dao = database.market

    @After
    fun close() = database.close()

    @Test
    fun `the watchlist has the stocks in the order in which they were added`() =
        runTest(dispatcher) {
            dao.observeWatchlist().test {
                assertEquals(emptyList<StockCode>(), awaitItem())

                dao.addToWatchlist(WatchlistRow(OTHER_CODE, NOON))
                assertEquals(listOf(OTHER_CODE), awaitItem())

                dao.addToWatchlist(WatchlistRow(CODE, NOON + 1.hours))
                assertEquals(listOf(OTHER_CODE, CODE), awaitItem())

                // A stock that is there already keeps its place.
                dao.addToWatchlist(WatchlistRow(OTHER_CODE, NOON + 2.hours))
                runCurrent()
                expectNoEvents()

                dao.removeFromWatchlist(OTHER_CODE)
                assertEquals(listOf(CODE), awaitItem())
            }
        }

    @Test
    fun `a newer last price replaces the older one of the same stock`() = runTest(dispatcher) {
        val other = LastPriceRow(OTHER_CODE, Price(500), sessionId = 1)
        val newer = LastPriceRow(CODE, Price(1_010), sessionId = 2)
        dao.saveLastPrices(listOf(LastPriceRow(CODE, Price(1_000), sessionId = 1), other))
        dao.saveLastPrices(listOf(newer))

        assertEquals(setOf(newer, other), dao.lastPrices().toSet())
    }

    @Test
    fun `the highest session is that of an order or of a last price`() = runTest(dispatcher) {
        assertNull(dao.highestSessionId())

        database.orders.insert(orderRow("a", OrderState.Expired, lots = 1).copy(sessionId = 5))
        assertEquals(5L, dao.highestSessionId())

        dao.saveLastPrices(listOf(LastPriceRow(CODE, Price(1_000), sessionId = 7)))
        assertEquals(7L, dao.highestSessionId())

        database.orders.insert(orderRow("b", OrderState.Expired, lots = 1).copy(sessionId = 9))
        assertEquals(9L, dao.highestSessionId())
    }
}
