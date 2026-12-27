package dev.lotwise.core.model

import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The largest number of lots that the cash can buy, SPEC.md §4.5. */
class MaxLotsTest {
    @Test
    fun `the starting cash buys 998 lots at 1,000`() {
        assertEquals(Lots(998), maxLots(Price(1_000), Rupiah(100_000_000)))
        assertEquals(Rupiah(99_949_700), buyCost(Price(1_000) * Lots(998)))
    }

    @Test
    fun `cash that fits exactly is enough, and one rupiah less is not`() {
        // 10 lots at 1,000 cost 1,001,500.
        assertMaxLots(10, price = 1_000, cost = 1_001_500)
        // One lot at 50 is worth 5,000. Its fee of 7.5 rounds up to 8.
        assertMaxLots(1, price = 50, cost = 5_008)
        // One lot at 54 is worth 5,400. Its fee of 8.1 rounds down to 8.
        assertMaxLots(1, price = 54, cost = 5_408)
    }

    @Test
    fun `no cash and a debt buy nothing`() {
        for (cash in listOf(0, -1, -100_000_000, Long.MIN_VALUE)) {
            assertEquals("cash $cash", Lots(0), maxLots(Price(50), Rupiah(cash)))
        }
    }

    @Test
    fun `the result is not capped at the 50,000 lots of one order`() {
        // 60,000 lots at 50 are worth 300,000,000, and the fee is 450,000.
        assertMaxLots(60_000, price = 50, cost = 300_450_000)
    }

    @Test
    fun `the result fits the cash, and one lot more does not`() = runTest {
        val cash = Arb.choice(
            Arb.long(0L..1_000_000L),
            Arb.long(0L..1_000_000_000L),
            Arb.long(0L..10_000_000_000_000L),
        )

        checkAll(FIXED_SEED, Arb.price(), cash) { price, available ->
            val lots = maxLots(price, Rupiah(available))
            val cost = buyCost(price * lots)
            val nextCost = buyCost(price * (lots + Lots(1)))

            assertTrue("$lots cost $cost", cost <= Rupiah(available))
            assertTrue("one more than $lots costs $nextCost", nextCost > Rupiah(available))
        }
    }

    @Test
    fun `the cost of any number of lots buys exactly that number`() = runTest {
        checkAll(FIXED_SEED, Arb.price(), Arb.lots()) { price, lots ->
            val cost = buyCost(price * lots)

            assertEquals(lots, maxLots(price, cost))
            assertEquals(lots - Lots(1), maxLots(price, cost - Rupiah(1)))
        }
    }

    @Test
    fun `a result that does not fit throws instead of wrapping around`() {
        // 2,147,483,647 lots at 50 are worth 10,737,418,235,000. The fee of 16,106,127,352.5 rounds
        // up. One lot more costs 10,737,418,240,000 + 16,106,127,360.
        assertMaxLots(Int.MAX_VALUE, price = 50, cost = 10_753_524_362_353)
        assertEquals(Lots(Int.MAX_VALUE), maxLots(Price(50), Rupiah(10_753_524_367_359)))

        for (cash in listOf(10_753_524_367_360, Long.MAX_VALUE)) {
            assertThrows("cash $cash", ArithmeticException::class.java) {
                maxLots(Price(50), Rupiah(cash))
            }
        }
    }

    /** Checks that [cost] is just enough for [lots]. */
    private fun assertMaxLots(lots: Int, price: Int, cost: Long) {
        assertEquals("cash $cost", Lots(lots), maxLots(Price(price), Rupiah(cost)))
        assertEquals("cash $cost − 1", Lots(lots - 1), maxLots(Price(price), Rupiah(cost - 1)))
    }

    private companion object {
        // A fixed seed gives the same cash in every run, so that a failure can be repeated.
        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1)
    }
}
