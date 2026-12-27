package dev.lotwise.feature.market

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.Latest
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.PriceChange
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class MarketViewModel @Inject constructor(
    savedState: SavedStateHandle,
    repository: MarketRepository,
) : ViewModel() {
    private val stocks = repository.stocks.sortedBy { it.code.value }

    internal val uiState: StateFlow<MarketUiState> = repository.quotes
        .map(::toUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MarketUiState.Loading)

    internal fun chooseTab(tab: MarketTab): Unit = TODO("$tab")

    internal fun search(text: String): Unit = TODO(text)

    internal fun chooseSort(sort: MarketSort): Unit = TODO("$sort")

    internal fun setStar(code: StockCode, isInWatchlist: Boolean): Unit =
        TODO("$code $isInWatchlist")

    private fun toUiState(latest: Latest<ImmutableMap<StockCode, StockQuote>>): MarketUiState {
        val quotes = latest.value
        return when {
            quotes != null -> MarketUiState.Loaded(rows(quotes))
            latest.downSince != null -> MarketUiState.NoConnection
            else -> MarketUiState.Loading
        }
    }

    private fun rows(quotes: Map<StockCode, StockQuote>) = stocks.mapNotNull { stock ->
        quotes[stock.code]?.let { quote ->
            MarketRow(stock.code, stock.name, PriceChange(quote.price, quote.reference))
        }
    }.toImmutableList()
}
