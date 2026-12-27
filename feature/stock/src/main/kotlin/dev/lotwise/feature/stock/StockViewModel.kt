package dev.lotwise.feature.stock

import androidx.lifecycle.ViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.MarketRepository
import kotlinx.coroutines.flow.StateFlow

/**
 * The state of the stock with this [code]. It is a text, because Hilt cannot pass on a value class
 * such as `StockCode`.
 */
@HiltViewModel(assistedFactory = StockViewModel.Factory::class)
class StockViewModel @AssistedInject constructor(
    @Assisted code: String,
    repository: MarketRepository,
) : ViewModel() {
    internal val uiState: StateFlow<StockUiState>
        get() = TODO()

    @AssistedFactory
    interface Factory {
        fun create(code: String): StockViewModel
    }
}
