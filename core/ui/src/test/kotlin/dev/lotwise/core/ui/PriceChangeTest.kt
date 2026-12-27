package dev.lotwise.core.ui

import dev.lotwise.core.model.Price
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The change of a price in percent. The expected numbers are worked out by hand. */
class PriceChangeTest {
    @Test
    fun `a change has two decimals and a sign`() {
        // 5 / 1,000 = 0.5%
        assertChange("+0,50%", PriceDirection.Up, last = 1_005, reference = 1_000)
        assertChange("\u22120,50%", PriceDirection.Down, last = 995, reference = 1_000)
        // 10 / 800 = 1.25%
        assertChange("+1,25%", PriceDirection.Up, last = 810, reference = 800)
        // 5 / 500 = 1%, and 25 / 50,000 = 0.05%
        assertChange("+1,00%", PriceDirection.Up, last = 505, reference = 500)
        assertChange("+0,05%", PriceDirection.Up, last = 50_025, reference = 50_000)
    }

    @Test
    fun `no change is zero without a sign`() {
        assertChange("0,00%", PriceDirection.Unchanged, last = 1_000, reference = 1_000)
    }

    @Test
    fun `the last decimal is rounded and not cut off`() {
        // 1 / 60 = 1.666...%
        assertChange("+1,67%", PriceDirection.Up, last = 61, reference = 60)
        assertChange("\u22121,67%", PriceDirection.Down, last = 59, reference = 60)
        // 1 / 90 = 1.111...%
        assertChange("+1,11%", PriceDirection.Up, last = 91, reference = 90)
        assertChange("\u22121,11%", PriceDirection.Down, last = 89, reference = 90)
    }

    @Test
    fun `exactly a half is rounded away from zero in both directions`() {
        // 1 / 160 = 0.625%
        assertChange("+0,63%", PriceDirection.Up, last = 161, reference = 160)
        assertChange("\u22120,63%", PriceDirection.Down, last = 159, reference = 160)
    }

    @Test
    fun `a change that rounds to zero keeps its direction and its sign`() {
        // 25 / 1,000,000 = 0.0025%
        assertChange("+0,00%", PriceDirection.Up, last = 1_000_025, reference = 1_000_000)
        assertChange("\u22120,00%", PriceDirection.Down, last = 999_975, reference = 1_000_000)
    }

    @Test
    fun `basis points have the sign of the change`() {
        assertEquals(125, PriceChange(last = Price(810), reference = Price(800)).basisPoints)
        assertEquals(-50, PriceChange(last = Price(995), reference = Price(1_000)).basisPoints)
        assertEquals(0, PriceChange(last = Price(995), reference = Price(995)).basisPoints)
    }

    @Test
    fun `high prices and large changes are exact`() {
        // 250,000 / 1,000,000 = 25%. On the way, 250,000 × 10,000 does not fit an Int.
        assertChange("+25,00%", PriceDirection.Up, last = 1_250_000, reference = 1_000_000)
        // 4,975 / 50 = 9,950%
        assertChange("+9.950,00%", PriceDirection.Up, last = 5_025, reference = 50)
        // The highest price that fits an Int: 2,147,483,575 / 2,147,483,625 = 99.999997...%
        assertChange("\u2212100,00%", PriceDirection.Down, last = 50, reference = 2_147_483_625)
    }

    @Test
    fun `a change that does not fit an Int is an error and not a wrong number`() {
        assertThrows(ArithmeticException::class.java) {
            PriceChange(last = Price(2_147_483_625), reference = Price(50)).basisPoints
        }
    }

    private fun assertChange(
        expected: String,
        direction: PriceDirection,
        last: Int,
        reference: Int,
    ) {
        val change = PriceChange(Price(last), Price(reference))
        assertEquals("$last against $reference", expected, change.format())
        assertEquals("$last against $reference", direction, change.direction)
    }
}
