package dev.lotwise.feature.trade

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.lifecycle.SavedStateHandle
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.LotwiseTheme
import kotlin.time.Instant

/** A buy of 10 lots of BANKA at 1,005. */
fun buy(
    id: String,
    state: OrderState = OrderState.Open,
    filled: Int = when (state) {
        OrderState.Partial -> 4
        OrderState.Filled -> 10
        else -> 0
    },
    reason: RejectReason? = null,
) = TestOrder(
    side = Side.Buy,
    price = 1_005,
    lots = 10,
    fills = if (filled == 0) emptyList() else listOf(1_005 to filled),
    state = state,
    id = id,
    reason = reason,
)

/** Sets the [orders], from the oldest to the newest, each with the time when it was made. */
fun FakeOrderRepository.setWithTimes(vararg orders: Pair<Instant, TestOrder>) = setOrders(
    orders.map { (time, order) -> order.placed.copy(createdAt = time) }.asReversed(),
    orders.flatMap { (_, order) -> order.toFills() },
)

fun ComposeContentTestRule.showOrders(
    orders: FakeOrderRepository,
    contentPadding: PaddingValues = PaddingValues(),
    onAmend: (ClientOrderId) -> Unit = {},
) {
    val viewModel = OrdersViewModel(SavedStateHandle(), orders)
    setContent {
        LotwiseTheme {
            Surface {
                OrdersScreen(onAmend, contentPadding = contentPadding, viewModel = viewModel)
            }
        }
    }
}
