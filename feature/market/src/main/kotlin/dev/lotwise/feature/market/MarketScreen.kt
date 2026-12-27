package dev.lotwise.feature.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.ChangeText
import dev.lotwise.core.ui.EmptyState
import dev.lotwise.core.ui.ErrorState
import dev.lotwise.core.ui.LoadingState
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceChange
import dev.lotwise.core.ui.PriceFlash
import dev.lotwise.core.ui.formatPlain
import dev.lotwise.core.ui.spoken
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** In a wider row, the eye would lose the line from a name to its price. */
private val MaxRowWidth = 640.dp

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
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MarketContent(state, onStockClick, modifier, contentPadding)
}

@Composable
private fun MarketContent(
    state: MarketUiState,
    onStockClick: (StockCode) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    when (state) {
        MarketUiState.Loading -> LoadingState(modifier.padding(contentPadding))

        MarketUiState.NoConnection -> ErrorState(
            title = stringResource(R.string.market_no_connection_title),
            message = stringResource(R.string.market_no_connection_message),
            modifier = modifier.padding(contentPadding),
        )

        is MarketUiState.Loaded -> if (state.rows.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.market_no_stocks_title),
                message = stringResource(R.string.market_no_stocks_message),
                modifier = modifier.padding(contentPadding),
            )
        } else {
            MarketList(state.rows, onStockClick, modifier, contentPadding)
        }
    }
}

@Composable
private fun MarketList(
    rows: ImmutableList<MarketRow>,
    onStockClick: (StockCode) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(rows, key = { it.code.value }) { row ->
            MarketRowItem(row, onStockClick, Modifier.widthIn(max = MaxRowWidth))
        }
    }
}

@Composable
private fun MarketRowItem(
    row: MarketRow,
    onStockClick: (StockCode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LotwiseTheme.spacing
    val price = row.change.last
    val spoken = stringResource(
        R.string.market_spoken_row,
        row.code.value,
        row.name,
        price.spoken(),
        row.change.spoken(),
    )
    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.market_open_stock)) {
                    onStockClick(row.code)
                }
                .semantics { contentDescription = spoken }
                // The numbers add the missing space, so that a flash is wider than its price.
                .padding(start = spacing.medium, end = spacing.medium - spacing.extraSmall)
                .padding(vertical = spacing.small),
            horizontalArrangement = Arrangement.spacedBy(spacing.small),
        ) {
            // The weight leaves the name only the width that the numbers do not need.
            Column(Modifier.weight(1f)) {
                Text(
                    text = row.code.value,
                    modifier = Modifier.spokenByRow(),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = row.name,
                    modifier = Modifier.spokenByRow(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                val numberModifier =
                    Modifier.padding(horizontal = spacing.extraSmall).spokenByRow()
                PriceFlash(price, Modifier.clip(MaterialTheme.shapes.extraSmall)) {
                    Text(
                        text = price.formatPlain(),
                        modifier = numberModifier,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                ChangeText(row.change, numberModifier, style = MaterialTheme.typography.bodyMedium)
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = spacing.medium))
    }
}

/** Without this, TalkBack reads the text once more after the sentence of its row. */
private fun Modifier.spokenByRow() = semantics { hideFromAccessibility() }

@PreviewLightDark
@Composable
private fun MarketContentPreview() = LotwiseTheme {
    val rows = persistentListOf(
        MarketRow(StockCode("AGRIX"), "Agrix Farms", PriceChange(Price(810), Price(800))),
        MarketRow(StockCode("BANKA"), "Banka Company", PriceChange(Price(995), Price(1_000))),
        MarketRow(StockCode("CACAO"), "Cacao Traders", PriceChange(Price(64), Price(64))),
    )
    Surface { MarketContent(MarketUiState.Loaded(rows), onStockClick = {}) }
}
