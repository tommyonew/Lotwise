package dev.lotwise.feature.market

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import dev.lotwise.core.ui.LotwiseTheme

/** The smallest width of the search field, in multiples of its text size. */
private const val MIN_SEARCH_WIDTH = 8

/** What stays above the list while it scrolls. The sort is beside the search where it fits. */
@Composable
internal fun MarketControls(
    view: MarketView,
    searchField: TextFieldState,
    onTabClick: (MarketTab) -> Unit,
    onSortClick: (MarketSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LotwiseTheme.spacing
    Column(modifier) {
        PrimaryTabRow(selectedTabIndex = view.tab.ordinal) {
            MarketTab.entries.forEach { tab ->
                Tab(
                    selected = tab == view.tab,
                    onClick = { onTabClick(tab) },
                    text = { Text(stringResource(tab.label)) },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.medium, vertical = spacing.extraSmall),
            horizontalArrangement = Arrangement.spacedBy(spacing.small),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val textSize = MaterialTheme.typography.bodyLarge.fontSize
            val minWidth = with(LocalDensity.current) { textSize.toDp() } * MIN_SEARCH_WIDTH
            // The row puts the sort into a new line when this width is not left. The weight then
            // makes the field wider.
            SearchField(searchField, Modifier.weight(1f).width(minWidth))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.small)) {
                MarketSort.entries.forEach { sort ->
                    SortChip(
                        sort = sort,
                        isChosen = sort == view.sort,
                        isDescending = view.isDescending,
                        onClick = { onSortClick(sort) },
                    )
                }
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun SearchField(field: TextFieldState, modifier: Modifier) {
    val spacing = LotwiseTheme.spacing
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        state = field,
        modifier = modifier,
        // So that the hint is there from the start, and not only when the field is in use.
        labelPosition = TextFieldLabelPosition.Cutout(isAlwaysMinimized = true),
        label = { Text(stringResource(R.string.market_search)) },
        placeholder = { Text(stringResource(R.string.market_search_hint)) },
        trailingIcon = if (field.text.isEmpty()) null else ({ ClearButton(field::clearText) }),
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            imeAction = ImeAction.Search,
        ),
        // The list has followed every letter already.
        onKeyboardAction = { keyboard?.hide() },
        lineLimits = TextFieldLineLimits.SingleLine,
        // Less than usual, to leave more of a low window to the list. It shows only with large text.
        contentPadding = OutlinedTextFieldDefaults.contentPaddingWithLabel(
            top = spacing.small,
            bottom = spacing.small,
        ),
    )
}

@Composable
private fun ClearButton(onClick: () -> Unit) = IconButton(onClick) {
    Icon(
        painter = painterResource(R.drawable.market_ic_clear),
        contentDescription = stringResource(R.string.market_clear_search),
    )
}

/** Only the chosen one has an arrow, which shows the direction. */
@Composable
private fun SortChip(
    sort: MarketSort,
    isChosen: Boolean,
    isDescending: Boolean,
    onClick: () -> Unit,
) {
    val spoken = stringResource(sort.spokenLabel)
    val direction = stringResource(sort.spokenDirection(isDescending))
    val turnAround = stringResource(R.string.market_turn_order_around)
    FilterChip(
        selected = isChosen,
        onClick = onClick,
        label = {
            Text(
                text = stringResource(sort.label),
                modifier = Modifier.semantics { contentDescription = spoken },
            )
        },
        modifier = Modifier.semantics {
            // Not a radio button: TalkBack does not offer another tap on a chosen one.
            role = Role.Button
            if (isChosen) {
                stateDescription = direction
                onClick(turnAround, action = null)
            }
        },
        trailingIcon = if (isChosen) {
            {
                Icon(
                    painter = painterResource(
                        if (isDescending) {
                            R.drawable.market_ic_descending
                        } else {
                            R.drawable.market_ic_ascending
                        },
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            }
        } else {
            null
        },
    )
}

@get:StringRes
private val MarketTab.label
    get() = when (this) {
        MarketTab.All -> R.string.market_tab_all
        MarketTab.Watchlist -> R.string.market_tab_watchlist
    }

@get:StringRes
private val MarketSort.label
    get() = when (this) {
        MarketSort.Code -> R.string.market_sort_code
        MarketSort.Change -> R.string.market_sort_change
        MarketSort.Value -> R.string.market_sort_value
    }

@get:StringRes
private val MarketSort.spokenLabel
    get() = when (this) {
        MarketSort.Code -> R.string.market_sort_by_code
        MarketSort.Change -> R.string.market_sort_by_change
        MarketSort.Value -> R.string.market_sort_by_value
    }

@StringRes
private fun MarketSort.spokenDirection(isDescending: Boolean) = when {
    this == MarketSort.Code && isDescending -> R.string.market_sorted_z_to_a
    this == MarketSort.Code -> R.string.market_sorted_a_to_z
    isDescending -> R.string.market_sorted_highest_first
    else -> R.string.market_sorted_lowest_first
}
