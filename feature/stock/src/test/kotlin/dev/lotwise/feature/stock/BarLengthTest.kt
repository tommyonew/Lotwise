package dev.lotwise.feature.stock

import dev.lotwise.core.model.Lots
import org.junit.Assert.assertEquals
import org.junit.Test

class BarLengthTest {
    @Test
    fun `the largest level fills the width, and the others their share of it, rounded down`() {
        val largest = Lots(800)

        assertEquals(300, barLength(300, Lots(800), largest))
        assertEquals(150, barLength(300, Lots(400), largest))
        // 300 * 799 / 800 = 299.6
        assertEquals(299, barLength(300, Lots(799), largest))
    }

    @Test
    fun `one lot is still visible beside a very large level`() {
        assertEquals(1, barLength(300, Lots(1), largest = Lots(70_000)))
    }

    @Test
    fun `the most lots possible do not overflow`() {
        val most = Lots(Int.MAX_VALUE)

        assertEquals(4_000, barLength(4_000, most, largest = most))
        // 4,000 * 1,073,741,824 / 2,147,483,647 is a tiny bit more than 2,000.
        assertEquals(2_000, barLength(4_000, Lots(1_073_741_824), largest = most))
    }

    @Test
    fun `a level without a lot has no bar, also when there is no other`() {
        assertEquals(0, barLength(300, Lots(0), largest = Lots(800)))
        assertEquals(0, barLength(300, Lots(0), largest = Lots(0)))
    }
}
