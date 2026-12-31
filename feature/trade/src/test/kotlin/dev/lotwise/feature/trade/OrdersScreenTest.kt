package dev.lotwise.feature.trade

import android.view.MotionEvent
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_UP
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties.HideFromAccessibility
import androidx.compose.ui.semantics.SemanticsProperties.LiveRegion
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.OrderState.Filled
import dev.lotwise.core.model.OrderState.Partial
import dev.lotwise.core.model.OrderState.Rejected
import dev.lotwise.core.model.OrderState.Sending
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.assertAllIsWhole
import dev.lotwise.core.ui.assertControls
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** What the user sees of the orders, on a phone in Jakarta that speaks Indonesian. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class OrdersScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val orders = FakeOrderRepository()
    private val zoneBefore = TimeZone.getDefault()
    private val localeBefore = Locale.getDefault()

    @Before
    fun setPhone() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jakarta"))
        Locale.setDefault(Locale.forLanguageTag("id-ID"))
    }

    @After
    fun resetPhone() {
        TimeZone.setDefault(zoneBefore)
        Locale.setDefault(localeBefore)
    }

    @Test
    fun `it is loading at first, and each empty tab says what comes there`() {
        compose.showOrders(orders)
        compose.onNodeWithText("Loading").assertIsDisplayed()

        orders.setOrders(emptyList())
        compose.onNodeWithText("No open orders").assertIsDisplayed()
            .assert(hasText("To place one, open a stock and tap Buy or Sell."))
        compose.onNodeWithText("History").performClick()
        compose.onNodeWithText("No finished orders yet").assertIsDisplayed()
            .assert(
                hasText("Orders come here when they are filled, cancelled, expired or rejected."),
            )
    }

    @Test
    fun `a partly filled order shows its filled and its total lots, and is one sentence`() {
        // In Jakarta, it is the 27th already. In Indonesian, the month would be Des.
        orders.setWithTimes(Instant.parse("2026-12-26T17:02:05Z") to buy("A", Partial))
        compose.showOrders(orders)

        val time = "27 Dec, 00:02:05"
        val texts = arrayOf("BANKA", "Buy", "1.005", "4 of 10 lots filled", "Partly filled", time)
        compose.onNodeWithText("BANKA").assertIsDisplayed()
            .assertTextEquals(*texts)
            .assertContentDescriptionEquals(
                "Buy 10 lots of BANKA at 1,005 rupiah, 4 lots filled, Partly filled, $time",
            )
        // Otherwise, TalkBack reads each of them once more after the sentence.
        texts.forEach {
            compose.onNodeWithText(it, useUnmergedTree = true)
                .assert(keyIsDefined(HideFromAccessibility))
        }
    }

    @Test
    fun `every state has its text, and only an order at the exchange has buttons`() {
        compose.showOrders(orders)
        mapOf(
            Sending to "Checking with the exchange",
            OrderState.Open to "Open",
            Partial to "Partly filled",
            Filled to "Filled",
            OrderState.Cancelled to "Cancelled",
            OrderState.Expired to "Expired",
            Rejected to "Rejected",
        ).also { assertEquals(OrderState.entries, it.keys.toList()) }.forEach { (state, text) ->
            if (state == Filled) compose.onNodeWithText("History").performClick()
            val reason = if (state == Rejected) RejectReason.OutsideLimits else null
            orders.set(buy("A", state, reason = reason))

            compose.onNodeWithText("BANKA").assert(hasText(text))
            val buttons = compose.onAllNodes(
                hasClickAction() and !hasText("Open") and !hasText("History"),
            )
            buttons.assertCountEquals(if (state.isAtExchange) 2 else 0)
        }
    }

    @Test
    fun `also an order that has ended shows its filled lots, and a rejected one says why`() {
        orders.setOrders(emptyList())
        compose.showOrders(orders)
        compose.onNodeWithText("History").performClick()
        listOf(OrderState.Cancelled, OrderState.Expired).forEach {
            orders.set(buy("A", it, filled = 4))
            compose.onNodeWithText("BANKA").assert(hasText("4 of 10 lots filled"))
            orders.set(buy("A", it))
            compose.onNodeWithText("BANKA").assert(hasText("10 lots"))
        }
        mapOf(
            RejectReason.UnknownStock to "The exchange does not have this stock.",
            RejectReason.LotsOutOfRange to "The exchange does not take this number of lots.",
            RejectReason.OutsideLimits to "The price was outside the daily limits.",
            RejectReason.NeverReceived to "The order never reached the exchange.",
        ).also { assertEquals(RejectReason.entries, it.keys.toList()) }.forEach { (reason, text) ->
            orders.set(buy("A", Rejected, reason = reason))
            compose.onNodeWithText("BANKA").assert(hasText("10 lots")).assert(hasText(text))
                .assertContentDescriptionEquals(
                    "Buy 10 lots of BANKA at 1,005 rupiah, Rejected, 1 Jan, 07:00:00, $text",
                )
        }
    }

    @Test
    fun `the buttons name their order, and Change tells the app which one`() {
        orders.set(
            buy("position", Filled),
            TestOrder(Side.Sell, 1_010, 1, id = "sell"),
            buy("buy"),
        )
        val amended = mutableListOf<ClientOrderId>()
        compose.showOrders(orders, onAmend = { amended += it })

        listOf("buy 10 lots" to "buy", "sell 1 lot" to "sell").forEach { (text, id) ->
            compose.onNodeWithContentDescription("Cancel the order to $text of BANKA")
                .assertIsEnabled().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            compose.onNodeWithContentDescription("Change the order to $text of BANKA")
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
            compose.runOnIdle { assertEquals(ClientOrderId(id), amended.last()) }
        }
        compose.onNodeWithText("Cancel this order?").assertDoesNotExist()
    }

    @Test
    fun `the question names the order, and Keep order, back and a tap outside send nothing`() {
        orders.set(buy("A"))
        compose.showOrders(orders)
        listOf(
            { compose.onNodeWithText("Keep order").assertHeightIsAtLeast(48.dp).performClick() },
            {
                val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
                compose.runOnUiThread { dialog.onBackPressedDispatcher.onBackPressed() }
            },
            {
                compose.runOnUiThread {
                    listOf(ACTION_DOWN, ACTION_UP).forEach {
                        val touch = MotionEvent.obtain(0, 0, it, -9f, -9f, 0)
                        ShadowDialog.getLatestDialog().dispatchTouchEvent(touch)
                    }
                }
            },
        ).forEach { keep ->
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Cancel this order?").assertIsDisplayed()
            compose.onNodeWithText("This ends your order to buy 10 lots of BANKA at Rp1.005.")
                .assertIsDisplayed()
                .assertContentDescriptionEquals(
                    "This ends your order to buy 10 lots of BANKA at 1,005 rupiah.",
                )
            keep()
            compose.onNodeWithText("Cancel this order?").assertDoesNotExist()
        }
        assertEquals(emptyList<ClientOrderId>(), orders.cancelled)
        compose.onNodeWithText("Cancel").assertIsEnabled()
    }

    @Test
    fun `the question says what stays, and closes by itself when the order is filled`() {
        orders.set(buy("A"))
        compose.showOrders(orders)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("filled and", substring = true).assertDoesNotExist()

        orders.set(buy("A", Partial, filled = 1))
        compose.onNodeWithText("1 lot is filled and stays as it is.").assertIsDisplayed()
        orders.set(buy("A", Partial))
        compose.onNodeWithText("4 lots are filled and stay as they are.").assertIsDisplayed()

        orders.set(buy("A", Filled))
        compose.onNodeWithText("Cancel this order?").assertDoesNotExist()
        assertEquals(emptyList<ClientOrderId>(), orders.cancelled)
    }

    @Test
    fun `the row says Cancelling, or what to do when the answer is not the end`() {
        orders.set(buy("A"))
        compose.showOrders(orders)
        fun cancel() {
            compose.onNodeWithText("Cancel").assertIsEnabled().performClick()
            compose.onNodeWithText("Cancel order").assertHeightIsAtLeast(48.dp).performClick()
            compose.onNodeWithText("Cancel this order?").assertDoesNotExist()
        }
        mapOf(
            OrderAnswer.Unknown to "No answer from the exchange. If the order is still open when " +
                "the connection is back, cancel it again.",
            OrderAnswer.NotOpen to
                "The exchange could not cancel it, because it is no longer open.",
        ).forEach { (answer, message) ->
            orders.onCancel = { answer }
            cancel()
            compose.onNodeWithText("BANKA").assert(hasText("Open"))
            compose.onNodeWithText("Change").assertIsEnabled()
            // Nothing else speaks without being asked.
            compose.onNode(keyIsDefined(LiveRegion)).assertTextEquals(message)
                .assert(expectValue(LiveRegion, LiveRegionMode.Polite))
        }

        orders.onCancel = { OrderAnswer.Accepted }
        cancel()
        compose.onNodeWithText("BANKA").assert(hasText("Cancelling")).assert(!hasText("Open"))
        compose.onNodeWithText("Change").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertIsNotEnabled()
        compose.onNode(keyIsDefined(LiveRegion)).assertDoesNotExist()
        assertEquals(List(3) { ClientOrderId("A") }, orders.cancelled)
    }

    @Test
    fun `everything that can be used has a label and at least 48 dp to touch`() = assertUsable()

    @Test
    @Config(qualifiers = "w320dp-h1600dp", fontScale = 2f)
    fun `at 200 percent text on a small phone, a finger still hits everything`() = assertUsable()

    private fun assertUsable() {
        orders.set(buy("bought", Filled), TestOrder(Side.Sell, 1_010, 1, id = "sell"), buy("buy"))
        compose.showOrders(orders)
        val screen = arrayOf(
            "Open",
            "History",
            "Change the order to buy 10 lots of BANKA",
            "Cancel the order to buy 10 lots of BANKA",
            "Change the order to sell 1 lot of BANKA",
            "Cancel the order to sell 1 lot of BANKA",
        )
        compose.assertControls(*screen)
        compose.onNodeWithContentDescription("Cancel the order to sell 1 lot of BANKA")
            .performClick()
        compose.assertControls(*screen, "Cancel order", "Keep order")
        compose.onNodeWithText("Keep order").performClick()
        compose.onNodeWithText("History").performClick()
        // An order that has ended has nothing to tap.
        compose.assertControls("Open", "History")
    }

    // Space

    @Test
    @Config(qualifiers = "w360dp-h500dp")
    fun `the bars of the app cover nothing, and the list goes on behind the one at the bottom`() {
        fun assertInTheMiddle(message: String, top: Dp) {
            val bounds = compose.onNodeWithText(message).getBoundsInRoot()
            val middle = (bounds.top + bounds.bottom) / 2
            assertTrue("$middle", middle in (top + 419.dp) / 2..(top + 421.dp) / 2)
        }
        compose.showOrders(orders, PaddingValues(start = 30.dp, top = 50.dp, bottom = 80.dp))
        assertInTheMiddle("Loading", top = 50.dp)
        orders.set(*Array(9) { buy("$it", Sending) })

        val list = compose.onNode(hasScrollToIndexAction())
        assertEquals(500.dp, list.getBoundsInRoot().bottom)
        list.performScrollToIndex(8)
        val rows = compose.onAllNodes(hasText("BANKA"))
        val last = rows[rows.fetchSemanticsNodes().lastIndex].getBoundsInRoot()
        assertTrue("$last", last.bottom in 400.dp..420.dp && last.left >= 30.dp)
        compose.onNodeWithText("History").assertTopPositionInRootIsEqualTo(50.dp).performClick()
        // The tabs are 48 dp high.
        assertInTheMiddle("No finished orders yet", top = 98.dp)
    }

    @Test
    @Config(qualifiers = "w320dp-h400dp", fontScale = 2f)
    fun `in a low window the question scrolls between its title and its buttons`() {
        orders.set(buy("A", Partial))
        compose.showOrders(orders)
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Cancel order").assertIsDisplayed()
        compose.onNodeWithText("Keep order").assertIsDisplayed()
        compose.onNodeWithText("4 lots are filled and stay as they are.").performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h1600dp")
    fun `on a phone nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w360dp-h2400dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h2400dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off on a small phone`() = assertNothingIsCutOff()

    private fun assertNothingIsCutOff() {
        orders.set(
            buy("bought", Filled),
            buy("rejected", Rejected, reason = RejectReason.LotsOutOfRange),
            buy("sending", Sending),
            buy("open", Partial),
        )
        orders.onCancel = { OrderAnswer.Unknown }
        compose.showOrders(orders)
        compose.onNodeWithText("Cancel").performClick()
        compose.assertAllIsWhole(
            "Cancel this order?",
            "4 lots are filled and stay as they are.",
            "Cancel order",
            "Keep order",
        )
        compose.onNodeWithText("Cancel order").performClick()
        compose.assertAllIsWhole(
            "Checking with the exchange",
            "4 of 10 lots filled",
            "Change",
            "Cancel",
        )
        compose.onNodeWithText("History").performClick()
        compose.assertAllIsWhole("Rejected", "The exchange does not take this number of lots.")

        orders.setOrders(emptyList())
        compose.assertAllIsWhole("No finished orders yet")
        compose.onNodeWithText("Open").performClick()
        compose.assertAllIsWhole("No open orders")
    }
}
