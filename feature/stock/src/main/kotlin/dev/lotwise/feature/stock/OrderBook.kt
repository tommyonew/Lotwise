package dev.lotwise.feature.stock

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.format
import dev.lotwise.core.ui.formatPlain
import dev.lotwise.core.ui.spoken
import dev.lotwise.core.ui.spokenAsStale
import kotlinx.collections.immutable.ImmutableList

private val MinLevelHeight = 48.dp

/** In multiples of the text size, so that a price of six digits fits. */
private const val PRICE_COLUMN_WIDTH = 4

private enum class Side(
    @param:StringRes val title: Int,
    @param:StringRes val empty: Int,
    @param:StringRes val spoken: Int,
) {
    Bids(R.string.stock_bids, R.string.stock_no_bids, R.string.stock_spoken_bid),
    Offers(R.string.stock_offers, R.string.stock_no_offers, R.string.stock_spoken_offer),
}

/**
 * Both sides of the [book]. A tap on a level calls back with its price, also with [isStale], when the
 * levels are not live.
 */
@Composable
internal fun OrderBookSection(
    book: OrderBook,
    isStale: Boolean,
    onPriceClick: (Price) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Neither green nor red, because those two mean up and down.
    val colors = MaterialTheme.colorScheme
    TwoColumns(
        modifier = modifier,
        first = {
            val barColor = colors.primaryContainer
            BookSide(Side.Bids, book.bids, book.largest, isStale, barColor, onPriceClick)
        },
        second = {
            val barColor = colors.tertiaryContainer
            BookSide(Side.Offers, book.offers, book.largest, isStale, barColor, onPriceClick)
        },
    )
}

@Composable
private fun BookSide(
    side: Side,
    levels: ImmutableList<BookLevel>,
    largest: Lots,
    isStale: Boolean,
    barColor: Color,
    onPriceClick: (Price) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.padding(LotwiseTheme.spacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(side.title),
                modifier = Modifier.priceWidth().semantics { heading() },
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.stock_lots),
                modifier = Modifier.weight(1f).spokenByLevel(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        levels.forEach { level ->
            // With the key, a touch belongs to a price and not to a place. Otherwise the finger
            // would choose the price that has just arrived under it.
            key(level.price.value) {
                Level(side, level, largest, isStale, barColor) { onPriceClick(level.price) }
            }
        }
        if (levels.isEmpty()) {
            Text(
                text = stringResource(side.empty),
                modifier = Modifier
                    .padding(horizontal = LotwiseTheme.spacing.small)
                    // On the line of the best price of the other side.
                    .heightIn(min = MinLevelHeight)
                    .wrapContentHeight(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        // At a daily limit there are fewer levels. The space stays, so that what is below the book
        // does not move while the user reads it.
        val missingLevels = MAX_LEVELS - levels.size.coerceAtLeast(1)
        Spacer(Modifier.height(MinLevelHeight * missingLevels))
    }
}

@Composable
private fun Level(
    side: Side,
    level: BookLevel,
    largest: Lots,
    isStale: Boolean,
    barColor: Color,
    onClick: () -> Unit,
) {
    val spacing = LotwiseTheme.spacing
    val textColor = LotwiseTheme.prices.ofPlain(isStale)
    val spoken = stringResource(side.spoken, level.price.spoken(), level.lots.spoken())
    Row(
        modifier = Modifier
            .heightIn(min = MinLevelHeight)
            .clickable(
                onClickLabel = stringResource(R.string.stock_open_ticket),
                onClick = onClick,
            )
            .semantics { contentDescription = spoken }
            .spokenAsStale(isStale)
            // Keeps the bars of two levels apart.
            .padding(vertical = spacing.extraSmall / 2)
            .drawBehind {
                val length = barLength(size.width.toInt(), level.lots, largest)
                drawRect(barColor, size = Size(length.toFloat(), size.height))
            }
            .padding(horizontal = spacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = level.price.formatPlain(),
            modifier = Modifier.priceWidth().spokenByLevel(),
            color = textColor,
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = level.lots.format(),
            modifier = Modifier.weight(1f).spokenByLevel(),
            color = textColor,
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The same in every line, so that the digits of the prices line up at their end. */
@Composable
private fun Modifier.priceWidth() = widthIn(min = textSize() * PRICE_COLUMN_WIDTH)

/** Without this, TalkBack reads the text once more, beside the sentence of the level. */
private fun Modifier.spokenByLevel() = semantics { hideFromAccessibility() }

/**
 * How many of the [width] pixels the bar of a level with these [lots] fills, when that of the
 * [largest] level fills all of them. Rounded down, but every level with a lot has at least 1 pixel.
 */
internal fun barLength(width: Int, lots: Lots, largest: Lots): Int {
    if (lots == Lots(0)) return 0
    // A Long, because the product does not fit an Int.
    return (width.toLong() * lots.value / largest.value).toInt().coerceAtLeast(1)
}
