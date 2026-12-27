package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.OrderState.Cancelled
import dev.lotwise.core.model.OrderState.Expired
import dev.lotwise.core.model.OrderState.Rejected
import dev.lotwise.core.model.OrderState.Sending
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.Side.Buy
import dev.lotwise.core.model.Side.Sell
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.captureScreen
import java.util.TimeZone
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OrdersScreenshotTest {
    private val orders = FakeOrderRepository()
    private val zoneBefore = TimeZone.getDefault()

    @Before
    fun setZone() = TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jakarta"))

    @After
    fun resetZone() = TimeZone.setDefault(zoneBefore)

    @Test
    fun `the open orders`() {
        setOpenOrders()
        val unanswered = ClientOrderId("unanswered")
        orders.onCancel = {
            if (orders.cancelled.last() == unanswered) OrderAnswer.Unknown else OrderAnswer.Accepted
        }
        capture("orders-open") {
            listOf(unanswered, ClientOrderId("cancelling")).forEach {
                askToCancel(it)
                cancelOrder(it)
            }
        }
    }

    @Test
    fun `the question before an order is cancelled`() {
        setOpenOrders()
        capture("orders-cancel") { askToCancel(ClientOrderId("partial")) }
    }

    @Test
    fun `the history`() {
        setInOrder(
            order("filled", Buy, 3_950, 20, filled = 20, code = "KELVU"),
            order("cancelled", Buy, 545, 150, filled = 60, state = Cancelled, code = "RUMBI"),
            order("sold", Sell, 4_120, 5, filled = 5, code = "KELVU"),
            order("expired", Sell, 4_300, 10, state = Expired, code = "KELVU"),
            order(
                "rejected",
                Buy,
                11_250,
                12,
                state = Rejected,
                reason = RejectReason.OutsideLimits,
                code = "PRUSK",
            ),
        )
        capture("orders-history") { chooseTab(OrdersTab.History) }
    }

    private fun setOpenOrders() = setInOrder(
        order("bought", Buy, 3_950, 20, filled = 20, code = "KELVU"),
        order("unanswered", Buy, 545, 150, code = "RUMBI"),
        order("partial", Sell, 4_130, 10, filled = 4, code = "KELVU"),
        order("cancelling", Buy, 176, 30, code = "JASQE"),
        order("open", Buy, 92, 1, code = "DOMZI"),
        order("sending", Buy, 11_250, 12, state = Sending, code = "PRUSK"),
    )

    /** From the oldest to the newest, each 7 minutes after the one before it. */
    private fun setInOrder(vararg orders: TestOrder) {
        val start = Instant.parse("2026-12-27T03:32:05Z")
        this.orders.setWithTimes(
            *orders.mapIndexed { index, order ->
                start + (index * 7).minutes to order
            }.toTypedArray(),
        )
    }

    private fun order(
        id: String,
        side: Side,
        price: Int,
        lots: Int,
        filled: Int = 0,
        state: OrderState? = null,
        reason: RejectReason? = null,
        code: String,
    ) = TestOrder(
        side,
        price,
        lots,
        fills = if (filled == 0) emptyList() else listOf(price to filled),
        state = state,
        id = id,
        reason = reason,
        code = StockCode(code),
    )

    private fun capture(name: String, act: OrdersViewModel.() -> Unit) {
        val viewModel = OrdersViewModel(SavedStateHandle(), orders).apply(act)
        captureScreen(name) { OrdersScreen(onAmend = {}, viewModel = viewModel) }
    }
}
