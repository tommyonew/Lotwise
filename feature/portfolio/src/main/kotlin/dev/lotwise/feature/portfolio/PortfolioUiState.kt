package dev.lotwise.feature.portfolio

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import kotlinx.collections.immutable.ImmutableList

/** What the portfolio screen shows. */
internal sealed interface PortfolioUiState {
    data object Loading : PortfolioUiState

    /**
     * The [totalValue] and the [unrealisedProfit] are null while the price of a position is not
     * known. That is before the very first connection.
     *
     * With [isStale], the link is down, and what comes from a last price is not live. Without a
     * position that has a price, nothing does: the [totalValue] is then only cash.
     */
    data class Loaded(
        val totalValue: Rupiah?,
        val availableCash: Rupiah,
        val heldCash: Rupiah,
        val realisedProfit: Rupiah,
        val unrealisedProfit: Rupiah?,
        val positions: ImmutableList<PositionRow>,
        val isStale: Boolean = false,
    ) : PortfolioUiState
}

/** The [lots] that the user has of one stock. The [worth] is null while its price is not known. */
internal data class PositionRow(
    val code: StockCode,
    val name: String,
    val lots: Lots,
    val worth: Worth?,
)

/** What all lots of a position are worth at the [lastPrice], and their unrealised [profit]. */
internal data class Worth(val lastPrice: Price, val value: Rupiah, val profit: Rupiah)
