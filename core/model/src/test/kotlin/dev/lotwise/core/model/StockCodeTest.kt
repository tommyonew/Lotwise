package dev.lotwise.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The stock codes of SPEC.md D-01. */
class StockCodeTest {
    @Test
    fun `a code has five letters`() {
        for (code in listOf("ABCDE", "ZZZZZ")) {
            assertEquals(code, StockCode(code).value)
        }
    }

    @Test
    fun `any other text is not a code`() {
        for (text in listOf("", "ABCD", "ABCDEF", "abcde", "ABCD1", "ABCD ", "ABCDÉ", "ABCDE\n")) {
            assertThrows("'$text'", IllegalArgumentException::class.java) { StockCode(text) }
        }
    }
}
