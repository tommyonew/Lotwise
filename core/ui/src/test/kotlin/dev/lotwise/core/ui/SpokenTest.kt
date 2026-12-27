package dev.lotwise.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What TalkBack says. It is English, so commas and dots are the other way round than on screen. */
@RunWith(AndroidJUnit4::class)
class SpokenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `an amount is one number and not a row of digits`() = assertSpoken(
        "1,001,500 rupiah" to { Rupiah(1_001_500).spoken() },
        "0 rupiah" to { Rupiah(0).spoken() },
        "minus 1,250 rupiah" to { Rupiah(-1_250).spoken() },
        "1,005 rupiah" to { Price(1_005).spoken() },
    )

    @Test
    fun `a profit and a loss differ in words`() = assertSpoken(
        "plus 11,242 rupiah" to { Rupiah(11_242).spokenSigned() },
        "minus 1,250 rupiah" to { Rupiah(-1_250).spokenSigned() },
        "0 rupiah" to { Rupiah(0).spokenSigned() },
    )

    @Test
    fun `lots are counted`() = assertSpoken(
        "0 lots" to { Lots(0).spoken() },
        "1 lot" to { Lots(1).spoken() },
        "1,174 lots" to { Lots(1_174).spoken() },
    )

    @Test
    fun `a change is up, down or unchanged`() = assertSpoken(
        "up 1.25 percent" to { PriceChange(Price(810), Price(800)).spoken() },
        "down 0.50 percent" to { PriceChange(Price(995), Price(1_000)).spoken() },
        "unchanged" to { PriceChange(Price(1_000), Price(1_000)).spoken() },
        // 25 / 1,000,000 = 0.0025%
        "up 0.00 percent" to { PriceChange(Price(1_000_025), Price(1_000_000)).spoken() },
    )

    // Indonesian has no plural, so the phone's own rules would say "1 lots".
    @Test
    @Config(qualifiers = "in-rID")
    fun `an Indonesian phone says the same`() = assertSameSentences()

    // Arabic has its own digits.
    @Test
    @Config(qualifiers = "ar-rEG-ldrtl")
    fun `an Arabic phone says the same`() = assertSameSentences()

    private fun assertSameSentences() = assertSpoken(
        "1,001,500 rupiah" to { Rupiah(1_001_500).spoken() },
        "1 lot" to { Lots(1).spoken() },
        "1,174 lots" to { Lots(1_174).spoken() },
        "up 1.25 percent" to { PriceChange(Price(810), Price(800)).spoken() },
    )

    private fun assertSpoken(vararg sentences: Pair<String, @Composable () -> String>) {
        val spoken = mutableListOf<String>()
        compose.setContent {
            spoken.clear()
            sentences.forEach { (_, say) -> spoken += say() }
        }
        compose.waitForIdle()
        assertEquals(sentences.map { it.first }, spoken)
    }
}
