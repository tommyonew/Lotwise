package dev.lotwise.core.model

import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.filter
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The price steps of SPEC.md §4.1. */
class PriceStepTest {
    @Test
    fun `a price on the step of its band is valid`() {
        val onStep = listOf(50, 51, 137, 199) +
            listOf(200, 202, 346, 498) +
            listOf(500, 505, 1_235, 1_995) +
            listOf(2_000, 2_010, 3_470, 4_990) +
            listOf(5_000, 5_025, 7_775, 100_000)

        for (value in onStep) assertEquals(value, Price(value).value)
    }

    @Test
    fun `a price off the step of its band cannot be created`() {
        val offStep = listOf(201, 347, 499) +
            listOf(501, 502, 1_234, 1_999) +
            listOf(2_001, 2_005, 3_475, 4_995, 4_999) +
            listOf(5_001, 5_010, 7_780, Int.MAX_VALUE)

        for (value in offStep) assertInvalid(value)
    }

    @Test
    fun `a price below 50 cannot be created`() {
        for (value in listOf(49, 1, 0, -1, -50, Int.MIN_VALUE)) assertInvalid(value)
    }

    @Test
    fun `each band has its own step`() {
        // The first price of the band, one inside it and the last one: all go up by the same step.
        val stepByPrices = mapOf(
            listOf(50, 137, 199) to 1,
            listOf(200, 346, 498) to 2,
            listOf(500, 1_235, 1_995) to 5,
            listOf(2_000, 3_470, 4_990) to 10,
            listOf(5_000, 7_775, 100_000) to 25,
        )

        for ((prices, step) in stepByPrices) {
            for (price in prices) {
                assertEquals("step at $price", step, Price(price).stepUp().value - price)
            }
        }
    }

    @Test
    fun `up and down follow the table of the spec`() {
        assertUpAndDown(199, up = 200, down = 198)
        assertUpAndDown(200, up = 202, down = 199)
        assertUpAndDown(500, up = 505, down = 498)
        assertUpAndDown(2_000, up = 2_010, down = 1_995)
        assertUpAndDown(5_000, up = 5_025, down = 4_990)
    }

    @Test
    fun `up and down next to a band edge and inside a band`() {
        assertUpAndDown(51, up = 52, down = 50)
        assertUpAndDown(202, up = 204, down = 200)
        assertUpAndDown(498, up = 500, down = 496)
        assertUpAndDown(505, up = 510, down = 500)
        assertUpAndDown(1_235, up = 1_240, down = 1_230)
        assertUpAndDown(1_995, up = 2_000, down = 1_990)
        assertUpAndDown(2_010, up = 2_020, down = 2_000)
        assertUpAndDown(4_990, up = 5_000, down = 4_980)
        assertUpAndDown(5_025, up = 5_050, down = 5_000)
    }

    @Test
    fun `the lowest price stays where it is on the way down`() {
        assertUpAndDown(50, up = 51, down = 50)
    }

    @Test
    fun `one step down and one up gives the same price`() = runTest {
        checkAll(FIXED_SEED, Arb.price().filter { it.value > 50 }) { price ->
            assertEquals(price, price.stepDown().stepUp())
        }
    }

    @Test
    fun `floorToStep gives the highest valid price that is not above x`() {
        val floorByX = mapOf(
            50L to 50, 199L to 199, 200L to 200, 201L to 200,
            499L to 498, 500L to 500, 501L to 500,
            1_999L to 1_995, 2_000L to 2_000, 2_001L to 2_000,
            4_999L to 4_990, 5_000L to 5_000, 5_001L to 5_000, 5_024L to 5_000,
        )

        for ((x, floor) in floorByX) assertEquals("floor of $x", Price(floor), Price.floorToStep(x))
    }

    @Test
    fun `floorToStep gives nothing below 50, because no price is that low`() {
        for (x in listOf(49, 0, -1, Long.MIN_VALUE)) assertNull("floor of $x", Price.floorToStep(x))
    }

    @Test
    fun `ceilToStep gives the lowest valid price that is not below x`() {
        val ceilByX = mapOf(
            50L to 50, 199L to 199, 200L to 200, 201L to 202,
            499L to 500, 500L to 500, 501L to 505,
            1_996L to 2_000, 1_999L to 2_000, 2_000L to 2_000, 2_001L to 2_010,
            4_991L to 5_000, 4_999L to 5_000, 5_000L to 5_000, 5_001L to 5_025,
        )

        for ((x, ceil) in ceilByX) assertEquals("ceil of $x", Price(ceil), Price.ceilToStep(x))
    }

    @Test
    fun `ceilToStep gives 50 for everything below it`() {
        for (x in listOf(49, 0, -1, Long.MIN_VALUE)) {
            assertEquals("ceil of $x", Price(50), Price.ceilToStep(x))
        }
    }

    @Test
    fun `floor and ceil are the nearest valid prices for every x up to 6,000`() {
        val valid = (50..199) + (200..498 step 2) + (500..1_995 step 5) +
            (2_000..4_990 step 10) + (5_000..6_000 step 25)

        for (x in 50..6_000) {
            val floor = Price(valid.last { it <= x })
            val ceil = Price(valid.first { it >= x })
            assertEquals("floor of $x", floor, Price.floorToStep(x.toLong()))
            assertEquals("ceil of $x", ceil, Price.ceilToStep(x.toLong()))
        }
    }

    @Test
    fun `a result that does not fit a price throws instead of wrapping around`() {
        // 2,147,483,625 is the last multiple of 25 that an Int can hold.
        val highest = Price(2_147_483_625)

        assertEquals(highest, Price.floorToStep(Int.MAX_VALUE.toLong()))
        assertThrows(ArithmeticException::class.java) { highest.stepUp() }
        assertThrows(ArithmeticException::class.java) { Price.ceilToStep(2_147_483_626) }
        // As an Int, the first of these would be 1,000.
        for (x in listOf(4_294_968_296, Long.MAX_VALUE)) {
            assertThrows("floor", ArithmeticException::class.java) { Price.floorToStep(x) }
            assertThrows("ceil", ArithmeticException::class.java) { Price.ceilToStep(x) }
        }
    }

    @Test
    fun `prices are ordered by their value`() {
        assertTrue(Price(498) < Price(500))
        assertTrue(Price(5_000) > Price(4_990))
        assertEquals(0, Price(1_000).compareTo(Price(1_000)))
    }

    private fun assertInvalid(value: Int) {
        assertThrows("$value", IllegalArgumentException::class.java) { Price(value) }
    }

    private fun assertUpAndDown(price: Int, up: Int, down: Int) {
        assertEquals("up from $price", Price(up), Price(price).stepUp())
        assertEquals("down from $price", Price(down), Price(price).stepDown())
    }

    private companion object {
        // A fixed seed gives the same prices in every run, so that a failure can be repeated.
        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1)
    }
}
