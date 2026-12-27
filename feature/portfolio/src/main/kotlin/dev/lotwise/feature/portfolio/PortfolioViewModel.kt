package dev.lotwise.feature.portfolio

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class PortfolioViewModel @Inject constructor(orders: OrderRepository, market: MarketRepository) :
    ViewModel() {
    internal val uiState: StateFlow<PortfolioUiState> get() = TODO()
}
