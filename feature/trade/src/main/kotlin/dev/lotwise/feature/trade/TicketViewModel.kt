package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlinx.coroutines.flow.StateFlow

/** Where a step button takes a number. */
internal enum class Step { Down, Up }

/**
 * The ticket for one new order. The code and the price are not a [StockCode] and a [Price], because
 * Hilt cannot pass on a value class.
 */
@HiltViewModel(assistedFactory = TicketViewModel.Factory::class)
class TicketViewModel @AssistedInject constructor(
    @Assisted code: String,
    @Assisted side: Side,
    @Assisted price: Int?,
    savedState: SavedStateHandle,
    market: MarketRepository,
    orders: OrderRepository,
) : ViewModel() {
    internal val uiState: StateFlow<TicketUiState> get() = TODO()

    internal fun setSide(side: Side): Unit = TODO()

    internal fun typePrice(text: String): Unit = TODO()

    internal fun typeLots(text: String): Unit = TODO()

    internal fun stepPrice(step: Step): Unit = TODO()

    internal fun stepLots(step: Step): Unit = TODO()

    /** Sets the lots to this [percent] of the most that are possible. */
    internal fun usePercent(percent: Int): Unit = TODO()

    /** Sends the order that is in the ticket, unless one is on its way or placed already. */
    internal fun place(): Unit = TODO()

    @AssistedFactory
    interface Factory {
        fun create(code: String, side: Side, price: Int?): TicketViewModel
    }
}
