package dev.lotwise.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.data.PlacedOrder
import dev.lotwise.core.data.PriceLevel
import dev.lotwise.core.data.StockBook
import dev.lotwise.core.data.StockCandle
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.data.stockDetails
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.exchange.STOCKS
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Fill
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.assertAllIsWhole
import dev.lotwise.core.ui.assertControls
import dev.lotwise.core.ui.assertIsWhole
import java.time.Duration
import java.util.TimeZone
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The real activity and the real screens, with a market and orders that do not move. */
@OptIn(ExperimentalTestApi::class)
abstract class AppShellCases {
    private val work = WatchedWork()

    private val fakeMarket =
        FakeMarketRepository(STOCKS.map { stockInfo(it.code.value, it.name) }.toImmutableList())
            .apply { setPrices() }

    private val fakeOrders = FakeOrderRepository().apply { setOrders(emptyList()) }

    // The app gets these two.

    protected val market: MarketRepository = WatchedMarket(fakeMarket, work)

    protected val orders: OrderRepository = WatchedOrders(fakeOrders, work)

    @Test
    fun `a tapped price opens one ticket to buy at that price`() = appTest(PHONE) {
        openStock("AMBRV")
        val bid = onNodeWithContentDescription("Bid, 1,065 rupiah, 20 lots").performScrollTo()
        // Two taps before anything can be drawn.
        bid.clickTwice()
        onNode(ticketTitled("New order")).assertIsDisplayed()
        onNode(field("Price")).assertInput("1065")
        onNodeWithText("Buy 1 lot").assertExists()

        back()
        onNode(isDialog()).assertDoesNotExist()
        onNodeWithContentDescription("Back").clickTwice()
        row("AMBRV").assertIsDisplayed()
        onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    @Test
    fun `the button Sell opens a ticket to sell at the last price`() = appTest(PHONE) {
        openStock("AMBRV")
        onNodeWithText("Sell").performClick()
        onNode(field("Price")).assertInput("1075")
        onNodeWithText("Sell 1 lot").assertExists()
    }

    @Test
    fun `a ticket that opens again starts from the beginning`() = appTest(PHONE) {
        openStock("AMBRV")
        onNodeWithText("Buy").performClick()
        onNode(field("Lots")).performTextReplacement("25")
        back()
        onNodeWithText("Buy").performClick()
        onNodeWithText("Buy 1 lot").assertExists()
    }

    @Test
    fun `under 600 dp there is a bottom bar, and the ticket is a sheet`() =
        appTest("w599dp-h800dp") {
            val tabs = TABS.map { tab(it).getBoundsInRoot() }
            assertEquals(1, tabs.map { it.top }.distinct().size)
            assertEquals(800.dp, tabs.first().bottom)

            openStock("AMBRV")
            onNodeWithText("Buy").performClick()
            onNodeWithContentDescription("Close sheet").performTouchInput { click(topCenter) }
            onNode(isDialog()).assertDoesNotExist()

            onNodeWithText("Buy").performClick()
            onNode(ticketTitled("New order")).performTouchInput { swipeDown() }
            onNode(isDialog()).assertDoesNotExist()
            onNodeWithContentDescription("Back").assertIsDisplayed()
        }

    @Test
    fun `from 600 dp on there is a rail, and the ticket is a dialog`() = appTest("w600dp-h800dp") {
        val tabs = TABS.map { tab(it).getBoundsInRoot() }
        assertEquals(1, tabs.map { it.left }.distinct().size)
        assertTrue(tabs[0].bottom <= tabs[1].top && tabs[1].bottom <= tabs[2].top)

        openStock("AMBRV")
        onNodeWithText("Buy").performClick()
        onNodeWithContentDescription("Close sheet").assertDoesNotExist()
        onNode(ticketTitled("New order")).assertWidthIsEqualTo(480.dp)
        onNode(isDialog()).performTouchInput { click(topLeft) }
        onNode(isDialog()).assertDoesNotExist()
        onNodeWithContentDescription("Back").assertIsDisplayed()
    }

    @Test
    fun `what is typed in a ticket stays when the window gets wider or smaller`() = appTest(PHONE) {
        // Android does not always make a new activity for it.
        val window = TestWindow(width = 599.dp)
        runOnUiThread { activity!!.showAppIn(window) }
        openStock("AMBRV")
        onNodeWithText("Buy").performClick()
        onNode(field("Lots")).performTextReplacement("25")
        window.width = 600.dp
        onNodeWithContentDescription("Close sheet").assertDoesNotExist()
        onNodeWithText("Buy 25 lots").assertExists()
        window.width = 599.dp
        onNodeWithContentDescription("Close sheet").assertExists()
        onNodeWithText("Buy 25 lots").assertExists()
    }

    @Test
    fun `a new activity has the same screens open, with what was typed`() = appTest(PHONE) {
        openStock("AMBRV")
        onNodeWithText("Buy").performClick()
        onNode(field("Lots")).performTextReplacement("25")
        RuntimeEnvironment.setQualifiers("w800dp-h360dp-land")
        runOnUiThread { activity!!.recreate() }
        onNodeWithContentDescription("Close sheet").assertDoesNotExist()
        onNodeWithText("Buy 25 lots").assertExists()
        // In the moment before the window of the ticket is there, back goes to the activity.
        runOnUiThread { activity!!.onBackPressedDispatcher.onBackPressed() }
        onNode(isDialog()).assertDoesNotExist()
        onNodeWithContentDescription("Back").performClick()
        row("AMBRV").assertIsDisplayed()
    }

    @Test
    fun `from 840 dp on, the list and the stock are side by side`() = appTest(SMALLEST_WIDE) {
        tab("Orders").performClick()
        tab("Market").performClick()
        onNodeWithText("Choose a stock").assertIsDisplayed()
        // Or the keyboard would come up without a tap.
        onNode(field("Search")).assertIsNotFocused()
        openStock("AMBRV")
        onNodeWithText("Choose a stock").assertDoesNotExist()
        stock("AMBRV").assertIsDisplayed()
        row("AMBRV").assertIsDisplayed()
        val star = onNodeWithContentDescription("AMBRV in the watchlist").getBoundsInRoot()
        val buy = onNodeWithText("Buy").getBoundsInRoot()
        assertTrue("$star is not left of $buy", star.right <= buy.left)
        onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    @Test
    fun `another stock replaces the open one, and back closes it`() = appTest(SMALLEST_WIDE) {
        listOf("AMBRV", "BRMVK", "CUVQO").forEach { openStock(it) }
        stock("CUVQO").assertIsDisplayed()
        stock("BRMVK").assertDoesNotExist()
        back()
        onNodeWithText("Choose a stock").assertIsDisplayed()
        row("CUVQO").assertIsDisplayed()
    }

    @Test
    fun `the list marks the stock that is open beside it`() = appTest(SMALLEST_WIDE) {
        setPosition()
        assertMarked()
        for (code in listOf("AMBRV", "BRMVK")) {
            openStock(code)
            assertMarked(code)
        }
        onNodeWithText("Buy").performClick()
        assertMarked("BRMVK")
        back()

        tab("Portfolio").performClick()
        openStock("AMBRV")
        tab("Market").performClick()
        assertMarked("BRMVK")
        back()
        assertMarked()
    }

    @Test
    fun `a list that goes away for its stock does not mark it`() = appTest(SMALLEST_WIDE) {
        val window = TestWindow(width = 840.dp)
        runOnUiThread { activity!!.showAppIn(window) }
        openStock("AMBRV")
        assertMarked("AMBRV")

        window.width = 839.dp
        back()
        stock("AMBRV").assertDoesNotExist()
        mainClock.autoAdvance = false
        openStock("AMBRV")
        repeat(3) { mainClock.advanceTimeByFrame() }
        stock("AMBRV").assertExists()
        row("AMBRV").assertExists()
        assertMarked()
    }

    @Test
    fun `another stock composes only two rows of the list again`() = appTest(SMALLEST_WIDE) {
        openStock("AMBRV")
        waitForIdle()
        val runs = runsOf("dev.lotwise.feature.market.MarketRowItem ") {
            openStock("BRMVK")
            waitForIdle()
        }
        assertEquals("$runs", 2, runs.size)
    }

    @Test
    fun `a ticket lies over both sides, and back closes only the ticket`() =
        appTest(SMALLEST_WIDE) {
            // The two sides are newer now than what handles back for a ticket.
            tab("Orders").performClick()
            tab("Market").performClick()
            openStock("AMBRV")
            onNodeWithText("Buy").performClick()
            val ticket = onNode(ticketTitled("New order")).getBoundsInRoot()
            assertEquals("$ticket is not in the middle", 840.dp, ticket.left + ticket.right)
            row("AMBRV").assertIsDisplayed()
            stock("AMBRV").assertIsDisplayed()
            // In the moment before the window of the ticket is there, back goes to the activity.
            runOnUiThread { activity!!.onBackPressedDispatcher.onBackPressed() }
            onNode(isDialog()).assertDoesNotExist()
            stock("AMBRV").assertIsDisplayed()
        }

    @Test
    fun `a stock from the portfolio fills the space beside the rail`() = appTest(SMALLEST_WIDE) {
        setPosition()
        val list = onNode(hasScrollToIndexAction()).getBoundsInRoot()
        assertTrue("$list has no space beside it", list.right < 840.dp)
        openStock("BRMVK")
        tab("Portfolio").performClick()
        openStock("AMBRV")
        onNodeWithContentDescription("Back").assertIsDisplayed()
        // The only one, so there is no list beside it.
        val stock = onNode(hasScrollToIndexAction()).getBoundsInRoot()
        assertEquals(list.left to 840.dp, stock.left to stock.right)
        tab("Market").performClick()
        stock("BRMVK").assertIsDisplayed()
        row("BRMVK").assertIsDisplayed()
    }

    @Test
    fun `no space is lost between the two sides for a system bar`() = appTest(SMALLEST_WIDE) {
        openStock("AMBRV")
        val star = onNodeWithContentDescription("AMBRV in the watchlist")
        val end = star.getBoundsInRoot().right
        setInsets(top = 24, bottom = 40, right = 48)
        assertEquals(end, star.getBoundsInRoot().right)
        assertTrue(stock("AMBRV").getBoundsInRoot().top >= 24.dp)
        onNodeWithText("Sell").assertBetween(end, 840.dp - 48.dp)
        onNodeWithText("Sell").assertEndsAbove(800.dp - 40.dp)
    }

    @Test
    fun `both sides stay as they are when the window gets smaller and wide again`() =
        // So low that both sides have to scroll.
        appTest("w840dp-h480dp-land") {
            val window = TestWindow(width = 840.dp)
            runOnUiThread { activity!!.showAppIn(window) }
            openStock("AMBRV")
            onNode(hasScrollToIndexAction() and hasAnyDescendant(isHeading()))
                .performScrollToNode(hasContentDescription("Bid, ", substring = true))
            val bid = onNodeWithContentDescription("Bid, 1,070 rupiah, 10 lots")
            onNode(field("Search")).performTextInput("o")
            onNode(hasScrollToIndexAction() and hasAnySibling(field("Search")))
                .performScrollToNode(isRow("QUORB"))
            val places = row("QUORB").getBoundsInRoot() to bid.getBoundsInRoot()
            onNodeWithText("Buy").performClick()
            onNode(field("Lots")).performTextReplacement("25")

            for (width in listOf(839.dp, 360.dp)) {
                window.width = width
                row("QUORB").assertDoesNotExist()
                onNodeWithContentDescription("Back").assertIsDisplayed()
                bid.assertIsDisplayed()
                onNodeWithText("Buy 25 lots").assertExists()
            }
            window.width = 840.dp
            assertEquals(places, row("QUORB").getBoundsInRoot() to bid.getBoundsInRoot())
            onNode(field("Search")).assertInput("o")
            onNodeWithText("Buy 25 lots").assertExists()
        }

    @Test
    fun `a new process has both sides, the other tabs and what was typed`() =
        appTest(SMALLEST_WIDE) {
            setPosition()
            tab("Portfolio").performClick()
            openStock("AMBRV")
            tab("Market").performClick()
            openStock("BRMVK")
            onNodeWithText("Buy").performClick()
            onNode(field("Lots")).performTextReplacement("25")
            restart()
            row("BRMVK").assertIsDisplayed()
            stock("BRMVK").assertIsDisplayed()
            onNodeWithText("Buy 25 lots").assertExists()

            back()
            onNode(isDialog()).assertDoesNotExist()
            back()
            onNodeWithText("Choose a stock").assertIsDisplayed()
            back()
            tab("Portfolio").assertIsSelected()
            stock("AMBRV").assertIsDisplayed()
        }

    @Test
    fun `the tabs say what they are, and a hidden one stays as it is`() = appTest(PHONE) {
        TABS.forEach { tab(it).assertIsDisplayed() }
        tab("Market").assertIsSelected()
        tab("Orders").assertIsNotSelected()
        onNode(hasScrollToIndexAction()).performScrollToNode(isRow("QUORB"))
        val place = row("QUORB").getBoundsInRoot()

        tab("Orders").performClick()
        onNodeWithText("No open orders").assertIsDisplayed()
        tab("Orders").assertIsSelected()
        // Longer than a screen without a user keeps its data.
        shadowOf(activity!!.mainLooper).idleFor(Duration.ofSeconds(10))
        // The real market forgets its prices when nobody collects them. Then the list would load
        // again, and start from the top.
        assertEquals(1, work.quoteCollectors.value)
        tab("Market").performClick()
        assertEquals(place, row("QUORB").getBoundsInRoot())
    }

    @Test
    fun `a new price does not compose the shell again`() = appTest(PHONE) {
        val runs = runsOf("dev.lotwise.app.") {
            fakeMarket.setQuote(AMBRV, stockQuote(1_080, reference = 1_070))
            waitForIdle()
        }
        onNodeWithContentDescription("1,080 rupiah", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), runs)
    }

    @Test
    fun `a new price does not compose the shell again below the banner either`() = appTest(PHONE) {
        dropLink()
        notice().assertIsDisplayed()
        val runs = runsOf("dev.lotwise.app.") {
            fakeMarket.setQuote(AMBRV, stockQuote(1_080, reference = 1_070))
            waitForIdle()
        }
        onNodeWithContentDescription("1,080 rupiah", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), runs)
    }

