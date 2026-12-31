package dev.lotwise.app

import dev.lotwise.app.AppTab.Market
import dev.lotwise.app.AppTab.Orders
import dev.lotwise.app.AppTab.Portfolio
import dev.lotwise.app.Screen.ChangeOrder
import dev.lotwise.app.Screen.First
import dev.lotwise.app.Screen.NewOrder
import dev.lotwise.app.Screen.Stock
import dev.lotwise.core.model.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The rules of the tabs. What a test expects is the way back, from its end to the open screen. */
class BackStacksTest {
    private val start = BackStacks()
    private val banka = Stock("BANKA")
    private val buy = NewOrder("BANKA", Side.Buy, price = 1_005)

    private val BackStacks.top get() = path.last()

    /** What a tap on the open screen does. */
    private fun BackStacks.open(screen: Screen) = open(screen, from = top.id)

    private fun BackStacks.assertPath(vararg expected: Pair<AppTab, Screen>) = apply {
        assertEquals(expected.toList(), path.map { it.tab to it.screen })
        assertEquals(expected.last().first, tab)
    }

    @Test
    fun `the app starts with the market, and back leaves it`() {
        start.assertPath(Market to First)
        assertEquals(start, start.back())
    }

    @Test
    fun `a tap on another tab shows it as it was left`() {
        val stockInEach = start.open(banka).choose(Portfolio).open(Stock("CACAO"))
        stockInEach.choose(Market).assertPath(
            Portfolio to First,
            Portfolio to Stock("CACAO"),
            Market to First,
            Market to banka,
        )
        assertEquals(stockInEach, stockInEach.choose(Market).choose(Portfolio))
    }

    @Test
    fun `a tap on the open tab goes to its first screen and leaves the other tabs alone`() {
        val inPortfolio = start.open(banka).choose(Portfolio).open(banka)
        val first = inPortfolio.choose(Portfolio)
        first.assertPath(Market to First, Market to banka, Portfolio to First)
        assertEquals(first, first.choose(Portfolio))
    }

    @Test
    fun `back closes the ticket, then the stock, and then goes to the tab before`() {
        start.choose(Portfolio).open(banka).open(buy)
            .back().assertPath(Market to First, Portfolio to First, Portfolio to banka)
            .back().assertPath(Market to First, Portfolio to First)
            .back().assertPath(Market to First)
    }

    @Test
    fun `every tab is at most once in the way back`() {
        start.choose(Orders).choose(Portfolio).choose(Market)
            .assertPath(Orders to First, Portfolio to First, Market to First)
            .back().assertPath(Orders to First, Portfolio to First)
            .back().assertPath(Orders to First)
            .back().assertPath(Orders to First)
    }

    @Test
    fun `only the screen on top opens another one, and only once`() {
        val stock = start.open(banka)
        assertEquals(stock, stock.open(banka, from = start.top.id))
        assertEquals(stock, stock.open(Stock("CACAO"), from = start.top.id))
        val ticket = stock.open(buy)
        assertEquals(ticket, ticket.open(buy, from = stock.top.id))
        // The list is still on its way out when the finger comes down.
        val orders = start.choose(Orders)
        assertEquals(orders, orders.open(banka, from = start.top.id))
    }

    @Test
    fun `side by side, another stock from the list takes the place of the open one`() {
        val cacao = Stock("CACAO")
        val first = start.open(banka, from = start.top.id, sideBySide = true)
        val second = first.open(cacao, from = start.top.id, sideBySide = true)
        second.assertPath(Market to First, Market to cacao)
        assertNotEquals(first.top.id, second.top.id)
        assertEquals(start.screens, second.back().screens)
        // What the closed stock still says comes too late.
        assertEquals(second, second.open(buy, from = first.top.id, sideBySide = true))
        second.open(buy, from = second.top.id, sideBySide = true)
            .assertPath(Market to First, Market to cacao, Market to buy)
    }

    @Test
    fun `side by side, a tap in the list only changes the stock when it can be seen`() {
        fun BackStacks.assertKept(screen: Screen, from: Int) =
            assertEquals(this, open(screen, from, sideBySide = true))
        val stock = start.open(banka)
        stock.assertKept(banka, from = start.top.id)
        // The ticket is over both sides.
        stock.open(buy).assertKept(Stock("CACAO"), from = start.top.id)
        stock.choose(Orders).assertKept(Stock("CACAO"), from = start.top.id)
        // The other tabs have no two sides.
        val portfolio = start.choose(Portfolio)
        portfolio.open(banka).assertKept(Stock("CACAO"), from = portfolio.top.id)
    }

    @Test
    fun `every opening has an id of its own`() {
        val first = start.open(banka).open(buy)
        val second = first.back().open(buy)
        assertNotEquals(first.top.id, second.top.id)
        val inBothTabs = second.back().choose(Portfolio).open(banka)
        val ids = inBothTabs.screens.map { it.id }
        assertEquals(ids.distinct(), ids)
    }

    @Test
    fun `a screen closes only itself, also when it says so twice or late`() {
        val ticket = start.open(banka).open(buy)
        val closed = ticket.close(ticket.top.id)
        closed.assertPath(Market to First, Market to banka)
        assertEquals(closed, closed.close(ticket.top.id))
        val nextTicket = closed.open(buy)
        assertEquals(nextTicket, nextTicket.close(ticket.top.id))
        // From another tab.
        assertEquals(
            ticket.close(ticket.top.id).screens,
            ticket.choose(Orders).close(ticket.top.id).screens,
        )
    }

    @Test
    fun `a placed order shows the first screen of Orders, and back goes to the stock`() {
        val inOrders = start.choose(Orders).open(ChangeOrder("1"))
        val ticket = inOrders.choose(Market).open(banka).open(buy)
        val placed = ticket.showPlacedOrder(ticket.top.id)
        placed.assertPath(Market to First, Market to banka, Orders to First)
        placed.back().assertPath(Market to First, Market to banka)
    }

    @Test
    fun `a placed order makes the first screen of Orders a new one, and nothing else does`() {
        val inOrders = start.choose(Orders)
        val ticket = inOrders.choose(Market).open(banka).open(buy)
        val placed = ticket.showPlacedOrder(ticket.top.id)
        assertNotEquals(inOrders.top.id, placed.top.id)
        assertEquals(placed, placed.choose(Orders))

        val change = placed.open(ChangeOrder("1"))
        val ids = change.screens.map { it.id }
        assertEquals(ids.distinct(), ids)
        assertEquals(placed.screens, change.close(change.top.id).screens)
        assertEquals(placed.screens, change.back().screens)
        assertEquals(placed.screens, change.choose(Orders).screens)
    }

    @Test
    fun `an order that is placed after its ticket was closed changes nothing`() {
        val ticket = start.open(banka).open(buy)
        val closed = ticket.back()
        assertEquals(closed, closed.showPlacedOrder(ticket.top.id))
    }

    @Test
    fun `a changed order leaves the user in Orders`() {
        val ticket = start.choose(Orders).open(ChangeOrder("1"))
        ticket.close(ticket.top.id).assertPath(Market to First, Orders to First)
    }
}
