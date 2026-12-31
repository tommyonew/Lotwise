package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.StockCandle
import dev.lotwise.core.ui.assertIsWhole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A candle is found by its lots: number 7 has 7 of them. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h2000dp-xhdpi")
class CandleChartTest {
    @get:Rule(order = 0)
    val timeZone = PhoneTimeZone()

    @get:Rule(order = 1)
    val compositions = CompositionCounter()

    @get:Rule(order = 2)
    val compose = createComposeRule()

    private val market = market()

    private val isChart = hasContentDescription("Chart of", substring = true)
    private val isValues = hasContentDescription("close", substring = true)
    private val chart get() = compose.onNode(isChart)
    private val values get() = compose.onNode(isValues)

    @Test
    fun `TalkBack reads the chart and the values of the newest candle as one sentence each`() {
        val first = candle(1, open = 10_275, high = 10_300, low = 10_250, close = 10_250)
        val second = candle(2, open = 10_000, high = 10_000, low = 9_975, close = 10_000)
        val newest = candle(59, 10_000, high = 10_050, low = 10_000, close = 10_025, lots = 1_174)
        show(listOf(first, second) + List(57) { second } + newest)

        chart.assertContentDescriptionEquals(
            "Chart of the last 10 minutes, " +
                "from 9,975 rupiah to 10,300 rupiah, now 10,025 rupiah",
        )
        values.assertContentDescriptionEquals(
            "10:41:50, open 10,000 rupiah, high 10,050 rupiah, low 10,000 rupiah, " +
                "close 10,025 rupiah, 1,174 lots",
        )
        listOf("Highest 10.300", "Lowest 9.975", "10:32:10", "10.050", "1.174").forEach {
            compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed()
        }
        // The start of the newest candle is among its values and below the drawing.
        compose.onAllNodes(hasText("10:41:50"), useUnmergedTree = true).assertCountEquals(2)
        // They change every second, and TalkBack must not talk all the time.
        listOf(chart, values).forEach { it.assert(keyNotDefined(SemanticsProperties.LiveRegion)) }
        val isReadAgain = hasAnyAncestor(isChart or isValues) and
            keyIsDefined(SemanticsProperties.Text) and
            keyNotDefined(SemanticsProperties.HideFromAccessibility)
        compose.onAllNodes(isReadAgain, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `during a horizontal drag, the values are those of the candle under the finger`() {
        show(candles(0..59))
        assertValuesOf(59)
        val place = chart.getBoundsInRoot()

        chart.performTouchInput {
            down(centerOf(10))
            moveTo(centerOf(30))
        }
        assertValuesOf(30)
        chart.performTouchInput { moveTo(centerOf(44)) }
        assertValuesOf(44)
        chart.performTouchInput { moveTo(Offset(-20f, centerY)) }
        assertValuesOf(0)
        chart.performTouchInput { moveTo(Offset(width + 20f, centerY)) }
        assertValuesOf(59)

        // Up and down does not matter any more.
        chart.performTouchInput { moveTo(centerOf(20) - Offset(0f, 300f)) }
        assertValuesOf(20)
        assertEquals(place, chart.getBoundsInRoot())

        // The finger rests while the candles move on below it.
        market.setCandles(BANKA, candles(3..62))
        assertValuesOf(23)

        chart.performTouchInput { up() }
        assertValuesOf(62)
    }

    @Test
    @Config(qualifiers = "w360dp-h600dp-xhdpi")
    fun `a vertical drag that starts on the chart scrolls the list and chooses no candle`() {
        show(candles(0..59))
        val top = chart.getBoundsInRoot().top

        chart.performTouchInput {
            down(centerOf(10))
            repeat(5) { moveBy(Offset(2f, -40f)) }
        }

        assertValuesOf(59)
        val way = top - chart.getBoundsInRoot().top
        // 200 pixels are 100 dp, and the first of them only start the scrolling.
        assertTrue("$way", way in 80.dp..100.dp)
    }

    @Test
    @Config(fontScale = 1f)
    fun `the chart never changes its height`() = assertHeightNeverChanges()

    @Test
    @Config(fontScale = 2f)
    fun `the chart never changes its height at 200 percent text`() = assertHeightNeverChanges()

    private fun assertHeightNeverChanges() {
        market.setStock(BANKA, bids = levels(1_000 to 1), trades = trades(1..1))
        // At 200% text this is the narrowest place, 230 dp for the chart.
        compose.showStock(market, Modifier.width(262.dp))

        // The rest of the screen does not wait for the candles.
        compose.onNodeWithText("Loading the chart").assertIsDisplayed()
        compose.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
            .assertCountEquals(0)
        compose.onNodeWithText("BANKA").assertIsDisplayed()
        val book = compose.onNodeWithText("Bids").assertIsDisplayed().getBoundsInRoot()

        val short = candle(0, open = 50, high = 50, low = 50, close = 50, lots = 1)
        val long =
            candle(1, 134_575, high = 134_575, low = 134_575, close = 134_575, lots = 234_567)
        market.setCandles(BANKA, List(30) { short } + List(30) { long })

        compose.onNodeWithText("Loading the chart").assertDoesNotExist()
        assertEquals(book, compose.onNodeWithText("Bids").getBoundsInRoot())
        val texts = compose.onAllNodes(
            hasAnyAncestor(isChart or isValues) and keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        )
        repeat(texts.fetchSemanticsNodes().size) { texts[it].assertIsWhole() }

        chart.performTouchInput {
            down(centerOf(40))
            moveTo(centerOf(10))
        }
        values.assert(hasContentDescription("50 rupiah, 1 lot", substring = true))
        assertEquals(book, compose.onNodeWithText("Bids").getBoundsInRoot())
    }

    @Test
    fun `candles, trades and the finger compose only what they change`() {
        val rest = setOf("StockHeaderSection", "OrderBookSection", "TradesTitle", "TradeRow")
        val chartParts = setOf("CandleChart", "ChartValues", "ChartDrawing")
        show(candles(0..59))
        // The counter sees all of them. Otherwise "not again" below would mean nothing.
        val all = compositions.runs.keys
        assertEquals(rest + chartParts, all intersect (rest + chartParts))

        compositions.reset()
        market.setCandles(BANKA, candles(1..60))
        assertValuesOf(60)
        assertEquals(chartParts, compositions.runs.keys intersect (rest + chartParts))

        compositions.reset()
        market.setStock(BANKA, bids = levels(995 to 7), trades = trades(1..2))
        compose.onNode(hasContentDescription("Bid, 995 rupiah, 7 lots")).assertIsDisplayed()
        assertEquals(
            setOf("OrderBookSection", "TradeRow"),
            compositions.runs.keys intersect (rest + chartParts),
        )

        compositions.reset()
        chart.performTouchInput {
            down(centerOf(10))
            moveTo(centerOf(30))
        }
        assertValuesOf(31)
        assertEquals(setOf("ChartValues"), compositions.runs.keys intersect (rest + chartParts))

        // The finger is still on the same candle.
        compositions.reset()
        chart.performTouchInput { moveBy(Offset(1f, 0f)) }
        compose.waitForIdle()
        assertEquals(emptyMap<String, Int>(), compositions.runs)
    }

    @Test
    fun `on a phone that reads from right to left, the time still runs from left to right`() {
        show(candles(0..59), LayoutDirection.Rtl)

        // The rest of the screen is mirrored.
        val name = compose.onNodeWithText("BANKA").getBoundsInRoot()
        val place = chart.getBoundsInRoot()
        assertEquals(place.right, name.right)
        val oldest = compose.onNodeWithText("10:32:00", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(place.left, oldest.left)
        chart.performTouchInput {
            down(centerOf(20))
            moveTo(centerOf(5))
        }
        assertValuesOf(5)
    }

    private fun show(
        candles: List<StockCandle>,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        market.setStock(BANKA, bids = levels(1_000 to 1), trades = trades(1..1))
        market.setCandles(BANKA, candles)
        compose.showStock(market, direction = direction)
    }

    private fun candles(numbers: IntRange) = numbers.map { candle(it) }

    /** The middle of the candle with this [index], when there are 60. */
    private fun TouchInjectionScope.centerOf(index: Int) =
        Offset((index + 0.5f) * width / 60, centerY)

    private fun assertValuesOf(number: Int) {
        val lots = if (number == 1) "1 lot" else "$number lots"
        values.assert(hasContentDescription("close 1,005 rupiah, $lots", substring = true))
    }
}