    @Test
    fun `a stock from the portfolio opens in the portfolio`() = appTest(PHONE) {
        setPosition()
        tab("Portfolio").performClick()
        openStock("AMBRV")
        onNodeWithContentDescription("Back").assertIsDisplayed()
        tab("Portfolio").assertIsSelected()
        back()
        onNodeWithText("Positions").assertIsDisplayed()
    }

    @Test
    fun `a changed order closes its ticket and leaves the user in Orders`() = appTest(PHONE) {
        fakeOrders.setOrders(listOf(order(OrderState.Open)))
        tab("Orders").performClick()
        onNodeWithContentDescription("Change the order to buy 10 lots of AMBRV").performClick()
        onNode(ticketTitled("Change order")).assertIsDisplayed()
        onNode(field("Lots")).performTextReplacement("12")
        onNodeWithText("Change order").performScrollTo().performClick()
        onNode(isDialog()).assertDoesNotExist()
        tab("Orders").assertIsSelected()
        assertEquals(listOf(Lots(12)), fakeOrders.amended.map { it.lots })
    }

    @Test
    fun `a placed order is visible in Orders, also when the history was open there`() =
        appTest(PHONE) {
            tab("Orders").performClick()
            tab("History").performClick()
            onNodeWithText("No finished orders yet").assertIsDisplayed()
            tab("Market").performClick()
            openStock("AMBRV")
            onNodeWithText("Buy").performClick()
            // The fake accepts an order, but does not add it by itself.
            fakeOrders.setOrders(listOf(order(OrderState.Open)))
            onNodeWithText("Buy 1 lot").performScrollTo().performClick()
            onNode(isDialog()).assertDoesNotExist()
            tab("Open").assertIsSelected()
            onNodeWithContentDescription("Change the order to buy 10 lots of AMBRV")
                .assertIsDisplayed()
        }

