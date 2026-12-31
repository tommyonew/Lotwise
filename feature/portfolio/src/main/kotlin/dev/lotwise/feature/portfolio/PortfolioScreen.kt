package dev.lotwise.feature.portfolio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LoadingState
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.format
import dev.lotwise.core.ui.formatPlain
import dev.lotwise.core.ui.spoken
import dev.lotwise.core.ui.spokenAsStale
import kotlin.time.Duration
import kotlinx.collections.immutable.persistentListOf

/** In a wider line, the eye would lose the way from a label to its amount. */
private val MaxContentWidth = 640.dp

/**
 * What the account of the user is worth, and the positions in it.
 *
 * The [contentPadding] is the space that the bars of the app cover. The list scrolls behind the one
 * at the bottom. Only the debug variant has the menu that calls [onDropLink] and [onLoseNextReply].
 */
@Composable
fun PortfolioScreen(
    onStockClick: (StockCode) -> Unit,
    onDropLink: (Duration) -> Unit,
    onLoseNextReply: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: PortfolioViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val direction = LocalLayoutDirection.current
    Column(
        modifier = modifier.fillMaxSize().padding(
            start = contentPadding.calculateStartPadding(direction),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(direction),
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // With this space, its text ends where the amounts end.
        val atTheEnd = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth()
            .wrapContentWidth(Alignment.End).padding(end = LotwiseTheme.spacing.extraSmall)
        ConnectionMenu(onDropLink, onLoseNextReply, atTheEnd)
        val bottom = PaddingValues(bottom = contentPadding.calculateBottomPadding())
        when (val shown = state) {
            PortfolioUiState.Loading -> LoadingState(Modifier.padding(bottom))
            is PortfolioUiState.Loaded -> PortfolioList(shown, onStockClick, bottom)
        }
    }
}

@Composable
private fun PortfolioList(
    state: PortfolioUiState.Loaded,
    onStockClick: (StockCode) -> Unit,
    contentPadding: PaddingValues,
) {
    val spacing = LotwiseTheme.spacing
    val content = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth()
    val text = content.padding(horizontal = spacing.medium, vertical = spacing.small)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "figures") { Figures(state, text) }
        if (state.totalValue == null) {
            item(key = "no connection") {
                Text(stringResource(R.string.portfolio_no_connection), text)
            }
        }
        item(key = "title") {
            Text(
                text = stringResource(R.string.portfolio_positions),
                modifier = text.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (state.positions.isEmpty()) {
            item(key = "no positions") {
                Text(
                    text = stringResource(R.string.portfolio_no_positions),
                    modifier = text,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(state.positions, key = { it.code.value }) {
            PositionItem(it, state.isStale && it.worth != null, onStockClick, content)
        }
    }
}

@Composable
private fun PositionItem(
    row: PositionRow,
    isStale: Boolean,
    onStockClick: (StockCode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LotwiseTheme.spacing
    Column(modifier) {
        SideBySide(
            modifier = Modifier
                .clickable(onClickLabel = stringResource(R.string.portfolio_open_stock)) {
                    onStockClick(row.code)
                }
                .spokenAs(row.spoken())
                .spokenAsStale(isStale)
                .padding(horizontal = spacing.medium, vertical = spacing.small),
            first = {
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                val small = MaterialTheme.typography.bodyMedium
                Column {
                    Text(
                        text = row.code.value,
                        modifier = Modifier.spokenByParent(),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(row.name, Modifier.spokenByParent(), color = muted, style = small)
                    Text(row.lotsAtPrice(), Modifier.spokenByParent(), color = muted, style = small)
                }
            },
            second = {
                Column(horizontalAlignment = Alignment.End) {
                    AmountText(
                        amount = row.worth?.value,
                        style = MaterialTheme.typography.titleMedium,
                        color = LotwiseTheme.prices.ofPlain(isStale),
                    )
                    ProfitText(row.worth?.profit, isStale, MaterialTheme.typography.bodyMedium)
                }
            },
        )
        HorizontalDivider(Modifier.padding(horizontal = spacing.medium))
    }
}

@Composable
private fun PositionRow.lotsAtPrice(): String {
    val price = worth?.lastPrice?.formatPlain() ?: stringResource(R.string.portfolio_unknown)
    return if (lots == Lots(1)) {
        stringResource(R.string.portfolio_lot_at_price, price)
    } else {
        stringResource(R.string.portfolio_lots_at_price, lots.format(), price)
    }
}

@Composable
private fun PositionRow.spoken(): String {
    if (worth == null) {
        return stringResource(
            R.string.portfolio_spoken_position_without_price,
            code.value,
            name,
            lots.spoken(),
        )
    }
    val (lastPrice, value, profit) = worth
    return stringResource(
        R.string.portfolio_spoken_position,
        code.value,
        name,
        lots.spoken(),
        lastPrice.spoken(),
        value.spoken(),
        stringResource(
            if (profit.isLoss) R.string.portfolio_spoken_loss else R.string.portfolio_spoken_profit,
            profit.withoutSign().spoken(),
        ),
    )
}

@PreviewLightDark
@Composable
private fun PortfolioPreview() = LotwiseTheme {
    val state = PortfolioUiState.Loaded(
        totalValue = Rupiah(100_003_500),
        availableCash = Rupiah(98_097_150),
        heldCash = Rupiah(901_350),
        realisedProfit = Rupiah(0),
        unrealisedProfit = Rupiah(3_500),
        positions = persistentListOf(
            PositionRow(
                code = StockCode("BANKA"),
                name = "Banka Company",
                lots = Lots(10),
                worth = Worth(Price(1_005), value = Rupiah(1_005_000), profit = Rupiah(3_500)),
            ),
        ),
    )
    Surface { PortfolioList(state, onStockClick = {}, PaddingValues()) }
}
