package dev.lotwise.feature.trade

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.EmptyState
import dev.lotwise.core.ui.LoadingState
import dev.lotwise.core.ui.LotwiseTheme
import java.time.ZoneId
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** In a wider row, the eye would lose the line from a code to its price. */
private val MaxRowWidth = 640.dp

/**
 * The orders of the user: the open ones, which can be changed or cancelled, and the history.
 *
 * A tap on "Change" only calls [onAmend]. The [contentPadding] is the space that the bars of the app
 * cover. The list scrolls behind the one at the bottom.
 */
@Composable
fun OrdersScreen(
    onAmend: (ClientOrderId) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: OrdersViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    when (val state = state) {
        OrdersUiState.Loading -> LoadingState(modifier.padding(contentPadding))

        is OrdersUiState.Loaded -> {
            LoadedOrders(
                state = state,
                onTabClick = viewModel::chooseTab,
                onAmend = onAmend,
                onCancel = viewModel::askToCancel,
                modifier = modifier,
                contentPadding = contentPadding,
            )
            state.asked?.let { (order) ->
                CancelDialog(
                    order = order,
                    onCancel = { viewModel.cancelOrder(order.clientOrderId) },
                    onKeep = viewModel::keepOrder,
                )
            }
        }
    }
}

@Composable
private fun LoadedOrders(
    state: OrdersUiState.Loaded,
    onTabClick: (OrdersTab) -> Unit,
    onAmend: (ClientOrderId) -> Unit,
    onCancel: (ClientOrderId) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    // Both are here, so that a tab finds its place again after the other one was open.
    val openList = rememberLazyListState()
    val historyList = rememberLazyListState()
    val direction = LocalLayoutDirection.current
    Column(
        modifier = modifier.fillMaxSize().padding(
            start = contentPadding.calculateStartPadding(direction),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(direction),
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PrimaryTabRow(state.tab.ordinal, Modifier.widthIn(max = MaxRowWidth)) {
            OrdersTab.entries.forEach { tab ->
                Tab(
                    selected = tab == state.tab,
                    onClick = { onTabClick(tab) },
                    text = { Text(stringResource(tab.label)) },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val bottom = PaddingValues(bottom = contentPadding.calculateBottomPadding())
        when {
            state.tab == OrdersTab.Open && state.open.isEmpty() -> EmptyState(
                title = stringResource(R.string.trade_no_open_orders_title),
                message = stringResource(R.string.trade_no_open_orders_message),
                modifier = Modifier.padding(bottom),
            )

            state.tab == OrdersTab.Open ->
                OrderList(state.open, openList, onAmend, onCancel, bottom)

            state.history.isEmpty() -> EmptyState(
                title = stringResource(R.string.trade_no_history_title),
                message = stringResource(R.string.trade_no_history_message),
                modifier = Modifier.padding(bottom),
            )

            else -> OrderList(state.history, historyList, onAmend, onCancel, bottom)
        }
    }
}

@get:StringRes
private val OrdersTab.label
    get() = when (this) {
        OrdersTab.Open -> R.string.trade_open
        OrdersTab.History -> R.string.trade_history
    }

@Composable
private fun OrderList(
    rows: ImmutableList<OrderRow>,
    listState: LazyListState,
    onAmend: (ClientOrderId) -> Unit,
    onCancel: (ClientOrderId) -> Unit,
    contentPadding: PaddingValues,
) {
    // Remembered, because a new object of the same zone would compose all rows again.
    val phoneZone = ZoneId.systemDefault()
    val zone = remember(phoneZone) { phoneZone }
    SideEffect {
        // The list stays at its first row by itself. At the top, that would hide a new order.
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            listState.requestScrollToItem(0)
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = contentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(rows, key = { it.order.clientOrderId.value }) { row ->
            OrderItem(row, zone, onAmend, onCancel, Modifier.widthIn(max = MaxRowWidth))
        }
    }
}

/** Its buttons do not just say "Cancel", which could also mean to leave the question. */
@Composable
private fun CancelDialog(order: Order, onCancel: () -> Unit, onKeep: () -> Unit) = AlertDialog(
    onDismissRequest = onKeep,
    confirmButton = { OrderButton(stringResource(R.string.trade_cancel_yes), onCancel) },
    dismissButton = { OrderButton(stringResource(R.string.trade_cancel_no), onKeep) },
    title = { Text(stringResource(R.string.trade_cancel_title)) },
    text = {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small),
        ) {
            val spoken = order.cancelText(forTalkBack = true)
            Text(order.cancelText(), Modifier.semantics { contentDescription = spoken })
            if (order.filledLots > Lots(0)) {
                val spokenFilled = order.filledStaysText(forTalkBack = true)
                Text(
                    text = order.filledStaysText(),
                    modifier = Modifier.semantics { contentDescription = spokenFilled },
                )
            }
        }
    },
)

@PreviewLightDark
@Composable
private fun OrdersPreview() = LotwiseTheme {
    fun row(id: String, side: Side, filled: Int, state: OrderState, cancel: CancelTry? = null) =
        OrderRow(
            order = Order(
                clientOrderId = ClientOrderId(id),
                code = StockCode("BANKA"),
                side = side,
                limitPrice = Price(1_005),
                lots = Lots(10),
                filledLots = Lots(filled),
                filledValue = Rupiah(filled * 100_500L),
                state = state,
            ),
            createdAt = Instant.fromEpochSeconds(0),
            rejectReason = null,
            cancel = cancel,
        )
    val open = persistentListOf(
        row("1", Side.Buy, filled = 0, OrderState.Sending),
        row("2", Side.Sell, filled = 4, OrderState.Partial),
        row("3", Side.Buy, filled = 0, OrderState.Open, CancelTry.NoAnswer),
    )
    val state = OrdersUiState.Loaded(OrdersTab.Open, open, persistentListOf(), asked = null)
    Surface { LoadedOrders(state, {}, {}, {}) }
}
