package dev.lotwise.feature.trade

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dev.lotwise.core.model.ClientOrderId

/** The orders of the user: the open ones, which can be changed or cancelled, and the history. */
@Composable
fun OrdersScreen(
    onAmend: (ClientOrderId) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: OrdersViewModel = hiltViewModel(),
): Unit = TODO()
