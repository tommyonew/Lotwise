package dev.lotwise.feature.trade

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dev.lotwise.core.model.ClientOrderId

@Composable
fun AmendTicket(
    id: ClientOrderId,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AmendViewModel = hiltViewModel<AmendViewModel, AmendViewModel.Factory>(
        key = id.value,
    ) { it.create(id.value) },
): Unit = TODO()