    @Test
    fun `nothing is behind the system bars, and the keyboard covers only the bar`() =
        appTest(PHONE) {
            openStock("AMBRV")
            setInsets(top = 24, bottom = 48)
            assertTrue(onNodeWithContentDescription("Back").getBoundsInRoot().top >= 24.dp)
            val bar = tab("Market").getBoundsInRoot()
            assertEquals(752.dp, bar.bottom)
            assertTrue(onNodeWithText("Buy").getBoundsInRoot().bottom <= bar.top)

            setInsets(top = 24, bottom = 48, keyboard = 300)
            assertEquals(bar, tab("Market").getBoundsInRoot())
            val buy = onNodeWithText("Buy").getBoundsInRoot()
            assertTrue("$buy", buy.bottom in 480.dp..500.dp)
        }

    @Test
    fun `nothing is behind the camera or the system bar at the sides of a low window`() {
        // With the rail, and with the bar.
        for (width in listOf(800, 592)) {
            appTest("w${width}dp-h360dp-land") {
                setInsets(cutout = 40, right = 48)
                val end = width.dp - 48.dp
                TABS.forEach { tab(it).assertBetween(40.dp, end) }
                row("AMBRV").assertBetween(40.dp, end)
                onNodeWithContentDescription("AMBRV in the watchlist").assertBetween(40.dp, end)
                openStock("AMBRV")
                onNodeWithContentDescription("Back").assertBetween(40.dp, end)
                onNodeWithText("Buy").assertBetween(40.dp, end)
                onNodeWithText("Sell").assertBetween(40.dp, end)
            }
        }
    }

