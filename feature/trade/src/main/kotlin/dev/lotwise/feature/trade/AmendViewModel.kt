package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel(assistedFactory = AmendViewModel.Factory::class)
class AmendViewModel @AssistedInject constructor(
    @Assisted id: String,
    savedState: SavedStateHandle,
    market: MarketRepository,
    orders: OrderRepository,
) : ViewModel() {
    internal val uiState: StateFlow<TicketUiState> get() = TODO()

    internal fun typePrice(text: String): String = TODO()

    internal fun typeLots(text: String): String = TODO()

    internal fun stepPrice(step: Step): String = TODO()

    internal fun stepLots(step: Step): String = TODO()

    internal fun usePercent(percent: Int): String = TODO()

    internal fun place(): Unit = TODO()

    @AssistedFactory
    interface Factory {
        fun create(id: String): AmendViewModel
    }
}
