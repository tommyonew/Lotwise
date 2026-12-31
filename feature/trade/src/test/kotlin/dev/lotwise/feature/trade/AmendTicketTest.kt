package dev.lotwise.feature.trade

import android.os.Looper
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties.LiveRegion
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.FakeOrderRepository.Amended
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.data.terms
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.assertAllIsWhole
import dev.lotwise.core.ui.assertControls
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The ticket that changes an order, on the screen. The shared parts are in [TicketScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class AmendTicketTest {
    @get:Rule
    val compose = createComposeRule()

    private val market = market().apply { setPrice(1_000) }
    private val orders = FakeOrderRepository()
    private var calls = 0

    @Test
    fun `it shows the order with its filled and total lots, and changes it`() {
        orders.set(buy("A", OrderState.Partial))
        show()

        compose.onNodeWithText("Buy").assertIsDisplayed().assertHasNoClickAction()
            .assert(hasText("4 of 10 lots filled"))
        compose.onNodeWithContentDescription("4 lots of 10 lots filled").assertIsDisplayed()
        compose.onNodeWithText("Sell").assertDoesNotExist()
        compose.field("Price").assertShows("1.005")
        compose.onNodeWithText("Held by other open orders").assertTextEquals(
            "Held by other open orders",
            "Rp0",
        )
        compose.onNodeWithText("For the 6 lots that are left").assertIsDisplayed()
        val hint = "Change the price or the lots first."
        compose.onNodeWithText(hint).assertIsDisplayed()
        compose.onNodeWithText("Change order").assertIsNotEnabled().assertHeightIsAtLeast(48.dp)

        compose.field("Lots").assertShows("10").performTextReplacement("4")
        compose.onNodeWithText(
            "With 4 lots filled, this order can have 5 lots to 50.000 lots in total.",
        ).assertIsDisplayed()
        compose.onNodeWithText("For the lots that are left").assertIsDisplayed()
        compose.field("Lots").performTextReplacement("5")
        compose.onNodeWithText("For the 1 lot that is left").assertIsDisplayed()

        compose.onNodeWithText(hint).assertDoesNotExist()
        compose.onNodeWithText("Change order").assertIsEnabled().performClick()
        compose.waitForIdle()
        val amended = Amended(ClientOrderId("A"), terms(1_005, 10), 1_005, Lots(5))
        assertEquals(listOf(amended), orders.amended)
        assertEquals(1, calls)
    }

    @Test
    fun `the price follows the order, and no tap sends one that it has not shown`() =
        assertFollows("Price", "1.005" to own(1_005, 10), "1.010" to own(1_010, 10)) {
            compose.field("Lots").performTextReplacement("12")
        }

    @Test
    fun `the lots follow the order, and no tap sends any that it has not shown`() =
        assertFollows("Lots", "11" to own(1_000, 11), "12" to own(1_000, 12)) {
            compose.field("Price").performTextReplacement("1010")
        }

    /**
     * After the second change of the order, there is no new frame. So the user has tapped on the
     * number before that.
     */
    private fun assertFollows(
        field: String,
        first: Pair<String, TestOrder>,
        second: Pair<String, TestOrder>,
        typeOther: () -> Unit,
    ) {
        orders.set(own(1_000, 10))
        show()
        orders.set(first.second)
        compose.field(field).assertShows(first.first)

        typeOther()
        val tap = compose.onNodeWithText("Change order").fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action!!
        val moveCursor = compose.field(field).fetchSemanticsNode()
            .config[SemanticsActions.SetSelection].action!!
        compose.mainClock.autoAdvance = false

        orders.set(second.second)
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.scheduler.runCurrent()
        compose.runOnUiThread {
            moveCursor(1, 1, false)
            tap()
        }
        compose.mainClock.autoAdvance = true
        compose.field(field).assertShows(second.first)
        assertEquals(emptyList<Amended>(), orders.amended)

        compose.onNodeWithText("Change order").performClick()
        compose.waitForIdle()
        val shown = second.second.placed.order.terms
        val amended = Amended(ClientOrderId("A"), shown, 1_010, Lots(12))
        assertEquals(listOf(amended), orders.amended)
    }

    @Test
    fun `when the order is not changed, the ticket says why and stays`() {
        orders.set(
            TestOrder(Side.Buy, 1_000, 10, id = "other"),
            TestOrder(Side.Buy, 1_000, 10, id = "A"),
        )
        show()
        compose.field("Lots").performTextReplacement("12")
        mapOf(
            OrderAnswer.Refused(RejectReason.OutsideLimits) to "The exchange refused the change. " +
                "The price was outside the daily limits. The order is as it was.",
            OrderAnswer.FilledMeanwhile to "The order has filled further in the meantime, so it " +
                "was not changed. Check the numbers and try again.",
            OrderAnswer.ChangedMeanwhile(terms(1_005, 1_000)) to "The order has changed in the " +
                "meantime to 1.000 lots at Rp1.005, so your change was not sent. Check the " +
                "numbers and try again.",
            OrderAnswer.NotOpen to
                "The exchange could not change it, because it is no longer open.",
            OrderAnswer.NoConnection to
                "The change was not sent, because it could not be checked " +
                "without a connection. Try again in a moment.",
            OrderAnswer.Unknown to "No answer from the exchange, so the order may have changed " +
                "already. This ticket closes by itself when the change arrives. Otherwise, you " +
                "can try again.",
        ).forEach { (answer, text) ->
            orders.onAmend = { answer }
            compose.onNodeWithText("Change order").performClick()
            compose.onNodeWithText(text).assertIsDisplayed()
                .assert(expectValue(LiveRegion, LiveRegionMode.Polite))
        }

        // TalkBack gets the numbers as words.
        orders.onAmend = { OrderAnswer.ChangedMeanwhile(terms(1_005, 1_000)) }
        compose.onNodeWithText("Change order").performClick()
        compose.onNodeWithContentDescription(
            "The order has changed in the meantime to 1,000 lots at 1,005 rupiah, so your change " +
                "was not sent. Check the numbers and try again.",
        ).assertIsDisplayed().assert(expectValue(LiveRegion, LiveRegionMode.Polite))

        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.onNodeWithText(
            "No connection to the exchange. You can change the order when it is back.",
        ).assertIsDisplayed()
        // 999 lots cost 99,900,000 + 149,850. The other order leaves 98,998,500.
        compose.field("Lots").performTextReplacement("999")
        compose.onNodeWithText(
            "Not enough cash, Rp1.051.350 missing. Other open orders hold Rp1.001.500.",
        ).assertIsDisplayed()
        assertEquals(0, calls)
    }

    @Test
    fun `an order that has ended says so, and Close calls back once`() {
        orders.set(buy("A", OrderState.Partial))
        show()
        mapOf(
            OrderState.Filled to "Filled",
            OrderState.Cancelled to "Cancelled",
            OrderState.Expired to "Expired",
        ).forEach { (state, text) ->
            orders.set(buy("A", state, filled = if (state == OrderState.Filled) 10 else 4))
            compose.onNodeWithText(text).assertIsDisplayed()
                .assertTextEquals(text, "This order can no longer be changed.")
                .assert(expectValue(LiveRegion, LiveRegionMode.Polite))
        }
        compose.onNodeWithText("Buy").assert(hasText("4 of 10 lots filled"))
        compose.onNodeWithText("Change order").assertDoesNotExist()
        assertEquals(0, calls)

        val close = compose.onNodeWithText("Close").assertHeightIsAtLeast(48.dp)
        repeat(2) { close.performClick() }
        compose.waitForIdle()
        assertEquals(1, calls)
    }

    @Test
    fun `it opens with the order of the id, and another id in the same place is another ticket`() {
        orders.set(buy("A"), TestOrder(Side.Buy, 995, 20, id = "B"))
        var id by mutableStateOf("A")
        compose.setContent {
            val context = LocalContext.current
            val hilt = remember { HiltActivity(context, market, orders) }
            CompositionLocalProvider(LocalContext provides hilt) {
                LotwiseTheme { Surface { AmendTicket(ClientOrderId(id), onDone = {}) } }
            }
        }
        compose.field("Price").assertShows("1.005")
        compose.field("Lots").performTextReplacement("7")

        id = "B"
        compose.field("Price").assertShows("995")
        compose.field("Lots").assertShows("20")
    }

    @Test
    @Config(qualifiers = "w360dp-h1600dp")
    fun `everything that can be used has a label and at least 48 dp to touch`() {
        orders.set(buy("A"))
        show()
        compose.assertControls(*IN_EVERY_TICKET, "Change order")
        orders.set(buy("A", OrderState.Cancelled))
        compose.assertControls("Close")
    }

    @Test
    @Config(qualifiers = "w360dp-h1600dp")
    fun `on a phone nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w360dp-h2800dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h2800dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off on a small phone`() = assertNothingIsCutOff()

    private fun assertNothingIsCutOff() {
        orders.set(buy("other"), buy("A", OrderState.Partial))
        orders.onAmend = { OrderAnswer.ChangedMeanwhile(terms(1_005, 50_000)) }
        show()
        compose.assertAllIsWhole("4 of 10 lots filled", "Change the price or the lots first.")
        compose.field("Lots").performTextReplacement("12")
        compose.onNodeWithText("Change order").performClick()
        compose.assertAllIsWhole(
            "The order has changed in the meantime to 50.000 lots at Rp1.005, so your change was " +
                "not sent. Check the numbers and try again.",
        )
        orders.onAmend = { OrderAnswer.Unknown }
        compose.onNodeWithText("Change order").performClick()
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.assertAllIsWhole("For the 8 lots that are left", "Change order")
        compose.field("Lots").performTextReplacement("50001")
        compose.assertAllIsWhole("Held by other open orders")

        orders.set(buy("A", OrderState.Cancelled, filled = 4))
        compose.assertAllIsWhole("Cancelled", "This order can no longer be changed.", "Close")
    }

    private fun own(price: Int, lots: Int) = TestOrder(Side.Buy, price, lots, id = "A")

    private fun show() {
        val viewModel = AmendViewModel("A", SavedStateHandle(), market, orders)
        compose.setContent {
            LotwiseTheme {
                Surface { AmendTicket(ClientOrderId("A"), { calls++ }, viewModel = viewModel) }
            }
        }
    }
}
