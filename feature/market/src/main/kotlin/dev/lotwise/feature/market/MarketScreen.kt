package dev.lotwise.feature.market

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dev.lotwise.core.model.StockCode

/**
 * The list of all stocks with their last prices.
 *
 * The [contentPadding] is the space that the bars of the app cover. The list scrolls behind them.
 */
@Composable
fun MarketScreen(
    onStockClick: (StockCode) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: MarketViewModel = hiltViewModel(),
): Unit = TODO()
