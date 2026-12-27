package dev.lotwise.feature.trade

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.ui.ErrorState
import dev.lotwise.core.ui.LoadingState
import dev.lotwise.core.ui.LotwiseTheme

/**
 * The ticket that changes the open order with this [id]. An id that no order has is a mistake, and
 * throws.
 *
 * It calls [onDone] once: as soon as the order has the new numbers, or with the "Close" button when the
 * order has ended before that. Everything else that [OrderTicket] says about its size and its
 * `ViewModelStoreOwner` is the same here.
 */
@Composable
fun AmendTicket(
    id: ClientOrderId,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AmendViewModel = hiltViewModel<AmendViewModel, AmendViewModel.Factory>(
        key = id.value,
    ) { it.create(id.value) },
) {
    key(viewModel) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        when (val content = state.content) {
            TicketContent.Loading -> LoadingState(modifier)

            TicketContent.NoConnection -> ErrorState(
                title = stringResource(R.string.trade_no_connection_title),
                message = stringResource(R.string.trade_no_connection_message),
                modifier = modifier,
            )

            is TicketContent.Form -> TicketForm(
                form = content,
                onSideChange = {},
                onPriceType = viewModel::typePrice,
                onPriceStep = viewModel::stepPrice,
                onLotsType = viewModel::typeLots,
                onLotsStep = viewModel::stepLots,
                onPercentClick = viewModel::usePercent,
                onPlace = viewModel::place,
                priceNow = viewModel::priceDigits,
                lotsNow = viewModel::lotsDigits,
                modifier = modifier,
            )

            is TicketContent.Ended ->
                EndedOrder(content, onClose = { viewModel.reportOnce(onDone) }, modifier)
        }
        if (state.isFinished) {
            val currentOnDone by rememberUpdatedState(onDone)
            LaunchedEffect(Unit) { viewModel.reportOnce(currentOnDone) }
        }
    }
}

/** The side of the [order], which cannot change, and how much of it is filled. */
@Composable
internal fun OrderLine(order: Order) = FlowRow(
    modifier = Modifier.semantics(mergeDescendants = true) {},
    horizontalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small),
    itemVerticalAlignment = Alignment.CenterVertically,
) {
    SideLabel(order.side)
    if (order.filledLots > Lots(0)) {
        val spoken = order.lotsText(forTalkBack = true)
        Text(
            text = order.lotsText(),
            modifier = Modifier.semantics { contentDescription = spoken },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun EndedOrder(ended: TicketContent.Ended, onClose: () -> Unit, modifier: Modifier) =
    TicketColumn(modifier) {
        TicketHeader(ended.order.code, ended.name)
        OrderLine(ended.order)
        // It takes the place of the form, so TalkBack reads it as soon as it appears.
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(
                text = stringResource(ended.order.state.label),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.trade_change_ended))
        }
        Button(onClose, Modifier.fillMaxWidth().heightIn(min = MinTouchSize)) {
            Text(stringResource(R.string.trade_close))
        }
    }
