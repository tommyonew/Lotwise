package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode

/**
 * One stock with its prices of the day and its order book.
 *
 * The [contentPadding] is the space that the bars of the app cover. The content scrolls behind the
 * upper one, and the buttons stay above the lower one.
 */
@Composable
fun StockScreen(
    code: StockCode,
    onPriceClick: (Price) -> Unit,
    onBuy: () -> Unit,
    onSell: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: StockViewModel = TODO(),
) {
    TODO()
}
