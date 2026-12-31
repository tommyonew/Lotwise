package dev.lotwise.feature.portfolio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.Latest
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.model.Account
import dev.lotwise.core.model.Position
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.model.times
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class PortfolioViewModel @Inject constructor(orders: OrderRepository, market: MarketRepository) :
    ViewModel() {
    private val names = market.stocks.associate { it.code to it.name }

    /** Made from one account and one set of quotes, so that the sums always fit the rows. */
    internal val uiState: StateFlow<PortfolioUiState> =
        combine(orders.ordersAndAccount, market.quotes) { ordersAndAccount, quotes ->
            toUiState(ordersAndAccount.account, quotes)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PortfolioUiState.Loading)

    private fun toUiState(
        account: Account,
        latest: Latest<ImmutableMap<StockCode, StockQuote>>,
    ): PortfolioUiState {
        val quotes = latest.value
        if (quotes == null && latest.downSince == null) return PortfolioUiState.Loading

        val rows = account.positions.map { it.toRow(quotes?.get(it.code)?.price) }
        return PortfolioUiState.Loaded(
            // The held cash is a part of the cash and still belongs to the user.
            totalValue = rows.sumFrom(account.cash) { it.value },
            availableCash = account.availableCash,
            heldCash = account.heldCash,
            realisedProfit = account.realisedProfit,
            unrealisedProfit = rows.sumFrom(Rupiah(0)) { it.profit },
            positions = rows.toImmutableList(),
            isStale = latest.downSince != null && rows.any { it.worth != null },
        )
    }

    /** Every order is for a stock of the exchange, so every position has a name. */
    private fun Position.toRow(lastPrice: Price?) = PositionRow(
        code = code,
        name = names.getValue(code),
        lots = lots,
        worth = lastPrice?.let { Worth(it, it * lots, unrealisedProfit(it)) },
    )
}

/** The [start] and the [amount] of every row, or null when one of the prices is not known. */
private fun List<PositionRow>.sumFrom(start: Rupiah, amount: (Worth) -> Rupiah): Rupiah? {
    val worths = map { it.worth ?: return null }
    return worths.fold(start) { sum, worth -> sum + amount(worth) }
}
