package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.data.OrdersAndAccount
import dev.lotwise.core.model.ClientOrderId
import javax.inject.Inject
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Everything here runs on the main thread, so a tap sees what the one before it has done. */
@HiltViewModel
class OrdersViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: OrderRepository,
) : ViewModel() {
    private val view = MutableStateFlow(
        OrdersView(
            tab = savedState[TAB] ?: OrdersTab.Open,
            asked = savedState.get<String>(ASKED)?.let(::ClientOrderId),
        ),
    )

    internal val uiState: StateFlow<OrdersUiState> =
        combine(repository.ordersAndAccount, view, ::toUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrdersUiState.Loading)

    internal fun chooseTab(tab: OrdersTab) = update(view.value.copy(tab = tab))

    /** Asks the user whether to cancel the order with this [id], unless that is on its way. */
    internal fun askToCancel(id: ClientOrderId) {
        if (view.value.tries[id] != CancelTry.OnItsWay) update(view.value.copy(asked = id))
    }

    internal fun keepOrder() = update(view.value.copy(asked = null))

    /** Cancels the order with this [id], if the user has just been asked about it. */
    internal fun cancelOrder(id: ClientOrderId) {
        if (view.value.asked != id) return
        keepOrder()
        setTry(id, CancelTry.OnItsWay)
        viewModelScope.launch {
            when (repository.cancel(id)) {
                // It is still on its way: the end of the order comes with the orders.
                OrderAnswer.Accepted -> Unit

                OrderAnswer.Unknown -> setTry(id, CancelTry.NoAnswer)

                OrderAnswer.NotOpen -> setTry(id, CancelTry.NotOpen)
            }
        }
    }

    private fun setTry(id: ClientOrderId, result: CancelTry) =
        update(view.value.copy(tries = view.value.tries + (id to result)))

    private fun update(view: OrdersView) {
        savedState[TAB] = view.tab
        savedState[ASKED] = view.asked?.value
        this.view.value = view
    }

    private fun toUiState(now: OrdersAndAccount, view: OrdersView): OrdersUiState {
        val (history, open) = now.orders.map { placed ->
            val order = placed.order
            OrderRow(
                order = order,
                createdAt = placed.createdAt,
                rejectReason = placed.rejectReason,
                cancel = view.tries[order.clientOrderId].takeUnless { order.state.isFinal },
            )
        }.partition { it.order.state.isFinal }
        return OrdersUiState.Loaded(
            tab = view.tab,
            open = open.toImmutableList(),
            history = history.toImmutableList(),
            // An order that has ended in the meantime is not found, and that ends the question.
            asked = open.find { it.order.clientOrderId == view.asked },
        )
    }

    private companion object {
        const val TAB = "tab"
        const val ASKED = "asked"
    }
}

/** What the user has chosen, is just [asked] about, and has tried to cancel since the app started. */
private data class OrdersView(
    val tab: OrdersTab,
    val asked: ClientOrderId?,
    val tries: Map<ClientOrderId, CancelTry> = emptyMap(),
)
