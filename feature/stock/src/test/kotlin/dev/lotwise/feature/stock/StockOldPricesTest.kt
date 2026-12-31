package dev.lotwise.feature.stock

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceColors
import dev.lotwise.core.ui.contrast
import dev.lotwise.core.ui.statesForTalkBack
import dev.lotwise.core.ui.textLayout
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private const val BID = "Bid, 1,000 rupiah, 120 lots"
private const val OFFER = "Offer, 1,015 rupiah, 340 lots"

/** The stock while the link is down (SPEC.md §7, Lost connection). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h1300dp-xhdpi")
class StockOldPricesTest {
    @get:Rule(order = 0)
    val compositions = CompositionCounter()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val market = market()
    private val tapped = mutableListOf<Price>()
    private lateinit var colors: ColorScheme
    private lateinit var prices: PriceColors

    @Before
    fun show() {
        val quote = StockQuote(
            price = Price(1_005),
            reference = Price(980),
            open = Price(1_010),
            high = Price(1_030),
            low = Price(990),
            value = Rupiah(0),
        )
        val bids = levels(1_000 to 120)
        market.setStock(BANKA, quote, bids, offers = levels(1_015 to 340), trades(1..3))
        // The chart writes its prices too, so they are others than those above.
        market.setCandles(BANKA, listOf(candle(1, open = 900, high = 910, low = 890, close = 905)))
        compose.showStock(market, onPriceClick = { tapped += it }) {
            colors = MaterialTheme.colorScheme
            prices = LotwiseTheme.prices
        }
    }

    @Test
    fun `the prices of the day and the book are grey until the reconnect, and the arrow stays`() {
        // By hand: 25 / 980 = 2.55%. The limits are 980 × 1.25 = 1,225, and 980 × 0.85 = 833, which
        // goes up to the next step of 5.
        val live = listOf("Rp1.005", "1.010", "1.030", "990", "980", "1.225", "835")
            .plus(listOf("1.000", "120", "1.015", "340"))
            .associateWith { colors.onSurface } + ("▲ +2,55%" to prices.up)
        assertColors(live)

        dropLink()
        assertColors(live.mapValues { prices.stale })

        reconnect()
        assertColors(live)
    }

    @Test
    fun `TalkBack says once for each price of the day and each level that it is not live`() {
        assertStates(emptyList())

        dropLink()
        assertStates(listOf("Not live"))

        reconnect()
        assertStates(emptyList())
    }

    @Test
    fun `a tap on a level still calls back with its price`() {
        dropLink()

        compose.onNodeWithContentDescription(BID).performClick()
        compose.onNodeWithContentDescription(OFFER).performClick()

        assertEquals(listOf(Price(1_000), Price(1_015)), tapped)
    }

    @Test
    fun `a drop composes each price once, and neither the chart nor the trades`() {
        val once = mapOf("LastPrice" to 1, "LabelledPrice" to 6, "Level" to 2)
        val others = setOf("CandleChart", "TradesTitle", "TradeRow", "BuyAndSell")
        // The counter sees all of them. Otherwise "not again" below would mean nothing.
        assertEquals(others + once.keys, compositions.runs.keys intersect (others + once.keys))

        for (change in listOf(::dropLink, ::reconnect)) {
            compositions.reset()
            change()
            compose.waitForIdle()
            assertEquals(once, compositions.runs.filterKeys { it in others + once.keys })
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h1300dp-notnight-xhdpi")
    fun `in the light theme, an old price is readable on both bars`() = assertReadableOnBars()

    @Test
    @Config(qualifiers = "w360dp-h1300dp-night-xhdpi")
    fun `in the dark theme, an old price is readable on both bars`() = assertReadableOnBars()

    private fun assertReadableOnBars() {
        dropLink()
        mapOf(BID to "1.000", OFFER to "1.015").forEach { (level, price) ->
            val image = compose.onNodeWithContentDescription(level).captureToImage().toPixelMap()
            // The bar begins at the left end, and the texts are further inside.
            val bar = image[0, image.height / 2]
            assertTrue(level, bar != colors.surface)
            assertEquals(level, prices.stale, colorOf(price))
            val contrast = contrast(prices.stale, bar)
            assertTrue("$level has a contrast of $contrast", contrast >= 4.5f)
        }
    }

    private fun dropLink() {
        market.downSince.value = Instant.fromEpochSeconds(0)
    }

    private fun reconnect() {
        market.downSince.value = null
    }

    private fun assertColors(expected: Map<String, Color>) =
        assertEquals(expected, expected.mapValues { colorOf(it.key) })

    private fun colorOf(text: String): Color =
        compose.onNodeWithText(text, useUnmergedTree = true).textLayout().layoutInput.style.color

    /** Of each element that TalkBack reads as a whole, with everything that is in it. */
    private fun assertStates(expected: List<String>) {
        // The last price is found by its change, because the flash lies between it and the element.
        val ofTheDay = listOf("1,010", "1,030", "990", "980", "1,225", "835").map { "$it rupiah" }
            .plus("up 2.55 percent")
            .map { hasAnyChild(hasContentDescription(it)) }
        val levels = listOf(BID, OFFER).map { hasContentDescription(it) }
        (ofTheDay + levels).forEach {
            val element = compose.onNode(it, useUnmergedTree = true)
            assertEquals(it.description, expected, element.statesForTalkBack())
        }
    }
}
