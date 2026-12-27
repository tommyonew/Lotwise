package dev.lotwise.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lots and the value of an order, SPEC.md §4.3. */
class LotsTest {
    @Test
    fun `0 and more than one order may have are real numbers of lots`() {
        for (value in listOf(0, 1, 50_000, 50_001, Int.MAX_VALUE)) {
            assertEquals(value, Lots(value).value)
        }
    }

    @Test
    fun `a negative number of lots cannot be created`() {
        for (value in listOf(-1, Int.MIN_VALUE)) {
            assertThrows("$value", IllegalArgumentException::class.java) { Lots(value) }
        }
    }

    @Test
    fun `lots add up, and taking away more than there are throws`() {
        assertEquals(Lots(10), Lots(4) + Lots(6))
        assertEquals(Lots(6), Lots(10) - Lots(4))
        assertEquals(Lots(0), Lots(10) - Lots(10))
        assertThrows(IllegalArgumentException::class.java) { Lots(10) - Lots(11) }
        assertThrows(ArithmeticException::class.java) { Lots(Int.MAX_VALUE) + Lots(1) }
    }

    @Test
    fun `lots are ordered by their number`() {
        assertTrue(Lots(998) < Lots(999))
        assertTrue(Lots(1) > Lots(0))
        assertEquals(0, Lots(10).compareTo(Lots(10)))
    }

    @Test
    fun `the value of an order counts 100 shares for each lot`() {
        assertEquals(Rupiah(1_000_000), Price(1_000) * Lots(10))
        assertEquals(Rupiah(5_000), Price(50) * Lots(1))
        assertEquals(Rupiah(0), Price(1_000) * Lots(0))
        // 100,000 × 50,000 × 100 = 500,000,000,000. As an Int, it would wrap around.
        assertEquals(Rupiah(500_000_000_000), Price(100_000) * Lots(50_000))
    }

    @Test
    fun `a value that does not fit throws instead of wrapping around`() {
        // About 2.1 billion × 2.1 billion × 100 = 4.6 × 10^20. A Long holds 9.2 × 10^18.
        assertThrows(ArithmeticException::class.java) {
            Price(2_147_483_625) * Lots(Int.MAX_VALUE)
        }
    }
}
