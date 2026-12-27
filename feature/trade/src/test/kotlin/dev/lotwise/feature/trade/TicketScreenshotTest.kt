package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.captureScreen
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TicketScreenshotTest {
    private val code = StockCode("KELVU")
    private val market = FakeMarketRepository(
        persistentListOf(stockInfo("KELVU", "Kelvundo Savings Bank")),
    )
    private val orders = FakeOrderRepository()

    @Test
    fun `a buy`() {
        market.setQuote(code, stockQuote(9_975, reference = 10_250))
        orders.setOrders(emptyList())
        val ticket = ticket(Side.Buy, price = 9_950)
        ticket.typeLots("25")
        capture("buy", ticket)
    }

    /** 120 lots are bought, and 45 of them are for sale already. */
    @Test
    fun `a sell with a position`() {
        market.setQuote(code, stockQuote(4_120, reference = 3_980))
        orders.set(
            TestOrder(Side.Buy, 3_950, 120, fills = listOf(3_950 to 120), code = code),
            TestOrder(Side.Sell, 4_300, 45, code = code),
        )
        val ticket = ticket(Side.Sell, price = 4_130)
        ticket.typeLots("60")
        capture("sell", ticket)
    }

    @Test
    fun `a ticket with problems`() {
        market.setQuote(code, stockQuote(1_580, reference = 1_490))
        orders.set(TestOrder(Side.Buy, 1_560, 400, code = code))
        val ticket = ticket(Side.Buy, price = 1_580)
        ticket.typePrice("1882")
        ticket.typeLots("300")
        capture("problems", ticket)
    }

    /** 30 of 80 lots are filled, and the user has just raised the price and the lots. */
    @Test
    fun `a change of a partly filled buy`() {
        market.setQuote(code, stockQuote(4_120, reference = 3_980))
        orders.set(
            TestOrder(Side.Buy, 4_000, 45, code = code),
            TestOrder(
                Side.Buy,
                4_100,
                80,
                listOf(4_090 to 10, 4_100 to 20),
                id = "own",
                code = code,
            ),
        )
        val ticket = amendTicket()
        ticket.typePrice("4130")
        ticket.typeLots("100")
        captureScreen("amend") { AmendTicket(ClientOrderId("own"), {}, viewModel = ticket) }
    }

    @Test
    fun `a change of an order that has ended`() {
        market.setQuote(code, stockQuote(4_120, reference = 3_980))
        val fills = listOf(4_100 to 30)
        val cancelled = OrderState.Cancelled
        orders.set(TestOrder(Side.Buy, 4_100, 80, fills, cancelled, id = "own", code = code))
        val ticket = amendTicket()
        captureScreen("amend-ended") { AmendTicket(ClientOrderId("own"), {}, viewModel = ticket) }
    }

    private fun amendTicket() = AmendViewModel("own", SavedStateHandle(), market, orders)

    private fun ticket(side: Side, price: Int) =
        TicketViewModel(code.value, side, price, SavedStateHandle(), market, orders)

    private fun capture(name: String, ticket: TicketViewModel) = captureScreen(name) {
        OrderTicket(code, Side.Buy, price = null, onPlaced = {}, viewModel = ticket)
    }
}
