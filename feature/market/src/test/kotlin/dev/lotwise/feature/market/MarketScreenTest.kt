package dev.lotwise.feature.market

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.model.StockCode
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class MarketScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a row shows code, name, price and signed change`() {
        val market = marketOf("BANKA", "CACAO")
        market.setPrice("BANKA", 1_005)
        market.setPrice("CACAO", 995)
        compose.showMarket(market)

        listOf("BANKA", "BANKA Company", "1.005", "▲ +0,50%").forEach {
            part(it).assertIsDisplayed()
        }
        listOf("CACAO", "CACAO Company", "995", "▼ \u22120,50%").forEach {
            part(it).assertIsDisplayed()
        }
    }

    @Test
    fun `TalkBack reads a row as one sentence and says what a tap does`() {
        val market = FakeMarketRepository(persistentListOf(stockInfo("BANKA", "Banka Company")))
        market.setPrice("BANKA", 1_005)
        compose.showMarket(market)

        // The description of the row alone, without those of the texts in it.
        compose.onNode(hasClickAction(), useUnmergedTree = true)
            .assertContentDescriptionEquals(
                "BANKA, Banka Company, 1,005 rupiah, up 0.50 percent",
            )
            .assert(
                SemanticsMatcher("a tap opens the stock") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "open the stock"
                },
            )
        // TalkBack reads the texts of a row after its description, except for the hidden ones.
        val isReadAgain = hasAnyAncestor(hasClickAction()) and
            keyIsDefined(SemanticsProperties.Text) and
            keyNotDefined(SemanticsProperties.HideFromAccessibility)
        compose.onAllNodes(isReadAgain, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a tap on a row calls back with its stock`() {
        val market = marketOf("BANKA", "CACAO")
        market.setPrice("BANKA", 1_005)
        market.setPrice("CACAO", 995)
        val tapped = mutableListOf<StockCode>()
        compose.showMarket(market) { tapped += it }

        compose.onNodeWithText("CACAO").assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(listOf(StockCode("CACAO")), tapped)
    }

    @Test
    fun `it is loading until the first price comes`() {
        val market = marketOf("BANKA")
        compose.showMarket(market)

        compose.onNodeWithText("Loading").assertIsDisplayed()
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

        market.setPrice("BANKA", 1_005)

        compose.onNodeWithText("BANKA").assertIsDisplayed()
        compose.onNodeWithText("Loading").assertDoesNotExist()
    }

    @Test
    fun `without a connection and a price, it says that the app tries again by itself`() {
        val market = marketOf("BANKA")
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.showMarket(market)

        compose.onNodeWithText("No connection to the exchange").assertIsDisplayed()
            .assert(
                hasText("The app tries again by itself. The prices appear when it is connected."),
            )
            // TalkBack says it without being asked, because the user is waiting for the prices.
            .assert(expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun `a market without stocks says so`() {
        compose.showMarket(marketWithoutStocks())

        compose.onNodeWithText("No stocks").assertIsDisplayed()
            .assert(hasText("There is nothing to trade on the exchange at the moment."))
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `the list scrolls behind the bars, and its ends stay clear of them`() {
        val codes = ('A'..'Z').map { "STOK$it" }
        val market = marketOf(*codes.toTypedArray())
        codes.forEach { market.setPrice(it, 1_005) }
        compose.showMarket(market, PaddingValues(top = 50.dp, bottom = 80.dp))

        compose.onNodeWithText("STOKA").assertTopPositionInRootIsEqualTo(50.dp)

        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(1)
        // Right above the second row, which is now at the top of the free space.
        compose.onNodeWithText("STOKA").assertIsDisplayed()

        list.performScrollToIndex(codes.lastIndex)
        val bottom = compose.onNodeWithText("STOKZ").getBoundsInRoot().bottom
        assertTrue("$bottom", bottom in 310.dp..320.dp)
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `loading is in the middle of the space that the bars leave free`() =
        assertInTheMiddleOfTheFreeSpace(marketOf("BANKA"), "Loading")

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `a lost connection is in the middle of the space that the bars leave free`() {
        val market = marketOf("BANKA")
        market.downSince.value = Instant.fromEpochSeconds(0)
        assertInTheMiddleOfTheFreeSpace(market, "No connection to the exchange")
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `a market without stocks is in the middle of the space that the bars leave free`() =
        assertInTheMiddleOfTheFreeSpace(marketWithoutStocks(), "No stocks")

    @Test
    @Config(qualifiers = "w360dp-h800dp", fontScale = 2f)
    fun `at 200 percent text a long name wraps, and the prices stay whole at the right edge`() {
        val name = "Banka Company for Agricultural Machinery, Tools and Infrastructure"
        val market = FakeMarketRepository(
            persistentListOf(stockInfo("BANKA", name), stockInfo("CACAO", "Cacao")),
        )
        market.setPrice("BANKA", 24_600, reference = 22_000)
        market.setPrice("CACAO", 64, reference = 64)
        compose.showMarket(market)

        assertTrue(part(name).assertIsWhole().textLayout().lineCount > 1)
        // The price stays on the line of the code, however long the name is.
        assertEquals(part("BANKA").getBoundsInRoot().top, part("24.600").getBoundsInRoot().top)
        val rightEdges = listOf("24.600", "▲ +11,82%", "64", "0,00%").map {
            assertEquals(it, 1, part(it).assertIsWhole().textLayout().lineCount)
            part(it).getBoundsInRoot().right
        }
        assertEquals("$rightEdges", 1, rightEdges.toSet().size)
    }

    /** The window is 400 dp high, and a bar covers the lower half of it. */
    private fun assertInTheMiddleOfTheFreeSpace(market: MarketRepository, text: String) {
        compose.showMarket(market, PaddingValues(bottom = 200.dp))

        val bounds = compose.onNodeWithText(text).getBoundsInRoot()
        val middle = (bounds.top + bounds.bottom) / 2
        assertTrue("$middle", middle in 99.dp..101.dp)
    }

    /** One text of a row, which is a single element for TalkBack. */
    private fun part(text: String) = compose.onNodeWithText(text, useUnmergedTree = true)

    /** The text is complete, it fits into its element, and all of that is on the screen. */
    private fun SemanticsNodeInteraction.assertIsWhole(): SemanticsNodeInteraction {
        val layout = textLayout()
        val text = layout.layoutInput.text
        val lastLine = layout.lineCount - 1
        assertEquals(
            "End of \"$text\"",
            text.length,
            layout.getLineEnd(lastLine, visibleEnd = true),
        )
        // Not hasVisualOverflow: for a short text with free space beside it, that is true as well.
        val width = (0..lastLine).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
        val height = layout.getLineBottom(lastLine)
        // One pixel more, because the size of an element is rounded to whole pixels.
        assertTrue("\"$text\" is too wide", width <= layout.size.width + 1)
        assertTrue("\"$text\" is too high", height <= layout.size.height + 1)
        val node = fetchSemanticsNode()
        assertEquals("On screen: \"$text\"", node.size, node.boundsInRoot.roundToIntRect().size)
        return this
    }
}
