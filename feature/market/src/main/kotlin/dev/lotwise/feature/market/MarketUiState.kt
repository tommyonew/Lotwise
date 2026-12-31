package dev.lotwise.feature.market

import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.PriceChange
import kotlinx.collections.immutable.ImmutableList

/** What the market screen shows. */
internal sealed interface MarketUiState {
    data object Loading : MarketUiState

    /** The link is down, and there has not been a price yet. */
    data object NoConnection : MarketUiState

    /** The exchange has nothing to trade. */
    data object NoStocks : MarketUiState

    /**
     * The [rows] are what is left of the tab after the search, in their order. With [isTabEmpty],
     * there is no stock in the tab at all, whatever the search is. With [isStale], the link is down,
     * and the prices are the last ones from before.
     */
    data class Loaded(
        val view: MarketView,
        val rows: ImmutableList<MarketRow>,
        val isTabEmpty: Boolean = false,
        val isStale: Boolean = false,
    ) : MarketUiState
}

/** What the user has chosen to see. The defaults are the start. */
internal data class MarketView(
    val tab: MarketTab = MarketTab.All,
    /** As it was typed, also with spaces at its ends. */
    val search: String = "",
    val sort: MarketSort = MarketSort.Code,
    val isDescending: Boolean = false,
)

internal enum class MarketTab { All, Watchlist }

internal enum class MarketSort {
    Code,
    Change,

    /** The value of all trades of the session. */
    Value,
}

/**
 * One stock of the list. The last price is in [change].
 *
 * The list has its own type, because Compose does not know that the types of `:core:data` never
 * change. It would recompose every row for one new quote.
 */
internal data class MarketRow(
    val code: StockCode,
    val name: String,
    val change: PriceChange,
    val isInWatchlist: Boolean,
)
