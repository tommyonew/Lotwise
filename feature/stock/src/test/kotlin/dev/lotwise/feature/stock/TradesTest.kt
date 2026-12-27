package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.StockTrade
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A trade is found by its lots: number 7 has 7 of them. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h1300dp-xhdpi")
class TradesTest {
    @get:Rule(order = 0)
    val timeZone = PhoneTimeZone()

    @get:Rule(order = 1)
    val compositions = CompositionCounter()

    @get:Rule(order = 2)
    val compose = createComposeRule()

    private val market = market()

    private val list get() = compose.onNode(hasScrollToIndexAction())

    @Test
    fun `the trades are in the order of the repository, in columns that stay in line`() {
        val trades = listOf(
            trade(1_174, price = 1_010, second = 5),
            trade(12, price = 995, second = 40),
            trade(7, price = 990, second = 40),
        )
        setTrades(trades)
        compose.showStock(market)

        assertEquals(
            listOf(
                "1,010 rupiah, 1,174 lots, 10:32:05",
                "995 rupiah, 12 lots, 10:32:40",
                "990 rupiah, 7 lots, 10:32:40",
            ),
            shownTrades().map { it.first },
        )
        compose.onNodeWithText("Latest trades").assertIsDisplayed().assert(isHeading())
        // The numbers end below the end of their name, and the times start below the start of theirs.
        listOf("1.010", "995", "990").forEach { assertEquals(it, end("Price"), end(it)) }
        listOf("12", "7").forEach { assertEquals(it, end("1.174"), end(it)) }
        assertEquals(bounds("Time").left, bounds("10:32:05").left)
        assertEquals(bounds("1.010").top, bounds("10:32:05").top)
        assertTrue(bounds("10:32:05").right < bounds("1.010").left)
        assertTrue(end("1.010") < bounds("1.174").left)
    }

    @Test
    fun `TalkBack reads a trade as one sentence`() {
        setTrades(listOf(trade(12, second = 5)))
        compose.showStock(market)

        val isTrade = hasContentDescription("10:32:05", substring = true)
        compose.onNode(isTrade, useUnmergedTree = true)
            .assertContentDescriptionEquals("1,005 rupiah, 12 lots, 10:32:05")
            .assertHasNoClickAction()
        // TalkBack reads the texts of a trade after its description, except for the hidden ones.
        val isReadAgain = hasAnyAncestor(isTrade) and
            keyIsDefined(SemanticsProperties.Text) and
            keyNotDefined(SemanticsProperties.HideFromAccessibility)
        compose.onAllNodes(isReadAgain, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `before the first trade it says that there is none`() {
        market.setStock(BANKA)
        compose.showStock(market)

        compose.onNodeWithText("BANKA").assertIsDisplayed()
        compose.onNodeWithText("Bids").assertIsDisplayed()
        compose.onNodeWithText("Latest trades").assertIsDisplayed()
        compose.onNodeWithText("No trades yet").assertIsDisplayed()
        compose.onNodeWithText("Time").assertDoesNotExist()
        val title = bounds("Latest trades")
        assertEquals(bounds("Low").left, title.left)

        setTrades(1..1)

        compose.onNodeWithText("No trades yet").assertDoesNotExist()
        compose.onNodeWithText("Time").assertIsDisplayed()
        assertEquals(1, shownTrades().size)
        assertEquals(title, bounds("Latest trades"))
    }

    @Test
    fun `after a reconnect the trades from before are there once, below the new ones`() {
        setTrades(1..3)
        compose.showStock(market)
        val before = shownTrades()
        assertEquals(3, before.size)

        market.downSince.value = Instant.fromEpochSeconds(0)
        assertEquals(before, shownTrades())

        setTrades(1..5)
        market.downSince.value = null
        val after = shownTrades().map { it.first }
        assertEquals(5, after.size)
        assertEquals(before.map { it.first }, after.drop(2))
    }

    @Test
    fun `a trade at the top edge stays where it is while new ones come in above it`() {
        setTrades(1..50)
        compose.showStock(market)
        list.performScrollToIndex(12)
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 20f) }
        compose.onNodeWithText("Latest trades").assertDoesNotExist()
        val before = shownTrades()

        setTrades(1..51)
        assertEquals(before, shownTrades())

        setTrades(1..70)
        assertEquals(before, shownTrades())
    }

