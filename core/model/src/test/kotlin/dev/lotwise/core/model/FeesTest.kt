package dev.lotwise.core.model

import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.pair
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fees and held cash of SPEC.md §4.3. */
class FeesTest {
    @Test
    fun `a buy of 10 lots at 1,000 costs its value and the fee`() {
        val value = Price(1_000) * Lots(10)

        assertEquals(Rupiah(1_500), buyFee(value))
        assertEquals(Rupiah(1_001_500), buyCost(value))
        assertEquals(Rupiah(1_001_500), buyCharge(NOTHING, Price(1_000), Lots(10)))
    }

    @Test
    fun `after 4 of 10 lots fill below the limit, the buy holds cash for the other 6`() {
        val limit = Price(1_000)
        assertEquals(Rupiah(1_001_500), heldCash(NOTHING, limit, Lots(10)))

        assertEquals(Rupiah(398_597), buyCharge(NOTHING, Price(995), Lots(4)))
        assertEquals(Rupiah(600_900), heldCash(Price(995) * Lots(4), limit, Lots(6)))
    }

    @Test
    fun `a filled buy holds nothing`() {
        assertEquals(NOTHING, heldCash(Rupiah(998_000), Price(1_000), Lots(0)))
    }

    @Test
    fun `a sell of 10 lots at 1,100 brings in its value without the fee`() {
        val value = Price(1_100) * Lots(10)
        val net = sellNet(value)

        assertEquals(Rupiah(2_750), sellFee(value))
        assertEquals(Rupiah(1_097_250), net)
        assertEquals(Rupiah(1_097_250), sellProceeds(NOTHING, Price(1_100), Lots(10)))
        assertEquals(Rupiah(95_750), net - buyCost(Price(1_000) * Lots(10)))
    }

    @Test
    fun `half a rupiah of fee rounds up`() {
        // 15 basis points of these are 1.4985, 1.5 and 1.5015.
        assertEquals(Rupiah(1), buyFee(Rupiah(999)))
        assertEquals(Rupiah(2), buyFee(Rupiah(1_000)))
        assertEquals(Rupiah(2), buyFee(Rupiah(1_001)))
        // 25 basis points of these are 0.4975, 0.5 and 0.5025.
        assertEquals(Rupiah(0), sellFee(Rupiah(199)))
        assertEquals(Rupiah(1), sellFee(Rupiah(200)))
        assertEquals(Rupiah(1), sellFee(Rupiah(201)))

        assertEquals(NOTHING, buyFee(NOTHING))
        assertEquals(NOTHING, sellFee(NOTHING))
    }

    @Test
    fun `a fill pays the difference between the new and the old fee of the order`() {
        // Each lot is worth 5,000. The buy fee of one lot is 7.5, so 8. That of two lots is 15.
        assertEquals(Rupiah(5_008), buyCharge(NOTHING, Price(50), Lots(1)))
        assertEquals(Rupiah(5_007), buyCharge(Rupiah(5_000), Price(50), Lots(1)))
        // The sell fee of one lot is 12.5, so 13. That of two lots is 25.
        assertEquals(Rupiah(4_987), sellProceeds(NOTHING, Price(50), Lots(1)))
        assertEquals(Rupiah(4_988), sellProceeds(Rupiah(5_000), Price(50), Lots(1)))
    }

    @Test
    fun `any split of a buy into fills costs the same as the whole order`() = runTest {
        checkAll(FIXED_SEED, fills()) { fills ->
            var filled = NOTHING
            var charged = NOTHING
            for ((price, lots) in fills) {
                charged += buyCharge(filled, price, lots)
                filled += price * lots
            }

            assertEquals(buyCost(filled), charged)
            assertEquals(buyFee(filled), charged - filled)
        }
    }

    @Test
    fun `any split of a sell into fills brings in the same as the whole order`() = runTest {
        checkAll(FIXED_SEED, fills()) { fills ->
            var filled = NOTHING
            var received = NOTHING
            for ((price, lots) in fills) {
                received += sellProceeds(filled, price, lots)
                filled += price * lots
            }

            assertEquals(sellNet(filled), received)
            assertEquals(sellFee(filled), filled - received)
        }
    }

    @Test
    fun `a fill at or below the limit never needs more cash than the buy held`() = runTest {
        checkAll(FIXED_SEED, Arb.price(), fills()) { limit, fills ->
            var remaining = fills.fold(Lots(0)) { sum, (_, lots) -> sum + lots }
            var filled = NOTHING
            var held = heldCash(filled, limit, remaining)
            for ((price, lots) in fills) {
                val fillPrice = minOf(price, limit)
                val charge = buyCharge(filled, fillPrice, lots)
                filled += fillPrice * lots
                remaining -= lots
                val newHeld = heldCash(filled, limit, remaining)

                assertTrue("$charge + $newHeld ≤ $held", charge + newHeld <= held)
                held = newHeld
            }

            assertEquals(NOTHING, held)
        }
    }

    @Test
    fun `the largest order at a high price does not overflow`() {
        val value = Price(100_000) * Lots(50_000)

        // 15 and 25 basis points of 500,000,000,000.
        assertEquals(Rupiah(500_750_000_000), buyCost(value))
        assertEquals(Rupiah(498_750_000_000), sellNet(value))
    }

    @Test
    fun `an amount that does not fit throws instead of wrapping around`() {
        // 15 and 25 times 10^18 do not fit a Long either. They would wrap around to a wrong fee.
        for (value in listOf(Rupiah(1_000_000_000_000_000_000), Rupiah(Long.MAX_VALUE))) {
            assertOverflow { buyCost(value) }
            assertOverflow { sellNet(value) }
            assertOverflow { buyCharge(value, Price(50), Lots(1)) }
            assertOverflow { sellProceeds(value, Price(50), Lots(1)) }
            assertOverflow { heldCash(value, Price(50), Lots(1)) }
        }
    }

    @Test
    fun `a negative value has no fee, because no order has one`() {
        assertThrows(IllegalArgumentException::class.java) { buyFee(Rupiah(-1)) }
        assertThrows(IllegalArgumentException::class.java) { sellFee(Rupiah(-1)) }
    }

    private fun assertOverflow(amount: () -> Rupiah) {
        assertThrows(ArithmeticException::class.java) { amount() }
    }

    /** The fills of one order. About half of them are 1 lot, where rounding matters most. */
    private fun fills(): Arb<List<Pair<Price, Lots>>> =
        Arb.list(Arb.pair(Arb.price(), Arb.choice(Arb.lots(1..1), Arb.lots(1..500))), 1..100)

    private companion object {
        val NOTHING = Rupiah(0)

        // A fixed seed gives the same orders in every run, so that a failure can be repeated.
        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1)
    }
}
