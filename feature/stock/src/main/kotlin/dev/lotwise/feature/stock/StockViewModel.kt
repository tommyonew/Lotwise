package dev.lotwise.feature.stock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.Latest
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.PriceLevel
import dev.lotwise.core.data.StockDetails
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.PriceChange
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The levels that the screen shows of each side of the book. */
internal const val MAX_LEVELS = 5

private const val MAX_TRADES = 100

/**
 * The state of the stock with this [code]. It is a text, because Hilt cannot pass on a value class
 * such as [StockCode].
 */
@HiltViewModel(assistedFactory = StockViewModel.Factory::class)
class StockViewModel @AssistedInject constructor(
    @Assisted code: String,
    repository: MarketRepository,
) : ViewModel() {
    private val stock = repository.stocks.first { it.code.value == code }

    internal val uiState: StateFlow<StockUiState> = repository.stock(stock.code)
        .map(::toUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StockUiState.Loading)

    private fun toUiState(latest: Latest<StockDetails>): StockUiState {
        val details = latest.value
        return when {
            details != null -> loaded(details)
            latest.downSince != null -> StockUiState.NoConnection
            else -> StockUiState.Loading
        }
    }

    private fun loaded(details: StockDetails): StockUiState {
        val (quote, book, trades) = details
        return StockUiState.Loaded(
            header = StockHeader(
                code = stock.code,
                name = stock.name,
                change = PriceChange(quote.price, quote.reference),
                open = quote.open,
                high = quote.high,
                low = quote.low,
            ),
            candles = persistentListOf(),
            book = OrderBook(bids = shown(book.bids), offers = shown(book.offers)),
            // Not sorted by time, because the clock of the phone can be set back.
            trades = trades.take(MAX_TRADES)
                .map { Trade(it.number, it.price, it.lots, it.at) }
                .toImmutableList(),
        )
    }

    private fun shown(levels: List<PriceLevel>) =
        levels.take(MAX_LEVELS).map { BookLevel(it.price, it.lots) }.toImmutableList()

    @AssistedFactory
    interface Factory {
        fun create(code: String): StockViewModel
    }
}
