package dev.lotwise.feature.trade

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.OrderState.Cancelled
import dev.lotwise.core.model.OrderState.Sending
import dev.lotwise.core.model.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Where the two lists are when orders come and go, and which rows Compose runs again. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h500dp")
class OrderListTest {
    @get:Rule(order = 0)
    val compositions = CompositionCounter()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val orders = FakeOrderRepository()

    /** Each order has its own number of lots, so that a test can tell the rows apart. */
    private val ended = (21..35).map { order(it, Cancelled) }
    private val open = (1..15).map { order(it) }
    private val list get() = compose.onNode(hasScrollToIndexAction())

    @Before
    fun show() {
        orders.set(*(ended + open).toTypedArray())
        compose.showOrders(orders)
        assertEquals("15 lots", rows().keys.first())
    }

    @Test
    fun `a new order does not move what the user reads further down, but shows at the top`() {
        val top = rows().values.first()
        list.performScrollToIndex(5)
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 20f) }
        val before = rows()
        orders.set(*(ended + open + order(16)).toTypedArray())
        assertEquals(before, rows())

        list.performScrollToIndex(0)
        orders.set(*(ended + open + order(16) + order(17)).toTypedArray())
        assertEquals("17 lots" to top, rows().entries.first().toPair())
    }

    @Test
    fun `each tab has its own place`() {
        list.performScrollToIndex(5)
        val inOpen = rows()
        compose.onNodeWithText("History").performClick()
        assertEquals("35 lots", rows().keys.first())
        list.performScrollToIndex(8)
        val inHistory = rows()

        compose.onNodeWithText("Open").performClick()
        assertEquals(inOpen, rows())
        compose.onNodeWithText("History").performClick()
        assertEquals(inHistory, rows())
        assertNotEquals(inOpen, inHistory)
    }

    @Test
    fun `a change of one order composes only its row`() {
        assertEquals(rows().size, compositions.runs["OrderItem"])
        compositions.reset()

        val filled = TestOrder(Side.Buy, 100, 14, fills = listOf(100 to 4))
        orders.set(*(ended + open.take(13) + filled + open.last()).toTypedArray())

        compose.onNodeWithText("4 of 14 lots filled", useUnmergedTree = true).assertExists()
        assertEquals(1, compositions.runs["OrderItem"])
        assertEquals(1, compositions.runs["OrderFacts"])
    }

    private fun order(lots: Int, state: OrderState = Sending) =
        TestOrder(Side.Buy, 100, lots, state = state)

    /** The lots of the rows that are there, from the top to the bottom, each with its place. */
    private fun rows(): Map<String, Float> =
        compose.onAllNodes(hasText("BANKA") and hasContentDescription("Buy ", substring = true))
            .fetchSemanticsNodes()
            // Compose keeps some rows that have left the screen, at their last place.
            .filter { it.layoutInfo.isPlaced }
            .sortedBy { it.positionInRoot.y }
            .associate { it.config[SemanticsProperties.Text][3].text to it.positionInRoot.y }
}
