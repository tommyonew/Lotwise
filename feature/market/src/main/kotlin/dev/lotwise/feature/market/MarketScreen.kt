package dev.lotwise.feature.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
import dev.lotwise.core.ui.R as UiR
import dev.lotwise.core.ui.formatPlain
import dev.lotwise.core.ui.spoken
import kotlinx.collections.immutable.persistentListOf

/** In a wider row, the eye would lose the line from a name to its price. */
private val MaxRowWidth = 640.dp

/** Of the bar on the row of the open stock. It fits into the free space beside the text. */
private val MarkWidth = 4.dp

/**
 * All stocks or the watchlist with their last prices, a search and a sort.
 *
 * The row of the [openStock] is marked. It is the one that the user sees beside the list, if any.
 *
 * The [contentPadding] is the space that the bars of the app cover. The list scrolls behind the one
 * at the bottom.
 */
@Composable
fun MarketScreen(
    onStockClick: (StockCode) -> Unit,
    modifier: Modifier = Modifier,
    openStock: StockCode? = null,
    contentPadding: PaddingValues = PaddingValues(),
    viewModel: MarketViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MarketContent(
        state = state,
        openStock = openStock,
        onStockClick = onStockClick,
        onStarChange = viewModel::setStar,
        onTabClick = viewModel::chooseTab,
        onSearch = viewModel::search,
        onSortClick = viewModel::chooseSort,
        modifier = modifier,
        contentPadding = contentPadding,
    )
}

@Composable
private fun MarketContent(
    state: MarketUiState,
    openStock: StockCode?,
    onStockClick: (StockCode) -> Unit,
    onStarChange: (StockCode, Boolean) -> Unit,
    onTabClick: (MarketTab) -> Unit,
    onSearch: (String) -> Unit,
    onSortClick: (MarketSort) -> Unit,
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

        MarketUiState.NoStocks -> EmptyState(
            title = stringResource(R.string.market_no_stocks_title),
            message = stringResource(R.string.market_no_stocks_message),
            modifier = modifier.padding(contentPadding),
        )

        is MarketUiState.Loaded -> LoadedMarket(
            state = state,
            openStock = openStock,
            onStockClick = onStockClick,
            onStarChange = onStarChange,
            onTabClick = onTabClick,
            onSearch = onSearch,
            onSortClick = onSortClick,
            modifier = modifier,
            contentPadding = contentPadding,
        )
    }
}

@Composable
private fun LoadedMarket(
    state: MarketUiState.Loaded,
    openStock: StockCode?,
    onStockClick: (StockCode) -> Unit,
    onStarChange: (StockCode, Boolean) -> Unit,
    onTabClick: (MarketTab) -> Unit,
    onSearch: (String) -> Unit,
    onSortClick: (MarketSort) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val searchField = remember { TextFieldState(state.view.search) }
    FollowSearch(searchField, onSearch)
    val focusManager = LocalFocusManager.current
    var isTyping by remember { mutableStateOf(false) }
    val direction = LocalLayoutDirection.current
    val bottom = contentPadding.calculateBottomPadding()
    val listState = rememberLazyListState()
    val place = remember(listState) { ControlsPlace(listState) }
    ControlsAndList(
        place = place,
        bottom = bottom,
        rowHeight = usualRowHeight(),
        isInUse = { isTyping },
        modifier = modifier.fillMaxSize().padding(
            start = contentPadding.calculateStartPadding(direction),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(direction),
        ),
    ) {
        MarketControls(
            view = state.view,
            searchField = searchField,
            onTabClick = onTabClick,
            onSortClick = onSortClick,
            modifier = Modifier
                .widthIn(max = MaxRowWidth)
                .onFocusChanged { isTyping = it.hasFocus }
                .then(OnList(place)),
        )
        MarketList(
            state = state,
            openStock = openStock,
            onStockClick = { code ->
                // This closes the keyboard too. A row that was opened with a key has the focus
                // itself, and keeps it.
                if (isTyping) focusManager.clearFocus()
                onStockClick(code)
            },
            onStarChange = onStarChange,
            onClearSearch = searchField::clearText,
            place = place,
            bottom = bottom,
        )
    }
}

/** An estimate for a name on one line. It does not depend on the rows that are there at the moment. */
@Composable
private fun usualRowHeight(): Dp {
    val typography = MaterialTheme.typography
    val text = with(LocalDensity.current) {
        typography.titleMedium.lineHeight.toDp() + typography.bodyMedium.lineHeight.toDp()
    }
    return text + LotwiseTheme.spacing.small * 2 + DividerDefaults.Thickness
}

/**
 * Tells the view model every text of the [field], whether it comes from a keyboard, a button or an
 * undo. Nothing goes the other way, because a state that comes late would undo what was typed since.
 */
@Composable
private fun FollowSearch(field: TextFieldState, onSearch: (String) -> Unit) {
    val currentOnSearch by rememberUpdatedState(onSearch)
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { currentOnSearch(it) }
    }
}

/**
 * What is there in place of the rows. It looks like EmptyState of :core:ui, which scrolls by itself, so
 * it does not belong in a list.
 */
