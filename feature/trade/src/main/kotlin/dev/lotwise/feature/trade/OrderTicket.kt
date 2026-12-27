package dev.lotwise.feature.trade

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode

@Composable
fun OrderTicket(
    code: StockCode,
    side: Side,
    price: Price?,
    onPlaced: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TicketViewModel = hiltViewModel<TicketViewModel, TicketViewModel.Factory> {
        it.create(code.value, side, price?.value)
    },
): Unit = TODO()