    @Test
    fun `the keyboard hides neither the field nor the button of a ticket`() {
        // In the sheet and in the dialog of a phone.
        for ((window, height) in listOf(PHONE to 800, "w640dp-h360dp-land" to 360)) {
            appTest(window) {
                openStock("AMBRV")
                onNodeWithText("Buy").performClick()
                setInsets(keyboard = 200)
                val visible = height.dp - 200.dp
                onNode(field("Lots")).performScrollTo().performClick()
                onNode(field("Lots")).assertEndsAbove(visible)
                onNodeWithText("Buy 1 lot").performScrollTo().assertEndsAbove(visible)
            }
        }
    }

    @Test
    fun `a low window with large text can still be used`() =
        appTest("w640dp-h360dp-land", fontScale = 2f) {
            useEveryScreen()
        }

    @Test
    fun `with the banner, a low window with large text can still be used`() =
        appTest("w640dp-h360dp-land", fontScale = 2f) {
            dropLink()
            notice().assertIsDisplayed()
            useEveryScreen()
        }

    @Test
    fun `in a low window with large text, the list can have all the space down to the bar`() {
        for (hasBanner in listOf(false, true)) {
            appTest(LOW_WINDOW, fontScale = 2f) {
                if (hasBanner) dropLink()
                // Right below the banner, if there is one.
                val top = tab("All").getBoundsInRoot().top
                assertEquals(hasBanner, top > 0.dp)
                val bar = tab("Market").getBoundsInRoot().top
                val list = onNode(hasScrollToIndexAction())

                // At first, the controls cover almost everything, so the finger is on them.
                onNode(field("Search")).drag(up = 100.dp)
                onNodeWithText("Change").drag(up = 150.dp)
                assertRowsFill(top, bar)
                onNode(field("Search")).assertIsNotDisplayed()

                val last = STOCKS.maxOf { it.code.value }
                repeat(20) { list.performTouchInput { swipeUp(startY = centerY, endY = 0f) } }
                row(last).assertIsBetween(top, bar)
                // Nothing that is scrolled away takes this touch.
                openStock(last)
                stock(last).assertIsDisplayed()
                back()
                row(last).assertIsBetween(top, bar)

                repeat(20) { list.performTouchInput { swipeDown(startY = 0f, endY = centerY) } }
                assertEquals(top, tab("All").getBoundsInRoot().top)
                tab("Watchlist").performClick()
                onNodeWithText("Your watchlist is empty").assertExists()
                tab("All").performClick()
                onNodeWithText("Change").performClick().assertIsSelected()
                onNode(field("Search")).performTextInput("ambrv")
                row("AMBRV").assertExists()
                row(last).assertDoesNotExist()
            }
        }
    }