    @Test
    fun `below a visible header or book, a new trade pushes the older ones down`() {
        var newest = 50
        setTrades(1..newest)
        compose.showStock(market)
        // The header, the chart, the book, and the title of the trades at the top edge.
        for (index in 0..3) {
            list.performScrollToIndex(index)
            val title = bounds("Latest trades")
            val before = shownTrades()
            assertTrue("$before", before.size > 2)

            setTrades(1..++newest)

            assertEquals(title, bounds("Latest trades"))
            val after = shownTrades()
            assertEquals(before.map { it.second }, after.map { it.second })
            assertEquals(before.map { it.first }.dropLast(1), after.map { it.first }.drop(1))
        }
    }

    @Test
    fun `a full list stays at its end when the trades there fall out of the last 100`() {
        setTrades(1..100)
        compose.showStock(market)
        list.performScrollToNode(hasContentDescription("1,005 rupiah, 1 lot, 10:32:01"))

        // All trades on the screen fall out at once, as after a long drop of the link.
        setTrades(51..150)
        assertEquals("1,005 rupiah, 51 lots, 10:32:51", shownTrades().last().first)
        compose.onNodeWithText("10:32:51").assertIsDisplayed()

        setTrades(52..151)
        assertEquals("1,005 rupiah, 52 lots, 10:32:52", shownTrades().last().first)
        compose.onNodeWithText("10:32:52").assertIsDisplayed()
    }

    // At a daily limit, one side of the book has fewer levels or none.
    @Test
    @Config(qualifiers = "w1280dp-h1600dp")
    fun `a book that loses levels does not move the trades`() {
        val bids = levels(1_000 to 1, 995 to 1, 990 to 1, 985 to 1, 980 to 1)
        val offers = levels(1_005 to 1, 1_010 to 1, 1_015 to 1, 1_020 to 1, 1_025 to 1)
        market.setStock(BANKA, bids = bids, offers = offers, trades = trades(1..3))
        // Too narrow for both sides beside each other.
        compose.showStock(market, Modifier.width(240.dp))
        val before = shownTrades()
        assertEquals(3, before.size)

        market.setStock(BANKA, bids = bids, offers = levels(1_005 to 1), trades = trades(1..3))
        assertEquals(before, shownTrades())

        market.setStock(BANKA, bids = bids, trades = trades(1..3))
        assertEquals(before, shownTrades())
    }

    @Test
    fun `a new trade composes its own row and nothing else`() {
        setTrades(1..3)
        compose.showStock(market)
        assertEquals(3, shownTrades().size)
        // The counter sees all of them. Otherwise "not again" below would mean nothing.
        val others = setOf("StockHeaderSection", "OrderBookSection", "Level")
        assertEquals(others, compositions.runs.keys intersect others)
        assertEquals(3, compositions.runs["TradeRow"])
        compositions.reset()

        setTrades(1..4)

        assertEquals(4, shownTrades().size)
        assertEquals(1, compositions.runs["TradeRow"])
        assertEquals(emptySet<String>(), compositions.runs.keys intersect others)
    }

    private fun setTrades(numbers: IntRange) = setTrades(trades(numbers))

    private fun setTrades(trades: List<StockTrade>) =
        market.setStock(BANKA, bids = levels(1_000 to 1), trades = trades)

    /** What TalkBack says for each trade on the screen, from the top on, and where the trade is. */
    private fun shownTrades(): List<Pair<String, Float>> = // Only a trade has a time.
        compose.onAllNodes(hasContentDescription(":", substring = true)).fetchSemanticsNodes()
            // Without those that the list has composed in advance.
            .filter { it.layoutInfo.isPlaced }
            .sortedBy { it.positionInRoot.y }
            .map {
                it.config[SemanticsProperties.ContentDescription].single() to it.positionInRoot.y
            }

    private fun bounds(text: String): DpRect =
        compose.onNodeWithText(text, useUnmergedTree = true).getBoundsInRoot()

    private fun end(text: String) = bounds(text).right
}
