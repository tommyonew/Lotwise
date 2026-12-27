package dev.lotwise.feature.trade

import androidx.compose.runtime.Immutable
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.model.Order
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableList

/** What the Orders screen shows. */
internal sealed interface OrdersUiState {
    data object Loading : OrdersUiState

    /**
     * [open] are the orders that can still change, and [history] are the final ones, both from the
     * newest to the oldest. While the user is asked whether to cancel an order, [asked] is that one.
     */
    data class Loaded(
        val tab: OrdersTab,
        val open: ImmutableList<OrderRow>,
        val history: ImmutableList<OrderRow>,
        val asked: OrderRow?,
    ) : OrdersUiState
}

internal enum class OrdersTab { Open, History }

/** An [order] as it is now. Only a rejected one has a [rejectReason], and no final one a [cancel]. */
@Immutable // Compose does not know that an Instant never changes.
internal data class OrderRow(
    val order: Order,
    val createdAt: Instant,
    val rejectReason: RejectReason?,
    val cancel: CancelTry?,
)

/** What became of the last try to cancel an order that is still open. */
internal enum class CancelTry {
    /** The exchange has not answered yet, or it has accepted and the end of the order is to come. */
    OnItsWay,

    /** Nobody knows whether the exchange has the request. */
    NoAnswer,

    /** The exchange has ended the order already, and the app does not know yet how. */
    NotOpen,
}
