package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.model.ClientOrderId
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class OrdersViewModel @Inject constructor(
    savedState: SavedStateHandle,
    repository: OrderRepository,
) : ViewModel() {
    internal val uiState: StateFlow<OrdersUiState> get() = TODO()

    internal fun chooseTab(tab: OrdersTab): Unit = TODO()

    /** Asks the user whether to cancel the order with this [id]. */
    internal fun askToCancel(id: ClientOrderId): Unit = TODO()

    internal fun keepOrder(): Unit = TODO()

    /** Cancels the order with this [id], if the user has just been asked about it. */
    internal fun cancelOrder(id: ClientOrderId): Unit = TODO()
}