@Composable
private fun NoRows(state: MarketUiState.Loaded, onClearSearch: () -> Unit, modifier: Modifier) {
    val spacing = LotwiseTheme.spacing
    val (title, message) = when {
        state.isTabEmpty ->
            R.string.market_watchlist_empty_title to R.string.market_watchlist_empty_message

        state.view.tab == MarketTab.All ->
            R.string.market_no_match_title to R.string.market_no_match_message

        else -> R.string.market_no_match_title to R.string.market_no_match_in_watchlist_message
    }
    Column(
        modifier = modifier.fillMaxWidth().padding(spacing.large),
        verticalArrangement = Arrangement.spacedBy(spacing.large, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(spacing.small),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(title),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(message, state.view.search.trim()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (!state.isTabEmpty) {
            Button(onClearSearch) {
                Text(stringResource(R.string.market_clear_search), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun MarketList(
    state: MarketUiState.Loaded,
    openStock: StockCode?,
    onStockClick: (StockCode) -> Unit,
    onStarChange: (StockCode, Boolean) -> Unit,
    onClearSearch: () -> Unit,
    place: ControlsPlace,
    bottom: Dp,
) {
    val rows = place.list.steadyOrder(state.rows, state.view, place::startOffset)
    // Rows go on behind the bar. A message ends above it, where a key or TalkBack brings its button.
    val (below, inList) = if (rows.isEmpty()) bottom to 0.dp else 0.dp to bottom
    LazyColumn(
        modifier = Modifier.padding(bottom = below).belowControls(place),
        state = place.list,
        contentPadding = rememberListPadding(place, inList),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (rows.isEmpty()) {
            // In the list, so that it scrolls together with the controls where these do.
            item(key = "no rows") { NoRows(state, onClearSearch, Modifier.fillSpaceBelow(place)) }
        }
        items(rows, key = { it.code.value }) { row ->
            MarketRowItem(
                row = row,
                isOpen = row.code == openStock,
                isStale = state.isStale,
                onStockClick = onStockClick,
                onStarChange = onStarChange,
                modifier = Modifier.widthIn(max = MaxRowWidth),
            )
        }
    }
}

@Composable
private fun MarketRowItem(
    row: MarketRow,
    isOpen: Boolean,
    isStale: Boolean,
    onStockClick: (StockCode) -> Unit,
    onStarChange: (StockCode, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LotwiseTheme.spacing
    val prices = LotwiseTheme.prices
    val price = row.change.last
    val spoken = stringResource(
        R.string.market_spoken_row,
        row.code.value,
        row.name,
        price.spoken(),
        row.change.spoken(),
    )
    // Compose only passes on one state, and would leave out that the row is selected.
    val notLive = when {
        !isStale -> null
        isOpen -> stringResource(R.string.market_selected_not_live)
        else -> stringResource(UiR.string.ui_not_live)
    }
    Column(if (isOpen) modifier.marked() else modifier) {
        // With this space, the star itself ends where the line below ends.
        Row(
            Modifier.padding(end = spacing.extraSmall),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClickLabel = stringResource(R.string.market_open_stock)) {
                        onStockClick(row.code)
                    }
                    .semantics {
                        contentDescription = spoken
                        // Not false for the others: TalkBack would say "not selected" on each.
                        if (isOpen) selected = true
                        if (notLive != null) stateDescription = notLive
                    }
                    .padding(start = spacing.medium)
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
                    // The space of the numbers themselves, so that a flash is wider than its price.
                    val numberModifier =
                        Modifier.padding(horizontal = spacing.extraSmall).spokenByRow()
                    PriceFlash(price, Modifier.clip(MaterialTheme.shapes.extraSmall)) {
                        Text(
                            text = price.formatPlain(),
                            modifier = numberModifier,
                            color = prices.ofPlain(isStale),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    ChangeText(
                        row.change,
                        numberModifier,
                        color = prices.of(row.change.direction, isStale),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Star(row.code, row.isInWatchlist, onStarChange)
        }
        HorizontalDivider(Modifier.padding(horizontal = spacing.medium))
    }
}

/** It shows what the repository says, so a tap changes it only when the watchlist has changed. */
@Composable
private fun Star(
    code: StockCode,
    isInWatchlist: Boolean,
    onStarChange: (StockCode, Boolean) -> Unit,
) {
    IconToggleButton(
        checked = isInWatchlist,
        onCheckedChange = { onStarChange(code, it) },
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            painter = painterResource(
                if (isInWatchlist) UiR.drawable.ic_star_full else UiR.drawable.ic_star_empty,
            ),
            contentDescription = stringResource(R.string.market_star, code.value),
        )
    }
}

/** Another background, and a bar at the start for those who do not see the colour. */
@Composable
private fun Modifier.marked(): Modifier {
    val colors = MaterialTheme.colorScheme
    return drawBehind {
        drawRect(colors.primaryContainer)
        val bar = Size(MarkWidth.toPx(), size.height)
        val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - bar.width
        drawRect(colors.primary, Offset(start, 0f), bar)
    }
}

/** Without this, TalkBack reads the text once more after the sentence of its row. */
private fun Modifier.spokenByRow() = semantics { hideFromAccessibility() }

@PreviewLightDark
@Composable
private fun MarketContentPreview() = LotwiseTheme {
    fun row(code: String, name: String, last: Int, reference: Int, isInWatchlist: Boolean = false) =
        MarketRow(
            StockCode(code),
            name,
            PriceChange(Price(last), Price(reference)),
            isInWatchlist,
        )
    val rows = persistentListOf(
        row("AGRIX", "Agrix Farms", last = 810, reference = 800, isInWatchlist = true),
        row("BANKA", "Banka Company", last = 995, reference = 1_000),
        row("CACAO", "Cacao Traders", last = 64, reference = 64),
    )
    val state = MarketUiState.Loaded(MarketView(), rows, isTabEmpty = false)
    Surface { MarketContent(state, StockCode("BANKA"), {}, { _, _ -> }, {}, {}, {}) }
}
