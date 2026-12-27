package dev.lotwise.feature.market

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.MarketRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class MarketViewModel @Inject constructor(repository: MarketRepository) : ViewModel() {
    internal val uiState: StateFlow<MarketUiState> get() = TODO()
}