    @Test
    fun `in a low window, a touch on the banner does not reach the tab behind it`() =
        appTest(LOW_WINDOW, fontScale = 2f) {
            dropLink()
            val watchlist = tab("Watchlist")
            val edge = watchlist.getBoundsInRoot().top
            watchlist.drag(up = 50.dp)
            val place = watchlist.getUnclippedBoundsInRoot()
            assertTrue("$place", place.top < edge - 10.dp && place.bottom > edge + 10.dp)
            fun touch(y: Dp) = onRoot().performTouchInput {
                click(Offset(x = (place.left + 20.dp).toPx(), y = y.toPx()))
            }

            touch(edge - 5.dp)
            watchlist.assertIsNotSelected()
            // The part of it that is below the banner still works.
            touch(edge + 5.dp)
            watchlist.assertIsSelected()
        }

    @Test
    fun `where two rows fit below them, the tabs, the search and the sort do not scroll away`() {
        val windows = listOf(
            *arrayOf(PHONE to 1f, PHONE to 2f),
            // At 200 percent, only a wide one still has the search and the sort on one line.
            *arrayOf("w640dp-h360dp-land" to 1f, "w800dp-h360dp-land" to 2f),
            "w1280dp-h800dp-land" to 1f,
        )
        for ((window, fontScale) in windows) {
            appTest(window, fontScale) {
                val controls = listOf(tab("All"), onNode(field("Search")), onNodeWithText("Change"))
                val places = controls.map { it.getBoundsInRoot() }
                row("AMBRV").drag(up = 300.dp)
                row("AMBRV").assertIsNotDisplayed()
                assertEquals("$window $fontScale", places, controls.map { it.getBoundsInRoot() })
            }
        }
    }

    @Test
    fun `in a low window, the keyboard leaves the search in use, and its results can be read`() =
        appTest(LOW_WINDOW, fontScale = 2f) {
            val visible = 160.dp
            val search = onNode(field("Search"))
            search.performClick()
            setInsets(keyboard = 200)
            search.performTextInput("a")
            search.assertIsFocused().assertIsBetween(0.dp, visible)

            search.drag(up = 200.dp)
            row("AMBRV").assertIsBetween(0.dp, visible)
            search.assertIsNotDisplayed().assertIsFocused()
            // Who types on sees it.
            search.performTextInput("m")
            search.assertIsBetween(0.dp, visible)

            setInsets(keyboard = 0)
            search.assertIsFocused().assertInput("am")
            search.performTextInput("b")
            search.assertInput("amb")
        }

    @Test
    fun `a window that only the keyboard makes low keeps the search in use, too`() =
        appTest("w800dp-h360dp-land", fontScale = 2f) {
            val first = row("AMBRV").getBoundsInRoot()
            val search = onNode(field("Search"))
            val place = search.getBoundsInRoot()
            row("AMBRV").drag(up = 300.dp)
            search.performClick()
            // It slides in and out.
            listOf(50, 100, 150, 200).forEach { setInsets(keyboard = it) }
            search.assertIsFocused()
            assertEquals(place, search.getBoundsInRoot())

            // The next letter does not take the results away again.
            search.performTextInput("a")
            search.drag(up = 50.dp)
            val moved = search.getBoundsInRoot()
            assertNotEquals(place, moved)
            search.performTextInput("m")
            assertEquals(moved, search.getBoundsInRoot())

            listOf(150, 100, 50, 0).forEach { setInsets(keyboard = it) }
            search.assertIsFocused().assertInput("am")
            // Everything above the list stays again, and hides no row.
            assertEquals(place, search.getBoundsInRoot())
            assertEquals(first, row("AMBRV").getBoundsInRoot())
        }

    @Test
    fun `a banner that makes the window low leaves the list where it is, also after a search`() =
        appTest("w800dp-h360dp-land", fontScale = 2f) {
            // It keeps the focus when the user closes the keyboard and scrolls.
            onNode(field("Search")).performClick()
            onNode(hasScrollToIndexAction()).performScrollToNode(isRow("QUORB"))
            dropLink()
            row("QUORB").assertIsDisplayed()
            onNode(field("Search")).assertIsNotDisplayed().assertIsFocused()
        }

    @Test
    fun `in a low window with large text, a message in place of the rows can be read and used`() =
        appTest(LOW_WINDOW, fontScale = 2f) {
            dropLink()
            val top = tab("All").getBoundsInRoot().top
            val bar = tab("Market").getBoundsInRoot().top
            tab("Watchlist").performClick()
            onNodeWithText("Change").drag(up = 200.dp)
            val explanation = "To add a stock, tap the star beside it in the tab All."
            for (text in listOf("Your watchlist is empty", explanation)) {
                val part = onNodeWithText(text, useUnmergedTree = true)
                part.assertIsWhole().assertIsBetween(top, bar)
            }
            onNodeWithText(explanation).drag(up = -300.dp)
            tab("All").performClick()

            onNode(field("Search")).performTextInput("xyz")
            onNodeWithText("Change").drag(up = 170.dp)
            onNodeWithText("Nothing found", useUnmergedTree = true).assertIsBetween(top, bar)
            onNodeWithText("Nothing found").drag(up = 200.dp)
            onNodeWithText("Clear the search").assertIsBetween(top, bar).performClick()
            row("AMBRV").assertExists()
        }

    @Test
    fun `TalkBack reads the controls of a low window, then the rows, and then the bar`() =
        appTest(LOW_WINDOW, fontScale = 2f) {
            val controls = arrayOf("All", "Watchlist", "Search", "Code", "Change", "Value")
            assertTalkBackOrder(*controls, "AMBRV", *TABS.toTypedArray())
        }

