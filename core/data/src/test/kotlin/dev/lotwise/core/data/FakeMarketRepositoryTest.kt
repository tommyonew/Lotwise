package dev.lotwise.core.data

import dev.lotwise.core.model.Lots
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The fake for the tests of the features behaves like the real repository. */
class FakeMarketRepositoryTest {
    private val fake = FakeMarketRepository()

    @Test
    fun `it is loading, without a link, live and stale`() = runTest {
        assertEquals(Latest(null, null), fake.quotes.first())
        assertEquals(Latest(null, null), fake.stock(CODE).first())
        fake.downSince.value = NOON
        assertEquals(Latest(null, NOON), fake.quotes.first())

        val quote = stockQuote(1_010, reference = 1_000)
        fake.setQuote(CODE, quote)
        assertEquals(Latest(persistentMapOf(CODE to quote), NOON), fake.quotes.first())
        assertEquals(Latest(stockDetails(quote), NOON), fake.stock(CODE).first())

        val trade = StockTrade(1, quote.price, Lots(1), NOON)
        val details = stockDetails(stockQuote(1_005), trades = listOf(trade))
        fake.downSince.value = null
        fake.setStock(CODE, details)
        assertEquals(Latest(details, null), fake.stock(CODE).first())
        assertEquals(Latest(persistentMapOf(CODE to details.quote), null), fake.quotes.first())
    }

    @Test
    fun `it has candles, a watchlist and the check of the code`() = runTest {
        val price = stockQuote(1_000).price
        val candle = StockCandle(NOON, price, price, price, price, Lots(0))
        fake.setCandles(CODE, listOf(candle))
        assertEquals(listOf(candle), fake.candles(CODE).first())

        fake.addToWatchlist(CODE)
        assertEquals(setOf(CODE), fake.watchlist.value)
        fake.removeFromWatchlist(CODE)
        assertEquals(emptySet<Any>(), fake.watchlist.value)

        assertThrows(IllegalArgumentException::class.java) { fake.stock(OTHER_CODE) }
    }
}
