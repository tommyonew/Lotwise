package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.data.StockTrade
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.ui.assertAllIsWhole
import dev.lotwise.core.ui.assertControls
import dev.lotwise.core.ui.assertIsWhole
import dev.lotwise.core.ui.textLayout
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class StockScreenTest {
    @get:Rule(order = 0)
    val timeZone = PhoneTimeZone()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val market = market()

    @Test
    fun `the header shows the last price, the prices of the day and both daily limits`() {
        val quote = StockQuote(
            price = Price(1_005),
            reference = Price(1_000),
            open = Price(1_010),
            high = Price(1_030),
            low = Price(990),
            value = Rupiah(0),
        )
        market.setStock(BANKA, quote)
        compose.showStock(market)

        // Each of them is one element for TalkBack, which reads the parts together.
        compose.onNodeWithText("BANKA").assertIsDisplayed().assert(isHeading())
            .assertTextEquals("BANKA", "Banka Company")
        compose.onNodeWithText("Rp1.005").assertIsDisplayed()
            .assertTextEquals("Rp1.005", "▲ +0,50%")
            .assertContentDescriptionEquals("1,005 rupiah", "up 0.50 percent")
        assertValue("Open", "1.010", "1,010 rupiah")
        assertValue("High", "1.030", "1,030 rupiah")
        assertValue("Low", "990", "990 rupiah")
        assertValue("Previous close", "1.000", "1,000 rupiah")
        assertValue("Upper limit", "1.250", "1,250 rupiah")
        assertValue("Lower limit", "850", "850 rupiah")

        market.setStock(BANKA, stockQuote(5_000, reference = 4_980))

        assertValue("Upper limit", "6.225", "6,225 rupiah")
        assertValue("Lower limit", "4.240", "4,240 rupiah")
    }

    @Test
    fun `it is loading until the stock comes`() {
        compose.showStock(market)

        compose.onNodeWithText("Loading").assertIsDisplayed()
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)

        market.setStock(BANKA)

        compose.onNodeWithText("BANKA").assertIsDisplayed()
        compose.onNodeWithText("Loading").assertDoesNotExist()
    }

    @Test
    fun `without a connection and a price, it says that the app tries again by itself`() {
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.showStock(market)

        compose.onNodeWithText("No connection to the exchange").assertIsDisplayed()
            .assert(
                hasText("The app tries again by itself. The stock appears when it is connected."),
            )
            // TalkBack says it without being asked, because the user is waiting for the prices.
            .assert(expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun `Buy and Sell call back`() {
        market.setStock(BANKA)
        val calls = mutableListOf<String>()
        compose.showStock(market, onBuy = { calls += "buy" }, onSell = { calls += "sell" })
        val isButton = expectValue(SemanticsProperties.Role, Role.Button)

        compose.onNodeWithText("Buy").assert(isButton).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("buy"), calls)

        compose.onNodeWithText("Sell").assert(isButton).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("buy", "sell"), calls)
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `the content scrolls behind the bar above it, and its end stops above the buttons`() {
        market.setStock(BANKA, trades = trades(1..20))
        compose.showStock(market, contentPadding = PaddingValues(top = 50.dp, bottom = 80.dp))

        val title = compose.onNodeWithText("BANKA").getBoundsInRoot().top
        assertTrue("$title", title in 50.dp..70.dp)
        assertButtonsEndAt(320.dp)

        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(1)
        // Right above the chart, which is now at the top of the free space.
        compose.onNodeWithText("Low").assertIsDisplayed()

        repeat(5) { list.performTouchInput { swipeUp() } }
        assertButtonsEndAt(320.dp)
        // The oldest trade is whole, and does not touch the bar, which begins 16 dp above "Buy".
        compose.onNodeWithText("10:32:01", useUnmergedTree = true).assertIsWhole()
        val gap = bounds("Buy").top - bounds("10:32:01").bottom
        assertTrue("$gap", gap in 32.dp..40.dp)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp")
    fun `the content stays clear of what covers the screen on its sides`() {
        market.setStock(BANKA)
        compose.showStock(market, contentPadding = PaddingValues(start = 200.dp, end = 100.dp))

        listOf("BANKA", "Open", "Buy").map { bounds(it).left }
            .forEach { assertTrue("$it", it in 200.dp..240.dp) }
        listOf("Previous close", "Sell").map { bounds(it).right }
            .forEach { assertTrue("$it", it in 660.dp..700.dp) }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun `on a wide screen the content stays together in the middle`() {
        market.setStock(BANKA, bids = levels(1_000 to 1), offers = levels(1_005 to 1))
        compose.showStock(market)

        listOf(
            bounds("Open").left to bounds("Previous close").right,
            bounds("Bids").left to bounds("Offers").right,
            bounds("Buy").left to bounds("Sell").right,
        ).forEach { (left, right) ->
            assertTrue("$left to $right", left >= 320.dp && right <= 960.dp)
        }
        // The free space on both sides is the same.
        assertEquals(1_280.dp, bounds("Buy").left + bounds("Sell").right)
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `loading is in the middle of the space that the bars leave free`() =
        assertInTheMiddleOfTheFreeSpace("Loading")

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `a lost connection is in the middle of the space that the bars leave free`() {
        market.downSince.value = Instant.fromEpochSeconds(0)
        assertInTheMiddleOfTheFreeSpace("No connection to the exchange")
    }

    @Test
    @Config(qualifiers = "w360dp-h2600dp")
    fun `everything that can be used has a label and at least 48 dp to touch`() = assertUsable()

    @Test
    @Config(qualifiers = "w320dp-h2600dp", fontScale = 2f)
    fun `at 200 percent text on a small phone, a finger still hits everything`() = assertUsable()

    private fun assertUsable() {
        market.setStock(
            code = BANKA,
            bids = levels(1_000 to 5, 995 to 4, 990 to 3, 985 to 2, 980 to 1),
            offers = levels(1_005 to 6, 1_010 to 7, 1_015 to 8, 1_020 to 9, 1_025 to 10),
        )
        compose.showStock(market)
        compose.assertControls(
            "Bid, 1,000 rupiah, 5 lots",
            "Bid, 995 rupiah, 4 lots",
            "Bid, 990 rupiah, 3 lots",
            "Bid, 985 rupiah, 2 lots",
            "Bid, 980 rupiah, 1 lot",
            "Offer, 1,005 rupiah, 6 lots",
            "Offer, 1,010 rupiah, 7 lots",
            "Offer, 1,015 rupiah, 8 lots",
            "Offer, 1,020 rupiah, 9 lots",
            "Offer, 1,025 rupiah, 10 lots",
            "Buy",
            "Sell",
        )
    }

    // The window is high enough for the whole content, so that every text is on the screen.
    @Test
    @Config(qualifiers = "w360dp-h2600dp", fontScale = 1f)
    fun `on a phone nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w360dp-h2600dp", fontScale = 1.3f)
    fun `at 130 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w360dp-h2600dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h2600dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off on a small phone`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h2600dp", fontScale = 2f)
    fun `at 200 percent text no message is cut off on a small phone`() {
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.showStock(market)
        compose.assertAllIsWhole("No connection to the exchange")

        market.downSince.value = null
        market.setStock(BANKA)
        compose.assertAllIsWhole("Loading the chart", "No bids", "No offers", "No trades yet")
    }

    /** Each text is whole and beside the others, and all but the stock's name are on one line. */
    private fun assertNothingIsCutOff() {
        val name = "Banka Company for Agricultural Machinery, Tools and Infrastructure"
        val market = FakeMarketRepository(persistentListOf(stockInfo("BANKA", name)))
        market.setStock(
            code = BANKA,
            quote = stockQuote(24_600, reference = 22_000),
            bids = levels(24_600 to 45_678, 24_575 to 1),
            offers = levels(24_625 to 123_456),
            trades = listOf(
                StockTrade(2, Price(134_575), Lots(234_567), TRADING_TIME),
                StockTrade(1, Price(24_550), Lots(1), TRADING_TIME),
            ),
        )
        val long = candle(1, open = 134_575, high = 134_575, low = 24_550, close = 24_600, 234_567)
        market.setCandles(BANKA, List(60) { long })
        compose.showStock(market)

        val texts = compose.onAllNodes(
            keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        )
        val shown = texts.fetchSemanticsNodes().indices.map { index ->
            val layout = texts[index].assertIsWhole().textLayout()
            val text = layout.layoutInput.text.text
            if (text != name) assertEquals("Lines of \"$text\"", 1, layout.lineCount)
            text
        }
        val expected = setOf(
            name, "Rp24.600", "▲ +11,82%", "Previous close", "26.400", "18.700",
            "24.600", "45.678", "24.625", "123.456", "Buy", "Sell",
            "Latest trades", "Time", "Price", "10:32:00", "24.550", "134.575", "234.567",
            "Highest 134.575", "Lowest 24.550", "10:32:10", "Close",
        )
        assertEquals(emptySet<String>(), expected - shown.toSet())
        val places = texts.fetchSemanticsNodes().map { it.boundsInRoot }
        places.forEachIndexed { index, place ->
            val covered = places.indices.filter { it > index && place.overlaps(places[it]) }
            assertEquals("Under \"${shown[index]}\"", emptyList<String>(), covered.map(shown::get))
        }
    }

    private fun assertValue(label: String, shown: String, spoken: String) {
        compose.onNodeWithText(label).assertIsDisplayed()
            .assertTextEquals(label, shown)
            .assertContentDescriptionEquals(spoken)
    }

    private fun assertButtonsEndAt(limit: Dp) = listOf("Buy", "Sell").forEach {
        val bottom = compose.onNodeWithText(it).assertIsDisplayed().getBoundsInRoot().bottom
        assertTrue("$it ends at $bottom", bottom in limit - 20.dp..limit)
    }

    /** The window is 400 dp high, and a bar covers the lower half of it. */
    private fun assertInTheMiddleOfTheFreeSpace(text: String) {
        compose.showStock(market, contentPadding = PaddingValues(bottom = 200.dp))

        val bounds = bounds(text)
        val middle = (bounds.top + bounds.bottom) / 2
        assertTrue("$middle", middle in 99.dp..101.dp)
    }

    private fun bounds(text: String): DpRect = compose.onNodeWithText(text).getBoundsInRoot()
}