    @Test
    fun `everything that can be used has a label and at least 48 dp to touch`() {
        // With the bar, the same on a small phone with large text, with the rail, and side by side.
        val windows = listOf(360 to 1f, 320 to 2f, 600 to 1f, 840 to 1f)
        for ((width, fontScale) in windows) {
            appTest("w${width}dp-h3000dp", fontScale) {
                dropLink()
                // One row is enough, and the whole list would be behind the bar.
                onNode(field("Search")).performTextInput("ambrv")
                val market = arrayOf(
                    *arrayOf("All", "Watchlist", "Search", "Clear the search"),
                    *arrayOf("Sort by code", "Sort by change", "Sort by traded value"),
                    "AMBRV, Ambrovar Plantations, 1,075 rupiah, up 0.47 percent",
                    "AMBRV in the watchlist",
                )
                assertControls(*market, *TABS.toTypedArray())

                openStock("AMBRV")
                val stock = arrayOf(
                    *arrayOf("Bid, 1,070 rupiah, 10 lots", "Bid, 1,065 rupiah, 20 lots"),
                    *arrayOf("Offer, 1,075 rupiah, 30 lots", "Offer, 1,080 rupiah, 40 lots"),
                    *arrayOf("Buy", "Sell"),
                    *if (width == 840) market else arrayOf("Back"),
                    *TABS.toTypedArray(),
                )
                assertControls(*stock)

                onNodeWithText("Buy").performClick()
                val ticket = arrayOf(
                    *arrayOf("Buy", "Sell", "Price", "Price one step down", "Price one step up"),
                    *arrayOf("Lots", "One lot less", "One lot more", "Buy 1 lot"),
                    *Array(4) { "${it * 25 + 25} percent of the most lots that are possible" },
                )
                val sheet = if (width < 600) arrayOf("Close sheet", "Drag handle") else emptyArray()
                assertControls(*stock, *ticket, *sheet)
            }
        }
    }

    @Test
    fun `at 200 percent text nothing is cut off`() {
        // With the bar of a small and of a usual phone, with the rail, and side by side.
        for (width in listOf(320, 360, 600, 840)) {
            appTest("w${width}dp-h4000dp", fontScale = 2f) {
                dropLink()
                tab("Portfolio").performClick()
                assertAllIsWhole(*TABS.toTypedArray(), "Total value")
                notice().assertIsWhole()
                // A word that touches the edge of the window looks as if it was cut off there.
                TABS.forEach {
                    onNode(hasText(it) and hasAnyAncestor(IS_TAB), useUnmergedTree = true)
                        .assertBetween(4.dp, width.dp - 4.dp)
                }
                tab("Orders").performClick()
                assertAllIsWhole(*TABS.toTypedArray(), "No open orders")
                tab("Market").performClick()
                onNode(field("Search")).performTextInput("ambrv")
                // On the small phone, a word of the stock's name is on two lines.
                if (width > 320) assertAllIsWhole(*TABS.toTypedArray(), "Ambrovar Plantations")
                if (width == 840) onNodeWithText("Choose a stock").assertIsDisplayed()
                openStock("AMBRV")
                assertAllIsWhole(*TABS.toTypedArray(), "Latest trades")
                onNodeWithText("Buy").performClick()
                assertAllIsWhole("Total cost", "Buy 1 lot")
            }
        }
    }

    @Test
    fun `every tab has a banner with the time of the last prices until they are live again`() =
        inJakarta {
            appTest(PHONE) {
                notice().assertDoesNotExist()
                dropLink()
                TABS.forEach {
                    tab(it).performClick()
                    onNodeWithText("No connection. Prices are from 14:03:09.").assertIsDisplayed()
                }
                fakeMarket.downSince.value = null
                TABS.forEach {
                    tab(it).performClick()
                    notice().assertDoesNotExist()
                }
            }
        }

    @Test
    fun `the banner is above the content, and from 600 dp on beside the rail`() {
        for (width in listOf(599, 600)) {
            appTest("w${width}dp-h800dp") {
                openStock("AMBRV")
                dropLink()
                val rail = if (width == 600) tab("Market").getBoundsInRoot().right else 0.dp
                notice().assertBetween(rail, width.dp)
                notice().assertEndsAbove(onNodeWithContentDescription("Back").getBoundsInRoot().top)
            }
        }
    }

    @Test
    fun `there is one banner above both sides`() = appTest(SMALLEST_WIDE) {
        openStock("AMBRV")
        dropLink()
        notice().assertBetween(tab("Market").getBoundsInRoot().right, 840.dp)
        notice().assertEndsAbove(onNode(field("Search")).getBoundsInRoot().top)
        notice().assertEndsAbove(stock("AMBRV").getBoundsInRoot().top)
    }

