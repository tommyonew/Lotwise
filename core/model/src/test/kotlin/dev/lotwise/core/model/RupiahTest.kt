package dev.lotwise.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Money as in SPEC.md D-07. */
class RupiahTest {
    @Test
    fun `amounts add up, and a loss is a negative amount`() {
        assertEquals(Rupiah(1_001_500), Rupiah(1_000_000) + Rupiah(1_500))
        assertEquals(Rupiah(-1_500), Rupiah(1_000_000) - Rupiah(1_001_500))
        assertEquals(Rupiah(500), Rupiah(-1_500) + Rupiah(2_000))
    }

    @Test
    fun `a result that does not fit throws instead of wrapping around`() {
        val highest = Rupiah(Long.MAX_VALUE)
        val lowest = Rupiah(Long.MIN_VALUE)

        assertThrows(ArithmeticException::class.java) { highest + Rupiah(1) }
        assertThrows(ArithmeticException::class.java) { lowest - Rupiah(1) }
        assertThrows(ArithmeticException::class.java) { Rupiah(0) - lowest }
    }

    @Test
    fun `amounts are ordered by their value`() {
        assertTrue(Rupiah(-1) < Rupiah(0))
        // As Ints, 5,000,000,000 would be less than 1,000,000,000.
        assertTrue(Rupiah(5_000_000_000) > Rupiah(1_000_000_000))
        assertEquals(0, Rupiah(1_500).compareTo(Rupiah(1_500)))
    }
}
