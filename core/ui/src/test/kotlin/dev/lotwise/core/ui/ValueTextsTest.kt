package dev.lotwise.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class ValueTextsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var prices: PriceColors

    @Test
    fun `a rise has an arrow, a sign, its colour and a sentence`() {
        show { ChangeText(PriceChange(last = Price(810), reference = Price(800))) }

        compose.onNodeWithText("▲ +1,25%").assertContentDescriptionEquals("up 1.25 percent")
        assertEquals(prices.up, colorOf("▲ +1,25%"))
    }

    @Test
    fun `a fall has an arrow, a sign, its colour and a sentence`() {
        show { ChangeText(PriceChange(last = Price(995), reference = Price(1_000))) }

        compose.onNodeWithText("▼ \u22120,50%").assertContentDescriptionEquals("down 0.50 percent")
        assertEquals(prices.down, colorOf("▼ \u22120,50%"))
    }

    @Test
    fun `no change has no arrow and no sign`() {
        show { ChangeText(PriceChange(last = Price(1_000), reference = Price(1_000))) }

        compose.onNodeWithText("0,00%").assertContentDescriptionEquals("unchanged")
        assertEquals(prices.unchanged, colorOf("0,00%"))
    }

    @Test
    fun `the three colours differ`() {
        show {}

        assertEquals(3, setOf(prices.up, prices.down, prices.unchanged).size)
    }

    @Test
    fun `an old price has the same grey in every direction, and keeps its arrow`() {
        show {
            Column {
                listOf(810, 795, 800).forEach {
                    val change = PriceChange(last = Price(it), reference = Price(800))
                    ChangeText(change, color = prices.of(change.direction, isStale = true))
                }
            }
        }

        listOf("▲ +1,25%", "▼ \u22120,63%", "0,00%").forEach {
            assertEquals(it, prices.stale, colorOf(it))
        }
        assertTrue(prices.stale != prices.up && prices.stale != prices.down)
        assertEquals(prices.stale, prices.ofPlain(isStale = true))
        // Then the text keeps the colour that it has from its surroundings.
        assertEquals(Color.Unspecified, prices.ofPlain(isStale = false))
    }

    // The arrow comes from another font, whose lines are higher. A list would jump by a pixel or
    // more whenever a price leaves its reference.
    @Test
    @Config(qualifiers = "xhdpi")
    fun `a line with an arrow has the height and the baseline of a line without one`() {
        show {
            Column {
                val typography = MaterialTheme.typography
                val styles =
                    listOf(typography.bodySmall, typography.bodyLarge, typography.titleLarge)
                styles.forEach { style ->
                    ChangeText(
                        PriceChange(last = Price(810), reference = Price(800)),
                        style = style,
                    )
                    ChangeText(
                        PriceChange(last = Price(800), reference = Price(800)),
                        style = style,
                    )
                }
            }
        }

        repeat(3) { style ->
            val withArrow = compose.onAllNodesWithText("▲ +1,25%")[style].textLayout()
            val without = compose.onAllNodesWithText("0,00%")[style].textLayout()
            assertEquals("height $style", without.size.height, withArrow.size.height)
            assertEquals("baseline $style", without.firstBaseline, withArrow.firstBaseline)
        }
    }

    // A line without a letter takes the direction of the phone, which would show "%1,25+ ▲".
    @Test
    fun `a change is not mirrored on a phone that reads from right to left`() {
        show {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ChangeText(PriceChange(last = Price(810), reference = Price(800)))
            }
        }

        val layout = compose.onNodeWithText("▲ +1,25%").textLayout()
        val positions = "▲ +1,25%".indices.map { layout.getBoundingBox(it).left }
        assertEquals(positions.sorted(), positions)
    }

    @Test
    fun `an amount is read as an amount`() {
        show { RupiahText(Rupiah(1_001_500)) }

        compose.onNodeWithContentDescription("1,001,500 rupiah").assertTextEquals("Rp1.001.500")
    }

    @Test
    fun `a signed amount shows and says its sign`() {
        show { RupiahText(Rupiah(11_242), signed = true) }

        compose.onNodeWithContentDescription("plus 11,242 rupiah").assertTextEquals("+Rp11.242")
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp", fontScale = 2f)
    fun `13 digits stay on one line in the largest headline at 200 percent text`() {
        show {
            RupiahText(Rupiah(-9_999_999_999_999), style = MaterialTheme.typography.headlineLarge)
        }

        val amount = compose.onNodeWithText("\u2212Rp9.999.999.999.999")
        amount.assertNothingIsCutOff()
        assertEquals(1, amount.textLayout().lineCount)
    }

    @Test
    fun `an amount that fits keeps the size of its style`() {
        show { RupiahText(Rupiah(1_001_500), style = MaterialTheme.typography.headlineLarge) }

        val style = compose.onNodeWithText("Rp1.001.500").textLayout().layoutInput.style
        // The size of Material's headlineLarge.
        assertTrue("${style.fontSize}", style.fontSize.value == 32f)
    }

    // Cut off without a sign, it would look like a smaller amount.
    @Test
    fun `an amount that does not fit at half its size ends with dots`() {
        show { RupiahText(Rupiah(9_999_999_999_999), Modifier.width(60.dp)) }

        val layout = compose.onNodeWithText("Rp9.999.999.999.999").textLayout()
        assertTrue(layout.isLineEllipsized(0))
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        LotwiseTheme {
            prices = LotwiseTheme.prices
            content()
        }
    }

    private fun colorOf(text: String): Color =
        compose.onNodeWithText(text).textLayout().layoutInput.style.color
}
