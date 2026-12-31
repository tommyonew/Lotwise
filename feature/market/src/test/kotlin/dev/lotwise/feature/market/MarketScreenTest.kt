package dev.lotwise.feature.market

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.assertAllIsWhole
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

        val isRow = hasClickAction() and hasContentDescription("Banka Company", substring = true)
        // The description of the row alone, without those of the texts in it.
        compose.onNode(isRow, useUnmergedTree = true)
            .assertContentDescriptionEquals(
                "BANKA, Banka Company, 1,005 rupiah, up 0.50 percent",
            )
            .assert(
                SemanticsMatcher("a tap opens the stock") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "open the stock"
                },
            )
        // TalkBack reads the texts of a row after its description, except for the hidden ones.
        val isReadAgain = hasAnyAncestor(isRow) and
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
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)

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
    @Config(qualifiers = "w360dp-h500dp")
    fun `the bars of the app cover nothing, and the list goes on behind the one at the bottom`() {
        val codes = ('A'..'Z').map { "STOK$it" }
        val market = marketOf(*codes.toTypedArray())
        codes.forEach { market.setPrice(it, 1_005) }
        val bars = PaddingValues(start = 30.dp, top = 50.dp, end = 40.dp, bottom = 80.dp)
        compose.showMarket(market, bars)

        compose.onNodeWithText("All").assertTopPositionInRootIsEqualTo(50.dp)
            .assertLeftPositionInRootIsEqualTo(30.dp)
        compose.onNodeWithText("STOKA").assertLeftPositionInRootIsEqualTo(30.dp)
        // Beside the star, there are 4 dp of free space.
        assertEquals(316.dp, compose.star("STOKA").getBoundsInRoot().right)
        val list = compose.onNode(hasScrollToIndexAction())
        assertEquals(500.dp, list.getBoundsInRoot().bottom)

        list.performScrollToIndex(codes.lastIndex)
        val bottom = compose.onNodeWithText("STOKZ").getBoundsInRoot().bottom
        assertTrue("$bottom", bottom in 410.dp..420.dp)
        compose.onNodeWithText("All").assertTopPositionInRootIsEqualTo(50.dp)
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp")
    fun `a low window has room for two rows`() = assertTwoRowsAreVisible()

    @Test
    @Config(qualifiers = "w640dp-h360dp", fontScale = 2f)
    fun `a low window has room for two rows at 200 percent text`() = assertTwoRowsAreVisible()

    @Test
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2f)
    fun `a small phone has room for two rows at 200 percent text`() = assertTwoRowsAreVisible()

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
    fun `a message instead of rows is in the middle of the space that the bars leave free`() {
        val market = marketOf("BANKA")
        market.setPrice("BANKA", 1_005)
        val viewModel = MarketViewModel(SavedStateHandle(), market)
        var bars by mutableStateOf(PaddingValues())
        compose.setContent {
            LotwiseTheme { MarketScreen({}, contentPadding = bars, viewModel = viewModel) }
        }

        fun assertIsInTheMiddle(title: String) {
            bars = PaddingValues()
            val top = compose.onNodeWithText(title).getBoundsInRoot().top
            bars = PaddingValues(bottom = 100.dp)
            val movedUp = top - compose.onNodeWithText(title).getBoundsInRoot().top
            assertTrue("$movedUp", movedUp in 49.dp..51.dp)
        }
        compose.searchField().performTextInput("xyz")
        assertIsInTheMiddle("Nothing found")
        compose.onNodeWithText("Watchlist").performClick()
        assertIsInTheMiddle("Your watchlist is empty")
    }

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

        assertTrue(part(name).assertIsWhole(canBreakWords = true).textLayout().lineCount > 1)
        // The price stays on the line of the code, however long the name is.
        assertEquals(part("BANKA").getBoundsInRoot().top, part("24.600").getBoundsInRoot().top)
        val rightEdges = listOf("24.600", "▲ +11,82%", "64", "0,00%").map {
            assertEquals(it, 1, part(it).assertIsWhole().textLayout().lineCount)
            part(it).getBoundsInRoot().right
        }
        assertEquals("$rightEdges", 1, rightEdges.toSet().size)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h800dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off on a small phone`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w640dp-h360dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off in a low window`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h1200dp", fontScale = 2f)
    fun `at 200 percent text no message is cut off on a small phone`() {
        val market = marketOf("BANKA")
        compose.showMarket(market)
        compose.assertAllIsWhole("Loading")
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.assertAllIsWhole("No connection to the exchange")

        market.downSince.value = null
        market.setPrice("BANKA", 1_005)
        compose.searchField().performTextInput("xyz")
        compose.assertAllIsWhole("Nothing found", "Clear the search")
        compose.onNodeWithText("Watchlist").performClick()
        compose.assertAllIsWhole("Your watchlist is empty")
    }

    /** Everything above the list, and the first row with the longest price and change. */
    private fun assertNothingIsCutOff() {
        val market = FakeMarketRepository(
            persistentListOf(stockInfo("AMBRV", "Ambrovar Plantations")),
        )
        market.setPrice("AMBRV", 24_600, reference = 22_000)
        compose.showMarket(market)

        val words = listOf("All", "Watchlist", "Search", "Code or name", "Code", "Change", "Value")
        (words + listOf("AMBRV", "24.600", "▲ +11,82%")).forEach {
            assertEquals(it, 1, part(it).assertIsWhole().textLayout().lineCount)
        }
        part("Ambrovar Plantations").assertIsWhole(canBreakWords = true)

        compose.searchField().performTextInput("amb")
        listOf("Change", "Value", "Code").forEach { sort ->
            compose.onNodeWithText(sort).performClick()
            words.minus("Code or name").forEach {
                assertEquals(it, 1, part(it).assertIsWhole().textLayout().lineCount)
            }
        }
    }

    private fun assertTwoRowsAreVisible() {
        val market = marketOf("AGRIX", "BANKA", "CACAO")
        listOf("AGRIX", "BANKA", "CACAO").forEach { market.setPrice(it, 24_600, 22_000) }
        compose.showMarket(market)

        listOf("AGRIX", "BANKA").forEach {
            val row = compose.onNodeWithText(it).fetchSemanticsNode()
            assertEquals(it, row.size, row.boundsInRoot.roundToIntRect().size)
        }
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
}
