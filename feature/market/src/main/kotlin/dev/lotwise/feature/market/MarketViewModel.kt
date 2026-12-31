package dev.lotwise.feature.market

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.Latest
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.StockInfo
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.PriceChange
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@HiltViewModel
class MarketViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: MarketRepository,
) : ViewModel() {
    private val stocks = repository.stocks.sortedBy { it.code.value }

    private val view = MutableStateFlow(
        MarketView(
            tab = savedState[TAB] ?: MarketTab.All,
            search = savedState[SEARCH] ?: "",
            sort = savedState[SORT] ?: MarketSort.Code,
            isDescending = savedState[DESCENDING] ?: false,
        ),
    )

    /**
     * It is null until it is known for the first time, so that a lost connection can be shown before
     * that. When the user comes back to the list, the last one is there at once.
     */
    private val watchlist = repository.watchlist
        .stateIn<Set<StockCode>?>(viewModelScope, SharingStarted.WhileSubscribed(), null)

    internal val uiState: StateFlow<MarketUiState> = combine(
        repository.quotes,
        watchlist,
        view,
        ::toUiState,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MarketUiState.Loading)

    /** It lets in one tap on a star after the other, in their order. */
    private val starTaps = Mutex()

    internal fun chooseTab(tab: MarketTab) = update(view.value.copy(tab = tab))

    internal fun search(text: String) = update(view.value.copy(search = text))

    /** Another choice of the same [sort] turns the order around. */
    internal fun chooseSort(sort: MarketSort) {
        val now = view.value
        val isDescending = if (sort == now.sort) !now.isDescending else sort != MarketSort.Code
        update(now.copy(sort = sort, isDescending = isDescending))
    }

    internal fun setStar(code: StockCode, isInWatchlist: Boolean) {
        viewModelScope.launch {
            starTaps.withLock {
                if (isInWatchlist) {
                    repository.addToWatchlist(code)
                } else {
                    repository.removeFromWatchlist(code)
                }
            }
        }
    }

    private fun update(view: MarketView) {
        savedState[TAB] = view.tab
        savedState[SEARCH] = view.search
        savedState[SORT] = view.sort
        savedState[DESCENDING] = view.isDescending
        this.view.value = view
    }

    private fun toUiState(
        latest: Latest<ImmutableMap<StockCode, StockQuote>>,
        watchlist: Set<StockCode>?,
        view: MarketView,
    ): MarketUiState {
        val quotes = latest.value
        return when {
            quotes == null && latest.downSince != null -> MarketUiState.NoConnection
            quotes == null || watchlist == null -> MarketUiState.Loading
            quotes.isEmpty() -> MarketUiState.NoStocks
            else -> loaded(quotes, watchlist, view, isStale = latest.downSince != null)
        }
    }

    private fun loaded(
        quotes: Map<StockCode, StockQuote>,
        watchlist: Set<StockCode>,
        view: MarketView,
        isStale: Boolean,
    ): MarketUiState.Loaded {
        val inTab = stocks.mapNotNull { stock ->
            quotes[stock.code]?.let { ListedStock(stock, it, stock.code in watchlist) }
        }.filter { view.tab == MarketTab.All || it.isInWatchlist }
        val search = view.search.trim()
        val order = if (view.isDescending) view.sort.order.reversed() else view.sort.order
        return MarketUiState.Loaded(
            view = view,
            // Sorting keeps the order of equal stocks, which is that of their codes.
            rows = inTab.filter { it.matches(search) }.sortedWith(order)
                .map { it.toRow() }
                .toImmutableList(),
            isTabEmpty = inTab.isEmpty(),
            isStale = isStale,
        )
    }

    private companion object {
        const val TAB = "tab"
        const val SEARCH = "search"
        const val SORT = "sort"
        const val DESCENDING = "descending"
    }
}

private class ListedStock(val info: StockInfo, val quote: StockQuote, val isInWatchlist: Boolean) {
    fun matches(search: String) = info.code.value.contains(search, ignoreCase = true) ||
        info.name.contains(search, ignoreCase = true)

    fun toRow() = MarketRow(
        code = info.code,
        name = info.name,
        change = PriceChange(quote.price, quote.reference),
        isInWatchlist = isInWatchlist,
    )
}

/** From the lowest to the highest. */
private val MarketSort.order: Comparator<ListedStock>
    get() = when (this) {
        MarketSort.Code -> compareBy { it.info.code.value }
        MarketSort.Change -> Comparator { a, b -> compareChanges(a.quote, b.quote) }
        MarketSort.Value -> compareBy { it.quote.value }
    }

/**
 * Compares the exact percentages. Two that look equal on the screen can still differ.
 *
 * `a.price / a.reference < b.price / b.reference` is the same as the products below, which need no
 * rounding.
 */
private fun compareChanges(a: StockQuote, b: StockQuote): Int {
    val left = a.price.value.toLong() * b.reference.value
    val right = b.price.value.toLong() * a.reference.value
    return left.compareTo(right)
}
