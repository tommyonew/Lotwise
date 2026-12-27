package dev.lotwise.feature.market

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Where the list is when its order changes. It starts from A to Z, sorted by change. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h600dp")
class MarketScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private val market = marketFromAToZ()
    private val oldOrder = market.stocks.map { it.code.value }

    /** After [moveLastToTop]. */
    private val newOrder = listOf(oldOrder.last()) + oldOrder.dropLast(1)

    private val list get() = compose.onNode(hasScrollToIndexAction())

    @Before
    fun show() {
        market.setStars(*oldOrder.toTypedArray())
        compose.showMarket(market)
        compose.onNodeWithText("Change").performClick()
        assertEquals(oldOrder.take(compose.rows().size), compose.rows().keys.toList())
    }

    @Test
    fun `a new order leaves the list at the same place`() {
        list.performScrollToIndex(5)
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 20f) }
        val before = compose.rows()

        moveLastToTop()

        val after = compose.rows()
        assertEquals(before.values.toList(), after.values.toList())
        val first = oldOrder.indexOf(before.keys.first())
        assertEquals(newOrder.drop(first).take(before.size), after.keys.toList())
    }

    @Test
    fun `at the top, a new first row is visible at once`() {
        val top = compose.rows().getValue("STOKA")

        moveLastToTop()

        assertEquals("STOKZ" to top, compose.rows().entries.first().toPair())
    }

    @Test
    fun `another tab, search, sort or direction starts at the top`() {
        val top = compose.rows().getValue("STOKA")

        fun assertStartsAtTop(first: String, choose: () -> Unit) {
            list.performScrollToIndex(12)
            assertNotEquals(first, compose.rows().keys.first())
            choose()
            assertEquals(first to top, compose.rows().entries.first().toPair())
        }
        assertStartsAtTop("STOKZ") { compose.onNodeWithText("Change").performClick() }
        assertStartsAtTop("STOKA") { compose.onNodeWithText("Value").performClick() }
        assertStartsAtTop("STOKA") { compose.onNodeWithText("Watchlist").performClick() }
        assertStartsAtTop("STOKA") { compose.searchField().performTextInput("s") }
        assertStartsAtTop("STOKA") {
            compose.onNodeWithContentDescription("Clear the search").performClick()
        }
        assertStartsAtTop("STOKA") { compose.onNodeWithText("All").performClick() }
    }

    @Test
    fun `new prices do not stop a list that is still moving`() {
        val undisturbed = placeAfterSwipe(oldOrder) {}

        list.performScrollToIndex(0)
        val disturbed = placeAfterSwipe(newOrder) {
            market.setPrice("STOKA", 1_205)
            compose.mainClock.advanceTimeByFrame()
            moveLastToTop()
        }

        assertEquals(undisturbed, disturbed)
    }

    @Test
    fun `while a finger scrolls, no row takes the place of another one`() {
        list.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, -20f)) }
        }
        val before = compose.rows()

        moveLastToTop()
        assertEquals(before, compose.rows())

        list.performTouchInput {
            // Without this pause, the list would go on moving.
            advanceEventTime(1_000)
            up()
        }
        val first = oldOrder.indexOf(before.keys.first())
        assertEquals(newOrder[first], compose.rows().keys.first())
    }

    private fun moveLastToTop() = market.setPrice("STOKZ", 1_250)

    /** The index of the first row and its place, after a swipe with [whileMoving] in between. */
    private fun placeAfterSwipe(order: List<String>, whileMoving: () -> Unit): Pair<Int, Float> {
        compose.mainClock.autoAdvance = false
        list.performTouchInput { swipeUp(durationMillis = 100) }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        val before = compose.rows()
        whileMoving()
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        assertNotEquals(before, compose.rows())
        compose.mainClock.autoAdvance = true
        val (code, top) = compose.rows().entries.first()
        return order.indexOf(code) to top
    }
}
