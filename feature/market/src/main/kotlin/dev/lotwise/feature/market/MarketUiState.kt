package dev.lotwise.feature.market

import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.PriceChange
import kotlinx.collections.immutable.ImmutableList

/** What the market screen shows. */
internal sealed interface MarketUiState {
    data object Loading : MarketUiState

    /** The link is down, and there has not been a price yet. */
    data object NoConnection : MarketUiState

    data class Loaded(val rows: ImmutableList<MarketRow>) : MarketUiState
}

/**
 * One stock of the list. The last price is in [change].
 *
 * The list has its own type, because Compose does not know that the types of `:core:data` never
 * change. It would recompose every row for one new quote.
 */
internal data class MarketRow(val code: StockCode, val name: String, val change: PriceChange)
