package dev.lotwise.core.exchange

import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The invented stocks of SPEC.md §5.2. */
class StocksTest {
    @Test
    fun `there are 30 stocks, each with its own code and its own name`() {
        assertEquals(30, STOCKS.size)
        assertEquals(30, STOCKS.map { it.code }.distinct().size)
        assertEquals(30, STOCKS.map { it.name.lowercase() }.distinct().size)
        assertTrue(STOCKS.none { it.name.isBlank() })
    }

    @Test
    fun `at least 4 stocks start in every price band`() {
        // The table of SPEC.md §4.1. Every start price is a valid one, because Price throws if not.
        val bands = listOf(50..199, 200..499, 500..1_999, 2_000..4_999, 5_000..Int.MAX_VALUE)

        for (band in bands) {
            val stocks = STOCKS.filter { it.startPrice.value in band }
            assertTrue("Only ${stocks.size} stocks in $band", stocks.size >= 4)
        }
    }

    @Test
    fun `a stock trades in 1 to 1,000 of 1,000 steps`() {
        for (trades in listOf(1, 1_000)) assertEquals(trades, stock(trades).tradesPer1000Steps)

        for (trades in listOf(-1, 0, 1_001)) {
            assertThrows("$trades", IllegalArgumentException::class.java) { stock(trades) }
        }
    }

    private fun stock(tradesPer1000Steps: Int) =
        Stock(StockCode("ABCDE"), "Any", Sector.Finance, Price(1_000), tradesPer1000Steps)
}