    @Test
    fun `both sides and a ticket stay as they are when the banner comes and goes`() =
        // So low that both sides have to scroll.
        appTest("w840dp-h480dp-land") {
            openStock("AMBRV")
            onNode(hasScrollToIndexAction() and hasAnyDescendant(isHeading()))
                .performScrollToNode(hasContentDescription("Bid, ", substring = true))
            val bid = onNodeWithContentDescription("Bid, 1,070 rupiah, 10 lots")
            onNode(field("Search")).performTextInput("o")
            onNode(hasScrollToIndexAction() and hasAnySibling(field("Search")))
                .performScrollToNode(isRow("QUORB"))
            val places = row("QUORB").getBoundsInRoot() to bid.getBoundsInRoot()
            onNodeWithText("Buy").performClick()
            onNode(field("Lots")).performTextReplacement("25")

            dropLink()
            notice().assertIsDisplayed()
            row("QUORB").assertIsDisplayed()
            bid.assertIsDisplayed()
            onNode(field("Lots")).assertInput("25")

            fakeMarket.downSince.value = null
            notice().assertDoesNotExist()
            assertEquals(places, row("QUORB").getBoundsInRoot() to bid.getBoundsInRoot())
            onNode(field("Search")).assertInput("o")
            onNode(field("Lots")).assertInput("25")
        }

    @Test
    fun `the status bar is above the banner, and no space for it is left free below that`() =
        appTest(PHONE) {
            setPosition()
            dropLink()
            val firstOfTab = mapOf(
                "Market" to field("Search"),
                "Orders" to (hasText("Open") and IS_TAB),
                "Portfolio" to hasText("Total value"),
            )
            for ((tab, first) in firstOfTab) {
                tab(tab).performClick()
                assertUpperSpaceIsFreeOnce(first)
            }
            openStock("AMBRV")
            assertUpperSpaceIsFreeOnce(hasContentDescription("Back"))
        }

    @Test
    fun `the banner is not behind the camera or the system bar at the sides of a low window`() {
        // With the rail, and with the bar.
        for (width in listOf(800, 592)) {
            appTest("w${width}dp-h360dp-land") {
                openStock("AMBRV")
                dropLink()
                setInsets(top = 24, cutout = 40, right = 48)
                val end = width.dp - 48.dp
                assertTrue(notice().getBoundsInRoot().top >= 24.dp)
                notice().assertBetween(40.dp, end)
                onNodeWithContentDescription("Back").assertBetween(40.dp, end)
                onNodeWithText("Buy").assertBetween(40.dp, end)
                onNodeWithText("Sell").assertBetween(40.dp, end)
            }
        }
    }

