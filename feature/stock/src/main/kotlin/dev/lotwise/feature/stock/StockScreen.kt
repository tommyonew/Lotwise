package dev.lotwise.feature.stock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.ErrorState
import dev.lotwise.core.ui.LoadingState
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceChange
import java.time.ZoneId
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf

/** In a wider line, the eye would lose the way from a label to its value. */
private val MaxContentWidth = 640.dp

/**
 * One stock with its prices of the day, its chart, its order book and its latest trades.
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
    // Without the key, a second stock would get the view model of the first one.
    viewModel: StockViewModel = hiltViewModel<StockViewModel, StockViewModel.Factory>(
        key = code.value,
    ) { it.create(code.value) },
) {
    // Another stock starts from the top and without a flash. Without the key, its first frame would
    // also still have the prices of the stock before.
    key(code) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        StockContent(state, onPriceClick, onBuy, onSell, modifier, contentPadding)
    }
}

/** The [listState] is where the user has scrolled to. */
@Composable
internal fun StockContent(
    state: StockUiState,
    onPriceClick: (Price) -> Unit,
    onBuy: () -> Unit,
    onSell: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    listState: LazyListState = rememberLazyListState(),
) {
    when (state) {
        StockUiState.Loading -> LoadingState(modifier.padding(contentPadding))

        StockUiState.NoConnection -> ErrorState(
            title = stringResource(R.string.stock_no_connection_title),
            message = stringResource(R.string.stock_no_connection_message),
            modifier = modifier.padding(contentPadding),
        )

        is StockUiState.Loaded ->
            LoadedStock(state, onPriceClick, onBuy, onSell, modifier, contentPadding, listState)
    }
}

@Composable
private fun LoadedStock(
    state: StockUiState.Loaded,
    onPriceClick: (Price) -> Unit,
    onBuy: () -> Unit,
    onSell: () -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
    listState: LazyListState,
) {
    val direction = LocalLayoutDirection.current
    val start = contentPadding.calculateStartPadding(direction)
    val end = contentPadding.calculateEndPadding(direction)
    // Remembered, because a new object of the same zone would compose the chart and all trades again.
    val phoneZone = ZoneId.systemDefault()
    val zone = remember(phoneZone) { phoneZone }
    Column(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            state = listState,
            contentPadding = PaddingValues(
                start = start,
                top = contentPadding.calculateTopPadding(),
                end = end,
                bottom = LotwiseTheme.spacing.medium,
            ),
        ) {
            item(key = "header") {
                StockHeaderSection(state.header, state.isStale, Modifier.centeredContent())
            }
            item(key = "chart") {
                CandleChart(state.candles, zone, Modifier.centeredContent())
            }
            item(key = "book") {
                OrderBookSection(
                    book = state.book,
                    isStale = state.isStale,
                    onPriceClick = onPriceClick,
                    modifier = Modifier.centeredContent(),
                )
            }
            item(key = "trades") {
                TradesTitle(
                    isEmpty = state.trades.isEmpty(),
                    modifier = Modifier.centeredContent(LotwiseTheme.spacing.extraSmall),
                )
            }
            // With the number as the key, the list stays where it is when new trades come in above
            // the one at its top edge.
            items(state.trades, key = { it.number }) { trade ->
                TradeRow(trade, zone, Modifier.centeredContent(LotwiseTheme.spacing.extraSmall))
            }
        }
        val bottom = contentPadding.calculateBottomPadding()
        BuyAndSell(onBuy, onSell, PaddingValues(start = start, end = end, bottom = bottom))
    }
}

@Composable
private fun BuyAndSell(onBuy: () -> Unit, onSell: () -> Unit, contentPadding: PaddingValues) {
    // Another colour than the content, which scrolls out of sight behind it.
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.padding(contentPadding).centeredContent(),
            horizontalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.medium),
        ) {
            val buttonModifier = Modifier.weight(1f).heightIn(min = 48.dp)
            Button(onBuy, buttonModifier) { Text(stringResource(R.string.stock_buy)) }
            // In the grey of Material, it would look disabled beside the other one.
            val color = MaterialTheme.colorScheme.primary
            OutlinedButton(
                onClick = onSell,
                modifier = buttonModifier,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
                border = BorderStroke(1.dp, color),
            ) { Text(stringResource(R.string.stock_sell)) }
        }
    }
}

/**
 * In the middle of a wide screen, and with a distance to the edges of a narrow one. The [vertical]
 * distance is that to the content above and below.
 */
private fun Modifier.centeredContent(vertical: Dp = LotwiseTheme.spacing.medium) = fillMaxWidth()
    .wrapContentWidth()
    .widthIn(max = MaxContentWidth)
    .padding(horizontal = LotwiseTheme.spacing.medium, vertical = vertical)

@PreviewLightDark
@Composable
private fun StockContentPreview() = LotwiseTheme {
    val header = StockHeader(
        code = StockCode("BANKA"),
        name = "Banka Company",
        change = PriceChange(last = Price(1_005), reference = Price(1_000)),
        open = Price(1_010),
        high = Price(1_030),
        low = Price(990),
    )
    val book = OrderBook(
        bids = persistentListOf(
            BookLevel(Price(1_000), Lots(120)),
            BookLevel(Price(995), Lots(64)),
        ),
        offers = persistentListOf(BookLevel(Price(1_005), Lots(1_340))),
    )
    val trades = persistentListOf(
        Trade(number = 2, Price(1_005), Lots(1_174), at = Instant.fromEpochSeconds(9)),
        Trade(number = 1, Price(1_000), Lots(12), at = Instant.fromEpochSeconds(5)),
    )
    val candles = persistentListOf(
        Candle(
            start = Instant.fromEpochSeconds(0),
            open = Price(1_000),
            high = Price(1_010),
            low = Price(995),
            close = Price(1_005),
            lots = Lots(1_186),
        ),
    )
    Surface { StockContent(StockUiState.Loaded(header, candles, book, trades), {}, {}, {}) }
}
