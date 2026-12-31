package dev.lotwise.feature.trade

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.NativeKeyEvent
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyNotDefined
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.Side.Buy
import dev.lotwise.core.model.Side.Sell
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.assertIsWhole
import dev.lotwise.core.ui.textLayout
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The window is high enough for the whole ticket, unless a test is about that. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class TicketScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val market = market().apply { setPrice(1_000) }
    private val orders = FakeOrderRepository().apply { setOrders(emptyList()) }

    /** The request waits for this answer as long as the test does not give it. */
    private val answer = CompletableDeferred<OrderAnswer.ToPlace>()

    // What it shows

    /** The first two examples of SPEC.md §4.3: a new buy, while an older one still holds cash. */
    @Test
    fun `a buy shows what it costs and the cash`() {
        orders.set(TestOrder(Buy, 1_000, 10, fills = listOf(995 to 4)))
        show(Buy)
        compose.field("Lots").performTextReplacement("10")

        compose.onNodeWithText("BANKA").assert(isHeading())
            .assertTextEquals("BANKA", "Banka Company")
        assertValue("Available cash", "Rp99.000.503", "99,000,503 rupiah")
        assertValue("Held by open orders", "Rp600.900", "600,900 rupiah")
        assertValue("Value", "Rp1.000.000", "1,000,000 rupiah")
        assertValue("Fee", "Rp1.500", "1,500 rupiah")
        assertValue("Total cost", "Rp1.001.500", "1,001,500 rupiah")
        compose.onNodeWithText("You receive").assertDoesNotExist()
        compose.onNodeWithText("Buy 10 lots").assertIsEnabled()
    }

    @Test
    fun `a sell shows what it brings in and the lots of this stock`() {
        orders.set(
            TestOrder(Buy, 1_000, 200, fills = listOf(1_000 to 200)),
            TestOrder(Sell, 1_250, 1),
        )
        show(Sell, price = 1_100)
        compose.field("Lots").performTextReplacement("10")

        assertValue("Available lots", "199", "199 lots")
        assertValue("Held by open orders", "1", "1 lot")
        assertValue("Value", "Rp1.100.000", "1,100,000 rupiah")
        assertValue("Fee", "Rp2.750", "2,750 rupiah")
        assertValue("You receive", "Rp1.097.250", "1,097,250 rupiah")
        compose.onNodeWithText("Total cost").assertDoesNotExist()
        compose.onNodeWithText("Available cash").assertDoesNotExist()
        compose.onNodeWithText("Sell 10 lots").assertIsEnabled()
    }

    @Test
    fun `without a valid order there is a dash for each amount, and the button is off`() {
        show()
        compose.field("Lots").performTextReplacement("")

        listOf("Value", "Fee", "Total cost").forEach { assertValue(it, "–", "not known yet") }
        assertValue("Available cash", "Rp100.000.000", "100,000,000 rupiah")
        // The other one is the switch.
        compose.onNode(hasText("Buy") and expectValue(SemanticsProperties.Role, Role.Button))
            .assertIsNotEnabled()
    }

    @Test
    fun `the button says how many lots it buys or sells`() {
        show()
        compose.onNodeWithText("Buy 1 lot").assertIsEnabled()

        compose.field("Lots").performTextReplacement("1250")
        compose.onNodeWithText("Buy 1.250 lots").assertIsNotEnabled()
            .assertContentDescriptionEquals("Buy 1,250 lots")

        compose.onNodeWithText("Sell").performClick()
        compose.onNodeWithText("Sell 1.250 lots").assertIsNotEnabled()
            .assertContentDescriptionEquals("Sell 1,250 lots")
    }

    @Test
    fun `the switch says which side is chosen, and the price and the lots stay`() {
        show()
        compose.field("Lots").performTextReplacement("5")
        compose.onNodeWithText("Buy").assertIsSelected().assertIsEnabled()
        compose.onNodeWithText("Sell").assertIsNotSelected().performClick()

        compose.onNodeWithText("Sell").assertIsSelected()
        compose.onNodeWithText("Buy").assertIsNotSelected()
        compose.field("Price").assertShows("1.000")
        compose.field("Lots").assertShows("5")
    }

    @Test
    fun `it is loading until the quote and the account are there`() {
        val market = market()
        val orders = FakeOrderRepository()
        compose.showTicket(ticket(market = market, orders = orders))
        compose.onNodeWithText("Loading").assertIsDisplayed()
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

        market.setPrice(1_000)
        orders.setOrders(emptyList())
        compose.onNodeWithText("Loading").assertDoesNotExist()
        compose.onNodeWithText("Buy 1 lot").assertIsEnabled()
    }

    @Test
    fun `without a connection and a quote, it says that the app tries again by itself`() {
        val market = market()
        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.showTicket(ticket(market = market))

        compose.onNodeWithText("No connection to the exchange").assertIsDisplayed()
            .assert(
                hasText("The app tries again by itself. The ticket appears when it is connected."),
            )
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    // Typing

    @Test
    fun `a field shows its number with dots, and TalkBack reads it without them`() {
        show()
        compose.field("Price").performTextReplacement("1005")
        compose.field("Lots").performTextReplacement("1 234 567")

        compose.field("Price").assertShows("1.005").assertReads("1005")
        compose.field("Lots").assertShows("1.234.567").assertReads("1234567")
    }

    @Test
    fun `typing in the middle of a number leaves the cursor behind the new digit`() {
        show()
        val price = compose.field("Price")

        price.performTextInputSelection(TextRange(2))
        price.performTextInput("7")
        price.assertShows("10.700").assertCursorAt(3)
        price.performTextInput("8")
        price.assertShows("107.800").assertCursorAt(4)
    }

    @Test
    fun `what a field drops does not move the cursor`() {
        show()
        val price = compose.field("Price")

        price.performTextInputSelection(TextRange(2))
        price.performTextInput(".")
        price.assertShows("1.000").assertCursorAt(2)

        price.performTextInputSelection(TextRange.Zero)
        price.performTextInput("0")
        price.assertShows("1.000").assertCursorAt(0)
        price.performTextInput("2")
        price.assertShows("21.000").assertCursorAt(1)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `backspace takes the digit in front of the cursor, also next to a dot`() {
        show(price = 1_250)
        val price = compose.field("Price")
        price.performClick()
        price.performTextInputSelection(TextRange(2))
        price.performKeyInput { pressKey(Key.Backspace) }
        price.assertShows("150").assertCursorAt(1)

        price.performTextReplacement("1250")
        price.performTextInputSelection(TextRange(1))
        price.performKeyInput { pressKey(Key.Backspace) }
        price.assertShows("250").assertCursorAt(0)
    }

    // It would change the field without telling the ticket, and a tap would send another number.
    @Test
    fun `a keyboard cannot undo what was typed`() {
        show()
        val lots = compose.field("Lots")
        lots.performClick()
        lots.performTextReplacement("12")
        lots.performTextReplacement("345")

        listOf(NativeKeyEvent.KEYCODE_Z, NativeKeyEvent.KEYCODE_Y).forEach { keyCode ->
            lots.performKeyPress(KeyEvent(Shortcut(keyCode)))
            lots.assertShows("345")
            compose.onNodeWithText("Buy 345 lots").assertIsEnabled()
        }
    }

    /**
     * On a busy main thread, a frame can still draw the state after the first digit when the second
     * one is typed already. Here, a stopped lifecycle holds the next state back.
     */
    @Test
    fun `a digit that is typed before the last one is drawn stays`() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        val ticket = ticket()
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                LotwiseTheme { OrderTicket(BANKA, Buy, null, {}, viewModel = ticket) }
            }
        }
        val lots = compose.field("Lots")
        lots.performTextReplacement("")
        val type = lots.action(SemanticsActions.InsertTextAtCursor)
        compose.mainClock.autoAdvance = false

        type(AnnotatedString("1"))
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.scheduler.runCurrent()
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        type(AnnotatedString("2"))
        compose.mainClock.advanceTimeByFrame()
        type(AnnotatedString("3"))
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        compose.mainClock.autoAdvance = true

        lots.assertShows("123").assertCursorAt(3)
        compose.onNodeWithText("Buy 123 lots").assertIsEnabled()
    }

    @Test
    fun `a touch puts the cursor between the digits that are there`() {
        show()
        val price = compose.field("Price")

        price.performTouchInput { click(centerRight - Offset(4f, 0f)) }
        price.assertCursorAt(4)
        price.performTouchInput { click(centerLeft + Offset(4f, 0f)) }
        price.assertCursorAt(0)
    }

    // Buttons

    @Test
    fun `the step buttons change the number between them`() {
        show(price = 1_245)
        val priceUp = compose.onNodeWithContentDescription("Price one step up")
        val priceDown = compose.onNodeWithContentDescription("Price one step down")
        val lotsUp = compose.onNodeWithContentDescription("One lot more")
        val lotsDown = compose.onNodeWithContentDescription("One lot less").assertIsNotEnabled()

        priceUp.performClick()
        compose.field("Price").assertShows("1.250").assertCursorAt(4)
        priceUp.assertIsNotEnabled()
        priceDown.performClick()
        priceDown.performClick()
        compose.field("Price").assertShows("1.240")
        compose.field("Lots").assertShows("1")

        lotsUp.performClick()
        lotsUp.performClick()
        lotsDown.performClick()
        compose.field("Lots").assertShows("2")
        compose.field("Price").assertShows("1.240")
    }

    @Test
    fun `the percent buttons set the lots`() {
        show(price = 1_005)

        listOf(25 to "248", 50 to "496", 75 to "744", 100 to "993").forEach { (percent, lots) ->
            compose.onNodeWithText("$percent%").assertIsEnabled()
                .assertContentDescriptionEquals(
                    "$percent percent of the most lots that are possible",
                )
                .performClick()
            compose.field("Lots").assertShows(lots)
        }

        compose.field("Price").performTextReplacement("")
        compose.onNodeWithText("100%").assertIsNotEnabled()
    }

    // The number of the button is then the one that the ticket had shown last.
    @Test
    fun `a button right after typing sets the number that the field shows`() {
        show(price = 1_005)
        compose.onNodeWithText("25%").performClick()

        val typePrice = compose.field("Price").action(SemanticsActions.SetText)
        val priceDown = compose.onNodeWithContentDescription("Price one step down")
            .action(SemanticsActions.OnClick)
        val typeLots = compose.field("Lots").action(SemanticsActions.SetText)
        val percent = compose.onNodeWithText("25%").action(SemanticsActions.OnClick)
        compose.runOnUiThread {
            typePrice(AnnotatedString("1010"))
            priceDown()
            typeLots(AnnotatedString("7"))
            percent()
        }

        compose.field("Price").assertShows("1.005")
        compose.field("Lots").assertShows("248")
        compose.onNodeWithText("Buy 248 lots").assertIsEnabled()
    }

    // Problems

    @Test
    fun `the problems of the price are under the price`() {
        show()
        compose.field("Price").performTextReplacement("1303")

        val step = "The nearest valid prices are 1.300 and 1.305."
        val limits = "Only prices from 850 to 1.250 are allowed today."
        assertUnder("Price", step, limits)
        compose.field("Price").assertError(
            "The nearest valid prices are 1,300 rupiah and 1,305 rupiah. " +
                "Only prices from 850 rupiah to 1,250 rupiah are allowed today.",
        )
        compose.field("Lots").assert(keyNotDefined(SemanticsProperties.Error))
        compose.onNodeWithText("Buy 1 lot").assertIsNotEnabled()

        compose.field("Price").performTextReplacement("1000")
        compose.onNodeWithText(step).assertDoesNotExist()
        compose.onNodeWithText(limits).assertDoesNotExist()
        compose.field("Price").assert(keyNotDefined(SemanticsProperties.Error))
        compose.onNodeWithText("Buy 1 lot").assertIsEnabled()
    }

    @Test
    fun `the problems of the lots of a buy are under the lots`() {
        show()
        compose.field("Lots").performTextReplacement("50001")

        // 5,000,100,000 and a fee of 7,500,150, but there are only 100,000,000.
        assertUnder(
            "Lots",
            "An order can have 1 lot to 50.000 lots.",
            "Not enough cash, Rp4.907.600.150 missing.",
        )
        compose.field("Lots").assertError(
            "An order can have 1 lot to 50,000 lots. " +
                "Not enough cash, 4,907,600,150 rupiah missing.",
        )
        compose.field("Price").assert(keyNotDefined(SemanticsProperties.Error))

        // The cost of this does not fit any number of the app.
        compose.field("Price").performTextReplacement("999999999")
        compose.field("Lots").performTextReplacement("999999999")
        assertUnder("Lots", "An order can have 1 lot to 50.000 lots.", "Not enough cash.")
    }

    @Test
    fun `a problem says what open orders hold`() {
        orders.set(
            TestOrder(Buy, 1_000, 10, fills = listOf(1_000 to 10)),
            TestOrder(Buy, 1_000, 10, fills = listOf(995 to 4), id = "partly filled"),
            TestOrder(Sell, 1_100, 4),
        )
        show()
        // 98,998,500 are left of the first order, and 97,999,003 with the second one. 979 lots cost
        // 97,900,000 + 146,850.
        compose.field("Lots").performTextReplacement("979")
        assertUnder("Lots", "Not enough cash, Rp47.847 missing. Open orders hold Rp600.900.")
        compose.field("Lots").assertError(
            "Not enough cash, 47,847 rupiah missing. Open orders hold 600,900 rupiah.",
        )

        // 10 lots of the first order and 4 of the second one, without 4 that are for sale.
        compose.onNodeWithText("Sell").performClick()
        compose.field("Lots").performTextReplacement("11")
        assertUnder("Lots", "Not enough lots, 1 lot missing. Open orders hold 4 lots.")
        compose.field("Lots").assertError(
            "Not enough lots, 1 lot missing. Open orders hold 4 lots.",
        )
    }

    @Test
    fun `without open orders, a problem does not mention them`() {
        show(Sell)
        assertUnder("Lots", "Not enough lots, 1 lot missing.")
    }

    // The button

    @Test
    fun `two clicks before the next frame place one order`() {
        orders.onPlace = { answer.await() }
        show()
        val click = compose.onNodeWithText("Buy 1 lot").action(SemanticsActions.OnClick)
        val type = compose.field("Lots").action(SemanticsActions.SetText)

        // In one go on the main thread, so there cannot be a frame in between.
        compose.runOnUiThread {
            click()
            click()
            type(AnnotatedString("7"))
        }
        compose.field("Lots").assertShows("1")
        assertEquals(listOf(OrderDraft.New(BANKA, Buy, 1_000, Lots(1))), drafts())

        compose.onNodeWithText("Buy 1 lot").assertIsNotEnabled()
        // Nothing else can be used or typed into either.
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        listOf("Buy", "Sell", "25%", "100%").forEach {
            compose.onNodeWithText(it).assertIsNotEnabled()
        }
        listOf("Price one step up", "Price one step down", "One lot more").forEach {
            compose.onNodeWithContentDescription(it).assertIsNotEnabled()
        }
    }

    @Test
    fun `it calls back once when the order is placed`() = assertCallsBackOnce(OrderAnswer.Accepted)

    @Test
    fun `it calls back once when the result is unknown`() = assertCallsBackOnce(OrderAnswer.Unknown)

    private fun assertCallsBackOnce(result: OrderAnswer.ToPlace) {
        orders.onPlace = { answer.await() }
        var calls = 0
        show(onPlaced = { calls++ })
        compose.onNodeWithText("Buy 1 lot").performClick()
        compose.waitForIdle()
        assertEquals(0, calls)

        answer.complete(result)
        compose.waitForIdle()
        assertEquals(1, calls)

        market.setPrice(1_010)
        compose.onNodeWithText("Buy 1 lot").assertIsNotEnabled()
        assertEquals(1, calls)
    }

    @Test
    fun `a finished ticket that is drawn a second time does not call back again`() {
        val ticket = ticket()
        var calls = 0
        var isShown by mutableStateOf(true)
        compose.setContent {
            LotwiseTheme {
                if (isShown) OrderTicket(BANKA, Buy, null, { calls++ }, viewModel = ticket)
            }
        }
        compose.onNodeWithText("Buy 1 lot").performClick()
        compose.waitForIdle()
        assertEquals(1, calls)

        isShown = false
        compose.onNodeWithText("Buy 1 lot").assertDoesNotExist()
        isShown = true
        compose.onNodeWithText("Buy 1 lot").assertIsNotEnabled()
        assertEquals(1, calls)
    }

    @Test
    fun `an order from before the app was killed calls back too, even without a quote`() {
        orders.onPlace = { answer.await() }
        val savedState = SavedStateHandle()
        ticket(savedState = savedState).place()
        val id = orders.placed.single().id.value
        orders.set(TestOrder(Buy, 1_000, 1, state = OrderState.Sending, id = id))

        var calls = 0
        val restored = ticket(market = market(), savedState = savedState.restored())
        compose.showTicket(restored, onPlaced = { calls++ })
        compose.waitForIdle()
        assertEquals(1, calls)
    }

    // The ticket was saved before the refusal.
    @Test
    fun `an order that was sent after a refusal calls back once after a restart`() {
        val savedState = SavedStateHandle()
        val ticket = ticket(savedState = savedState)
        val saved = savedState.restored()
        val reason = RejectReason.OutsideLimits
        orders.onPlace = { OrderAnswer.Refused(reason) }
        ticket.place()
        orders.onPlace = { answer.await() }
        ticket.place()
        val (first, second) = orders.placed.map { it.id.value }
        orders.set(
            TestOrder(Buy, 1_000, 1, state = OrderState.Rejected, id = first, reason = reason),
            TestOrder(Buy, 1_000, 1, state = OrderState.Sending, id = second),
        )

        var calls = 0
        compose.showTicket(ticket(savedState = saved), onPlaced = { calls++ })
        compose.onNodeWithText("Buy 1 lot").assertIsNotEnabled()
        compose.onNodeWithText("The exchange refused", substring = true).assertDoesNotExist()
        assertEquals(1, calls)
    }

    @Test
    fun `a refused order says why, and the ticket stays`() {
        var calls = 0
        show(onPlaced = { calls++ })
        val refused = "The exchange refused the order, because "
        mapOf(
            RejectReason.UnknownStock to refused + "it does not have this stock.",
            RejectReason.LotsOutOfRange to refused + "it does not take this number of lots.",
            RejectReason.OutsideLimits to
                refused + "its price was outside the daily limits when it arrived.",
            RejectReason.NeverReceived to
                "The connection broke before the order reached the exchange. You can send it again.",
        ).also { assertEquals(RejectReason.entries, it.keys.toList()) }.forEach { (reason, text) ->
            orders.onPlace = { OrderAnswer.Refused(reason) }
            compose.onNodeWithText("Buy 1 lot").assertIsEnabled().performClick()

            // TalkBack says it without being asked, because the user is waiting for the answer.
            compose.onNodeWithText(text).assertIsDisplayed()
                .assert(expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        }
        assertEquals(0, calls)

        compose.onNodeWithContentDescription("One lot more").performClick()
        compose.onNodeWithText("The connection broke", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an order that was not sent for want of a connection says so`() {
        orders.onPlace = { OrderAnswer.NoConnection }
        show()
        compose.onNodeWithText("Buy 1 lot").performClick()

        compose.onNodeWithText(
            "The order was not sent, because it could not be checked without a connection. " +
                "Try again in a moment.",
        ).assertIsDisplayed()
        compose.onNodeWithText("Buy 1 lot").assertIsEnabled()
    }

    @Test
    fun `while the link is down, the button is off and the ticket says why`() {
        show()
        val reason = "No connection to the exchange. You can place the order when it is back."
        compose.onNodeWithText(reason).assertDoesNotExist()

        market.downSince.value = Instant.fromEpochSeconds(0)
        compose.onNodeWithText("Buy 1 lot").assertIsNotEnabled()
        compose.onNodeWithText(reason).assertIsDisplayed()
            .assert(expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.field("Lots").performTextReplacement("2")

        market.downSince.value = null
        compose.onNodeWithText(reason).assertDoesNotExist()
        compose.onNodeWithText("Buy 2 lots").assertIsEnabled()
    }

    @Test
    fun `an order that was sent does not wait for the connection`() {
        orders.onPlace = { answer.await() }
        show()
        compose.onNodeWithText("Buy 1 lot").performClick()

        market.downSince.value = Instant.fromEpochSeconds(0)
        val reason = "You can place the order when it is back."
        compose.onNodeWithText(reason, substring = true).assertDoesNotExist()

        answer.complete(OrderAnswer.Unknown)
        compose.onNodeWithText(reason, substring = true).assertDoesNotExist()
        compose.onNodeWithText("Buy 1 lot").assertIsNotEnabled()
    }

    // Space

    @Test
    fun `everything that can be used has a label and is at least 48 dp`() {
        show()
        val controls = compose.onAllNodes(hasClickAction())
        // The switch, two fields, four step buttons, four percent buttons and the last one.
        controls.assertCountEquals(2 + 2 + 4 + 4 + 1)
        controls.fetchSemanticsNodes().forEachIndexed { index, node ->
            controls[index].assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            val label = node.config.getOrNull(SemanticsProperties.ContentDescription)
                ?: node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }
            assertTrue("$node", label.orEmpty().any { it.isNotBlank() })
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp-xhdpi")
    fun `on a small screen it scrolls to the button`() {
        show()
        compose.onNodeWithText("Buy 1 lot").performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, orders.placed.size)
    }

    @Test
    @Config(qualifiers = "w1280dp-h1600dp-xhdpi")
    fun `on a wide screen the ticket stays together in the middle`() {
        show()
        val button = compose.onNodeWithText("Buy 1 lot").getBoundsInRoot()
        val row = compose.onNodeWithText("Fee").getBoundsInRoot()
        assertTrue("$button", button.right - button.left <= 480.dp)
        assertEquals(1_280.dp, button.left + button.right)
        assertEquals(button.left to button.right, row.left to row.right)
    }

    @Test
    @Config(qualifiers = "w360dp-h2400dp", fontScale = 1f)
    fun `on a phone nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w360dp-h2400dp", fontScale = 1.3f)
    fun `at 130 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w360dp-h2400dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w320dp-h2400dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off on a small phone`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w280dp-h2400dp", fontScale = 1f)
    fun `in a narrow dialog nothing is cut off`() = assertNothingIsCutOff()

    @Test
    @Config(qualifiers = "w280dp-h2800dp", fontScale = 2f)
    fun `at 200 percent text nothing is cut off in a narrow dialog`() = assertNothingIsCutOff()

    /** Each text is whole, and every number is on one line. */
    private fun assertNothingIsCutOff() {
        val name = "Banka Company for Agricultural Machinery, Tools and Infrastructure"
        val market = FakeMarketRepository(persistentListOf(stockInfo("BANKA", name)))
        market.setPrice(22_000, reference = 22_000)
        // This one holds 88,000,000 and 0.15%.
        orders.set(TestOrder(Buy, 22_000, 40))
        orders.onPlace = { OrderAnswer.NoConnection }
        compose.showTicket(ticket(price = 24_600, market = market))
        compose.onNodeWithText("Buy 1 lot").performClick()
        market.downSince.value = Instant.fromEpochSeconds(0)
        assertAllIsWhole("24.600", "1", name, "Rp11.868.000", "Rp88.132.000", "Buy 1 lot")
        listOf("The order was not sent", "No connection").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }

        val percentWidths = listOf("25%", "50%", "75%", "100%").map {
            compose.onNodeWithText(it).getBoundsInRoot().run { right - left }
        }
        assertEquals("$percentWidths", 1, percentWidths.toSet().size)

        // 50,000 × 100 × 24,600, and a fee of 0.15%.
        compose.field("Lots").performTextReplacement("50000")
        assertAllIsWhole(
            "24.600",
            "50.000",
            "Rp123.000.000.000",
            "Rp184.500.000",
            "Rp123.184.500.000",
            "Not enough cash, Rp123.172.632.000 missing. Open orders hold Rp88.132.000.",
        )

        compose.field("Price").performTextReplacement("99999")
        assertAllIsWhole(
            "99.999",
            "50.000",
            "The nearest valid prices are 99.975 and 100.000.",
            "Only prices from 18.700 to 26.400 are allowed today.",
        )
    }

    private fun assertAllIsWhole(price: String, lots: String, vararg expected: String) {
        listOf("Price" to price, "Lots" to lots).forEach { (label, number) ->
            val field = compose.field(label).assertShows(number)
            val layout = field.textLayout()
            // The field has 16 dp of free space on each side of its number.
            val space = field.getBoundsInRoot().run { right - left } - 32.dp
            val width = with(compose.density) {
                (layout.getLineRight(0) - layout.getLineLeft(0)).toDp()
            }
            assertTrue("$number needs $width of $space", width <= space)
        }
        val texts = compose.onAllNodes(
            keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        )
        val shown = texts.fetchSemanticsNodes().indices.map { index ->
            // In the narrow dialog, an amount in a sentence can need two lines.
            val layout = texts[index].assertIsWhole(canBreakWords = true).textLayout()
            val text = layout.layoutInput.text.text
            if (' ' !in text) assertEquals("Lines of \"$text\"", 1, layout.lineCount)
            text
        }
        val always = setOf("BANKA", "Price", "Lots", "25%", "100%", "Held by open orders")
        assertEquals(emptySet<String>(), always + expected - shown.toSet())
    }

    private fun show(side: Side = Buy, price: Int? = 1_000, onPlaced: () -> Unit = {}) =
        compose.showTicket(ticket(side, price), onPlaced)

    private fun ticket(
        side: Side = Buy,
        price: Int? = 1_000,
        market: FakeMarketRepository = this.market,
        orders: FakeOrderRepository = this.orders,
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = TicketViewModel(BANKA.value, side, price, savedState, market, orders)

    private fun drafts() = orders.placed.map { it.draft }

    /** For actions in one go on the main thread, where no frame can come in between. */
    private fun <T : Function<Boolean>> SemanticsNodeInteraction.action(
        key: SemanticsPropertyKey<AccessibilityAction<T>>,
    ): T = checkNotNull(fetchSemanticsNode().config[key].action)

    private fun assertValue(label: String, shown: String, spoken: String) {
        compose.onNodeWithText(label).assertIsDisplayed()
            .assertTextEquals(label, shown)
            .assertContentDescriptionEquals(spoken)
    }

    /**
     * All [problems] are between this field and what comes after it. TalkBack skips them there,
     * because it reads them as the error of the field.
     */
    private fun assertUnder(label: String, vararg problems: String) {
        val top = compose.field(label).getBoundsInRoot().bottom
        val next = if (label == "Price") compose.field("Lots") else compose.onNodeWithText("25%")
        val bottom = next.getBoundsInRoot().top
        problems.forEach {
            val bounds = compose.onNodeWithText(it).assertIsDisplayed()
                .assert(keyIsDefined(SemanticsProperties.HideFromAccessibility))
                .getBoundsInRoot()
            assertTrue("$it: $bounds", bounds.top >= top && bounds.bottom <= bottom)
        }
    }

    private fun SemanticsNodeInteraction.assertError(text: String) =
        assert(expectValue(SemanticsProperties.Error, text))

    private fun SemanticsNodeInteraction.assertReads(number: String) {
        val text = fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals(number, text)
    }

    private fun SemanticsNodeInteraction.assertCursorAt(place: Int) {
        val cursor = fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]
        assertEquals(TextRange(place), cursor)
    }
}

/**
 * Ctrl and another key, as a phone sends it: without a character. Robolectric has one for every key,
 * so `performKeyInput` would only type a letter.
 */
private class Shortcut(keyCode: Int) :
    NativeKeyEvent(0, 0, ACTION_DOWN, keyCode, 0, META_CTRL_ON) {
    override fun getUnicodeChar() = 0
}