    @Test
    fun `the work of the app runs while it is visible, and then the prices are saved`() = runTest {
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            work.running.first { it == listOf(ORDER_EVENTS, SESSION_ENDS) }
            assertEquals(0, work.saves.value)

            activity.moveToState(Lifecycle.State.CREATED)
            work.running.first { it.isEmpty() }
            work.saves.first { it == 1 }

            activity.moveToState(Lifecycle.State.RESUMED)
            work.running.first { it == listOf(ORDER_EVENTS, SESSION_ENDS) }
        }
    }

    @Test
    fun `an order event that cannot be stored does not go unnoticed`() {
        work.failure = IllegalStateException("The disk is full")
        val seen = assertThrows(IllegalStateException::class.java) {
            appTest(PHONE) { waitForIdle() }
        }
        assertEquals("The disk is full", seen.message)
    }

    @Test
    fun `pictures of the shell`() = inJakarta {
        for ((suffix, window) in PICTURES) {
            appTest(window, fontScale = if (suffix == "large-text") 2f else 1f) {
                capture("shell-$suffix")
                // Not by touch: the wave of a tap in the list or in the button would be in the
                // picture, because both stay on the screen.
                row("AMBRV").performSemanticsAction(SemanticsActions.OnClick)
                capture("shell-stock-$suffix")
                onNodeWithText("Buy").performSemanticsAction(SemanticsActions.OnClick)
                capture("shell-ticket-$suffix")
            }
        }
    }

    @Test
    fun `pictures of the banner`() = inJakarta {
        for ((suffix, window) in PICTURES) {
            appTest(window, fontScale = if (suffix == "large-text") 2f else 1f) {
                if (suffix.startsWith("tablet")) {
                    row("AMBRV").performSemanticsAction(SemanticsActions.OnClick)
                }
                dropLink()
                notice().assertIsDisplayed()
                capture("shell-no-connection-$suffix")
            }
        }
    }

    @Test
    fun `pictures of a small phone with large text`() = inJakarta {
        appTest("w320dp-h720dp-port-notnight-xhdpi", fontScale = 2f) {
            setPosition()
            for (tab in listOf("Orders", "Portfolio", "Market")) {
                tab(tab).performSemanticsAction(SemanticsActions.OnClick)
                if (tab == "Orders") tab("History").performSemanticsAction(SemanticsActions.OnClick)
                capture("small-${tab.lowercase()}")
            }
            row("AMBRV").performSemanticsAction(SemanticsActions.OnClick)
            capture("small-stock")
            onNodeWithText("Buy").performSemanticsAction(SemanticsActions.OnClick)
            capture("small-ticket")
        }
    }

    @Test
    fun `pictures of a low window with large text`() = inJakarta {
        appTest("$LOW_WINDOW-notnight-xhdpi", fontScale = 2f) {
            dropLink()
            capture("low-market")
            onNodeWithText("Change").drag(up = 250.dp)
            capture("low-market-scrolled")
        }
    }

    private fun dropLink() {
        fakeMarket.downSince.value = DROP
    }

    private fun AppTest.useEveryScreen() {
        tab("Portfolio").performScrollTo().performClick()
        onNodeWithText("Total value").assertIsDisplayed()
        tab("Orders").performScrollTo().performClick()
        onNodeWithText("No open orders").performScrollTo().assertIsDisplayed()
        tab("Market").performScrollTo().performClick()
        onNode(hasScrollToIndexAction()).performScrollToNode(isRow("AMBRV"))
        openStock("AMBRV")
        onNodeWithText("Buy").performClick()
        onNodeWithText("Buy 1 lot").performScrollTo().assertIsDisplayed()
    }

    /** The rows are all there is between these lines, and one of them can be read. */
    private fun AppTest.assertRowsFill(top: Dp, bottom: Dp) {
        val rows = onAllNodes(hasContentDescription(" rupiah, ", substring = true))
        val places = rows.fetchSemanticsNodes().indices.map { rows[it].getUnclippedBoundsInRoot() }
        val isFull = places.any { it.top <= top } && places.any { it.bottom >= bottom }
        val isReadable = places.any { it.top >= top && it.bottom <= bottom }
        assertTrue("$places from $top to $bottom", isFull && isReadable)
    }

    /** Below the banner, the [first] element of a screen is as near with a status bar as without. */
    private fun AppTest.assertUpperSpaceIsFreeOnce(first: SemanticsMatcher) {
        fun gap() = onNode(first).getBoundsInRoot().top - notice().getBoundsInRoot().bottom
        setInsets()
        val gap = gap()
        setInsets(top = 24)
        assertTrue(notice().getBoundsInRoot().top >= 24.dp)
        assertEquals(gap, gap())
    }

    /** The chart shows the time of the phone, which is that of this computer. */
    private fun inJakarta(block: () -> Unit) {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jakarta"))
        try {
            block()
        } finally {
            TimeZone.setDefault(original)
        }
    }

    /** To buy 10 lots at 1,070 rupiah. A lot has 100 shares. */
    private fun order(state: OrderState, filled: Int = 0) = Order(
        clientOrderId = ClientOrderId("1"),
        code = AMBRV,
        side = Side.Buy,
        limitPrice = Price(1_070),
        lots = Lots(10),
        filledLots = Lots(filled),
        filledValue = Rupiah(filled * 107_000L),
        state = state,
    ).let { PlacedOrder(it, createdAt = TRADING_TIME, rejectReason = null) }

    /** 10 lots of AMBRV in the portfolio. */
    private fun setPosition() = fakeOrders.setOrders(
        listOf(order(OrderState.Filled, filled = 10)),
        fills = listOf(Fill(ClientOrderId("1"), Price(1_070), Lots(10))),
    )

    /** One step above or below the previous close. Only the first stock has a book and a chart. */
    private fun FakeMarketRepository.setPrices() {
        STOCKS.forEachIndexed { index, stock ->
            val start = stock.startPrice
            val price = if (index % 3 == 0) start.stepDown() else start.stepUp()
            setQuote(stock.code, stockQuote(price.value, reference = start.value))
        }
        val book = StockBook(
            bids = persistentListOf(level(1_070, 10), level(1_065, 20)),
            offers = persistentListOf(level(1_075, 30), level(1_080, 40)),
        )
        // The prices of the candles.
        val quote = StockQuote(
            price = Price(1_075),
            reference = Price(1_070),
            open = Price(1_115),
            high = Price(1_155),
            low = Price(1_060),
            value = Rupiah(0),
        )
        setStock(AMBRV, stockDetails(quote, book))
        setCandles(AMBRV, List(60) { candle(it) })
    }

    private fun level(price: Int, lots: Int) = PriceLevel(Price(price), Lots(lots))

    /** Two waves of different length, so that the chart looks like one. */
    private fun candle(number: Int): StockCandle {
        fun price(number: Int) = 1_090 + (abs(number % 24 - 12) - abs(number % 14 - 7)) * 5
        val (open, close) = price(number - 1) to price(number)
        return StockCandle(
            start = TRADING_TIME + (number * 10).seconds,
            open = Price(open),
            high = Price(maxOf(open, close) + number % 3 * 5),
            low = Price(minOf(open, close) - number % 2 * 5),
            close = Price(close),
            lots = Lots(number * 37 % 90),
        )
    }

    private companion object {
        val AMBRV = StockCode("AMBRV")

        /** A phone on its side that still has the bar. */
        const val LOW_WINDOW = "w592dp-h360dp-land"

        /** 10:32:00 in Jakarta. */
        val TRADING_TIME = Instant.parse("2026-12-28T03:32:00Z")

        /** 14:03:09 in Jakarta. */
        val DROP = Instant.parse("2026-12-28T07:03:09Z")

        /** The four that SPEC.md §9 asks for, as in captureScreen of :core:ui, and a dark tablet. */
        val PICTURES = mapOf(
            "phone-light" to "w360dp-h800dp-port-notnight-xhdpi",
            "phone-dark" to "w360dp-h800dp-port-night-xhdpi",
            "tablet" to "w1280dp-h800dp-land-notnight-hdpi",
            "tablet-dark" to "w1280dp-h800dp-land-night-hdpi",
            "large-text" to "w360dp-h800dp-port-notnight-xhdpi",
        )
    }
}
