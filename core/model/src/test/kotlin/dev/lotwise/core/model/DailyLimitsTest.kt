package dev.lotwise.core.model

import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The daily limits of SPEC.md §4.2. */
class DailyLimitsTest {
    @Test
    fun `the limits follow the table of the spec`() {
        assertLimits(60, lower = 51, upper = 81)
        assertLimits(198, lower = 169, upper = 266)
        assertLimits(1_000, lower = 850, upper = 1_250)
        assertLimits(4_980, lower = 4_240, upper = 6_225)
        assertLimits(5_025, lower = 4_280, upper = 6_025)
    }

    @Test
    fun `the way up is 35 percent up to and including 200, then 25`() {
        // 200 × 1.35 = 270. With 25% it would be 250.
        assertLimits(200, lower = 170, upper = 270)
        // 202 × 0.85 = 171.7 and 202 × 1.25 = 252.5. With 35% the upper limit would be 272.
        assertLimits(202, lower = 172, upper = 252)
    }

    @Test
    fun `the way up is 25 percent up to and including 5,000, then 20`() {
        // 5,000 × 1.25 = 6,250. With 20% it would be 6,000.
        assertLimits(5_000, lower = 4_250, upper = 6_250)
        // 5,025 × 0.85 = 4,271.25 and 5,025 × 1.2 = 6,030. With 25% it would be 6,275.
        assertLimits(5_025, lower = 4_280, upper = 6_025)
    }

    @Test
    fun `the lower limit is never below 50`() {
        // 85% of these is 42.5, 43.35 and 49.3.
        assertLimits(50, lower = 50, upper = 67)
        assertLimits(51, lower = 50, upper = 68)
        assertLimits(58, lower = 50, upper = 78)
        // 59 × 0.85 = 50.15 is the first one above 50.
        assertLimits(59, lower = 51, upper = 79)
    }

    @Test
    fun `both limits are the last valid prices within their percentage`() = runTest {
        checkAll(FIXED_SEED, Arb.price()) { reference ->
            val limits = DailyLimits(reference)
            val (lower, upper) = limits.lower to limits.upper
            // Both sides are multiplied by 100, so that nothing is rounded.
            val lowest = reference.value * 85L
            val highest = reference.value * when {
                reference.value <= 200 -> 135L
                reference.value <= 5_000 -> 125L
                else -> 120L
            }

            assertTrue("$lower ≤ $reference ≤ $upper", reference in lower..upper)
            assertTrue("$upper is too high for $reference", upper.value * 100L <= highest)
            assertTrue("$upper is too low for $reference", upper.stepUp().value * 100L > highest)
            assertTrue("$lower is too low for $reference", lower.value * 100L >= lowest)
            assertTrue(
                "$lower is too high for $reference",
                lower == Price(50) || lower.stepDown().value * 100L < lowest,
            )
        }
    }

    @Test
    fun `a price is inside the limits from the lower to the upper one, both included`() {
        val limits = DailyLimits(Price(1_000))

        for (inside in listOf(850, 855, 1_000, 1_245, 1_250)) {
            assertTrue("$inside", Price(inside) in limits)
        }
        for (outside in listOf(50, 845, 1_255, 5_000)) {
            assertFalse("$outside", Price(outside) in limits)
        }
    }

    @Test
    fun `a high reference does not overflow`() {
        // As an Int, 1,000,000,000 × 120 would wrap around.
        assertLimits(1_000_000_000, lower = 850_000_000, upper = 1_200_000_000)
    }

    @Test
    fun `an upper limit that does not fit a price throws instead of wrapping around`() {
        // 2,000,000,000 × 1.2 = 2,400,000,000 is more than an Int can hold.
        assertThrows(ArithmeticException::class.java) { DailyLimits(Price(2_000_000_000)) }
    }

    private fun assertLimits(reference: Int, lower: Int, upper: Int) {
        val limits = DailyLimits(Price(reference))
        assertEquals("lower limit for $reference", Price(lower), limits.lower)
        assertEquals("upper limit for $reference", Price(upper), limits.upper)
    }

    private companion object {
        // A fixed seed gives the same prices in every run, so that a failure can be repeated.
        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1)
    }
}
