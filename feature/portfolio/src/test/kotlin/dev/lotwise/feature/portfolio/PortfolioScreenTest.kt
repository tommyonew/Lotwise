package dev.lotwise.feature.portfolio

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceColors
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

private const val NO_CONNECTION =
    "No connection to the exchange. The values appear when it is back."

/** The amounts come from the calculations at [setTradedAccount] and in [PortfolioViewModelTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class PortfolioScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val orders = FakeOrderRepository()
    private val market = market()

    @Test
    fun `it shows the figures and the positions, each as one sentence for TalkBack`() {
        orders.setTradedAccount()
        market.setPrices()
        compose.showPortfolio(orders, market)

        assertShows("Total value, 100,057,483 rupiah", "Total value", "Rp100.057.483")
        assertShows("Available cash, 97,633,633 rupiah", "Available cash", "Rp97.633.633")
        assertShows("Held cash, 901,350 rupiah", "Held cash", "Rp901.350")
        assertShows("Realised profit, 30,323 rupiah", "Realised profit", "▲", "+Rp30.323")
        assertShows("Unrealised profit, 27,160 rupiah", "Unrealised profit", "▲", "+Rp27.160")
        assertShows(
            "BANKA, Banka Company, 7 lots at 1,050 rupiah, worth 735,000 rupiah, " +
                "profit 35,352 rupiah",
            *arrayOf("BANKA", "Banka Company", "7 lots at 1.050", "Rp735.000", "▲", "+Rp35.352"),
        )
        assertShows(
            "CACAO, Cacao Traders, 20 lots at 60 rupiah, worth 120,000 rupiah, loss 8,192 rupiah",
            *arrayOf("CACAO", "Cacao Traders", "20 lots at 60", "Rp120.000", "▼", "−Rp8.192"),
        )
        assertShows(
            "DAGAT, Dagat Shipping, 5 lots at 1,335 rupiah, worth 667,500 rupiah, profit 0 rupiah",
            *arrayOf("DAGAT", "Dagat Shipping", "5 lots at 1.335", "Rp667.500", "Rp0"),
        )
        compose.onNodeWithText("Positions").assert(isHeading())
        compose.onNodeWithText(NO_CONNECTION).assertDoesNotExist()

        // BANKA loses 100 × 700 rupiah: 35,352 − 70,000 = −34,648, and with CACAO −42,840.
        market.setPrice(BANKA, 950)

        assertShows("Total value, 99,987,483 rupiah", "Total value", "Rp99.987.483")
        assertShows("Unrealised loss, 42,840 rupiah", "Unrealised profit", "▼", "−Rp42.840")
    }

    @Test
    fun `a profit, a loss and none of both have the colours of prices`() {
        lateinit var prices: PriceColors
        orders.setTradedAccount()
        market.setPrices()
        compose.showPortfolio(orders, market) { prices = LotwiseTheme.prices }

        val expected = mapOf(
            "+Rp35.352" to prices.up,
            "−Rp8.192" to prices.down,
            "▼" to prices.down,
            "Rp0" to prices.unchanged,
        )
        assertEquals(
            expected,
            expected.mapValues {
                part(it.key).textLayout().layoutInput.style.color
            },
        )
    }

    @Test
    fun `it is loading until the account is there`() {
        market.setPrices()
        compose.showPortfolio(orders, market, PaddingValues(bottom = 400.dp))
        // Above the bar, which covers the lower half of the window.
        val bottom = compose.onNodeWithText("Loading").assertIsDisplayed().getBoundsInRoot().bottom
        assertTrue("$bottom", bottom <= 400.dp)

        orders.setTradedAccount()

        compose.onNodeWithText("Loading").assertDoesNotExist()
        compose.onNodeWithText("Total value").assertIsDisplayed()
    }

    @Test
    fun `without a price, it says why, and what is not known yet`() {
        orders.set(TestOrder(BANKA, Side.Buy, price = 1_000, lots = 1, 1_000 to 1))
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.showPortfolio(orders, market)

        compose.onNodeWithText(NO_CONNECTION).assertIsDisplayed()
        assertShows("Total value, not known yet", "Total value", "–")
        assertShows("Unrealised profit, not known yet", "Unrealised profit", "–")
        assertShows("Held cash, 0 rupiah", "Held cash", "Rp0")
        assertShows("Realised profit, 0 rupiah", "Realised profit", "Rp0")
        assertShows(
            "BANKA, Banka Company, 1 lot, price and value not known yet",
            *arrayOf("BANKA", "Banka Company", "1 lot at –", "–", "–"),
        )
    }

    @Test
    fun `without a position, it says how to get one, also without a price`() {
        // Costs 100,000 + 150 and brings 99,500 − 249, so the loss is 899.
        orders.set(
            TestOrder(BANKA, Side.Buy, price = 1_000, lots = 1, 1_000 to 1),
            TestOrder(BANKA, Side.Sell, price = 995, lots = 1, 995 to 1),
        )
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.showPortfolio(orders, market)

        compose.onNodeWithText("You do not own any stocks. Open one and buy it.")
            .assertIsDisplayed()
        assertShows("Total value, 99,999,101 rupiah", "Total value", "Rp99.999.101")
        assertShows("Realised loss, 899 rupiah", "Realised profit", "▼", "−Rp899")
        assertShows("Unrealised profit, 0 rupiah", "Unrealised profit", "Rp0")
        compose.onNodeWithText(NO_CONNECTION).assertDoesNotExist()
        compose.onAllNodesWithText("–", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a tap anywhere on a row opens its stock`() {
        orders.setTradedAccount()
        market.setPrices()
        val opened = mutableListOf<StockCode>()
        compose.showPortfolio(orders, market, onStockClick = { opened += it })

        val row = row("CACAO").assertHeightIsAtLeast(48.dp)
        val action = row.fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertEquals("open the stock", action.label)
        row.performTouchInput { click(topLeft) }
        row.performTouchInput { click(bottomRight) }

        assertEquals(listOf(CACAO, CACAO), opened)
        assertEquals(360.dp, row.getBoundsInRoot().run { right - left })
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `the bars of the app cover nothing, and the list goes on behind the one at the bottom`() {
        orders.setTradedAccount()
        market.setPrices()
        val bars = PaddingValues(start = 30.dp, top = 100.dp, end = 40.dp, bottom = 80.dp)
        compose.showPortfolio(orders, market, bars)

        val title = part("Total value").getBoundsInRoot()
        assertTrue("$title", title.top >= 100.dp && title.left == 46.dp)
        val list = compose.onNode(hasScrollToIndexAction())
        assertEquals(400.dp, list.getBoundsInRoot().bottom)

        repeat(5) { list.performTouchInput { swipeUp() } }
        val row = row("DAGAT").getBoundsInRoot()
        assertTrue("$row", row.bottom in 300.dp..320.dp && row.left == 30.dp)
        assertEquals(320.dp, row.right)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun `on a wide screen the content stays together in the middle`() {
        orders.setTradedAccount()
        market.setPrices()
        compose.showPortfolio(orders, market)

        val row = row("BANKA").getBoundsInRoot()
        assertEquals(320.dp to 960.dp, row.left to row.right)
        assertEquals(336.dp, part("Total value").getBoundsInRoot().left)
        assertEquals(944.dp, part("Rp901.350").getBoundsInRoot().right)
    }

    // The windows are high enough for the whole content, so that every text is on the screen.
    @Test
    @Config(qualifiers = "w320dp-h3000dp")
    fun `on a small phone nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w360dp-h3000dp", fontScale = 1.3f)
    fun `at 130 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w360dp-h3000dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h3000dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off on a small phone`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h3000dp", fontScale = 2f)
    fun `at 200 percent text no message is cut off on a small phone`() {
        orders.set(TestOrder(BANKA, Side.Buy, price = 1_000, lots = 1, 1_000 to 1))
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.showPortfolio(orders, market)
        compose.assertAllIsWhole(NO_CONNECTION, "1 lot at –")

        orders.setOrders(emptyList())
        compose.assertAllIsWhole("You do not own any stocks. Open one and buy it.")
    }

    /** Each text is whole and beside the others, also when all amounts have ten digits. */
    private fun assertNothingIsCutOff() {
        val name = "Banka Company for Agricultural Machinery, Tools and Infrastructure"
        val market = FakeMarketRepository(
            persistentListOf(stockInfo("BANKA", name), stockInfo("CACAO"), stockInfo("DAGAT")),
        )
        orders.set(
            // Costs 50,075,000 and brings 5,000,000,000 − 12,500,000.
            TestOrder(DAGAT, Side.Buy, price = 50, lots = 10_000, 50 to 10_000),
            TestOrder(DAGAT, Side.Sell, price = 5_000, lots = 10_000, 5_000 to 10_000),
            // Costs 2,003,000,000 and is worth half of the 2,000,000,000.
            TestOrder(BANKA, Side.Buy, price = 20_000, lots = 1_000, 20_000 to 1_000),
            // Holds 1,001,500,000 of the cash 3,034,425,000.
            TestOrder(CACAO, Side.Buy, price = 10_000, lots = 1_000),
        )
        market.setPrice(BANKA, 10_000)
        compose.showPortfolio(orders, market)

        val texts = compose.onAllNodes(
            keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        )
        val shown = texts.fetchSemanticsNodes().indices.map { index ->
            texts[index].assertIsWhole().textLayout().layoutInput.text.text
        }
        val expected = setOf(
            "Rp4.034.425.000",
            "Rp2.032.925.000",
            "Rp1.001.500.000",
            "+Rp4.937.425.000",
            "−Rp1.003.000.000",
            name,
            "1.000 lots at 10.000",
            "Rp1.000.000.000",
        )
        assertEquals(emptySet<String>(), expected - shown.toSet())
        val places = texts.fetchSemanticsNodes().map { it.boundsInRoot }
        places.forEachIndexed { index, place ->
            val covered = places.indices.filter { it > index && place.overlaps(places[it]) }
            assertEquals("Under \"${shown[index]}\"", emptyList<String>(), covered.map(shown::get))
        }
    }

    /** One element for TalkBack, which says the [sentence] and nothing else. The eye sees [texts]. */
    private fun assertShows(sentence: String, vararg texts: String) {
        val element = compose.onNodeWithContentDescription(sentence, useUnmergedTree = true)
        val parts = element.assertIsDisplayed().fetchSemanticsNode().descendants()
        val shown = parts.mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.single() }
        assertEquals(texts.toList(), shown.map { it.text })
        val isReadAgain = parts.filter {
            SemanticsProperties.HideFromAccessibility !in it.config
        }
        assertEquals("Read again", emptyList<SemanticsNode>(), isReadAgain)
    }

    private fun SemanticsNode.descendants(): List<SemanticsNode> =
        children + children.flatMap { it.descendants() }

    private fun part(text: String): SemanticsNodeInteraction =
        compose.onNodeWithText(text, useUnmergedTree = true)

    private fun row(code: String): SemanticsNodeInteraction =
        compose.onNode(hasClickAction() and hasContentDescription("$code, ", substring = true))
}
