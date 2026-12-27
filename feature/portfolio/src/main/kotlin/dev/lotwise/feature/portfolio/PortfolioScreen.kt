package dev.lotwise.feature.portfolio

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dev.lotwise.core.model.StockCode
import kotlin.time.Duration

@Composable
fun PortfolioScreen(
    onStockClick: (StockCode) -> Unit,
    onDropLink: (Duration) -> Unit,
    onLoseNextReply: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: PortfolioViewModel = hiltViewModel(),
) {
    TODO()
}
