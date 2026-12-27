package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.format
import dev.lotwise.core.ui.formatPlain
import dev.lotwise.core.ui.formatTime
import dev.lotwise.core.ui.spoken
import java.time.ZoneId

/** In multiples of the text size, so that a time or a number of six digits fits. */
private const val COLUMN_WIDTH = 4

/** What is above the first [TradeRow]: the names of its columns, or that there [isEmpty] no trade. */
@Composable
internal fun TradesTitle(isEmpty: Boolean, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.stock_trades),
            modifier = Modifier
                .padding(vertical = LotwiseTheme.spacing.small)
                .semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        if (isEmpty) {
            Text(
                text = stringResource(R.string.stock_no_trades),
                color = muted,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            TradeColumns(
                time = stringResource(R.string.stock_time),
                price = stringResource(R.string.stock_price),
                lots = stringResource(R.string.stock_lots),
                numberColor = muted,
            )
        }
    }
}

/** One [trade], with its time in the [zone]. */
@Composable
internal fun TradeRow(trade: Trade, zone: ZoneId, modifier: Modifier = Modifier) {
    val time = trade.at.formatTime(zone)
    val spoken = stringResource(
        R.string.stock_spoken_trade,
        trade.price.spoken(),
        trade.lots.spoken(),
        time,
    )
    TradeColumns(
        time = time,
        price = trade.price.formatPlain(),
        lots = trade.lots.format(),
        numberColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
    )
}

/**
 * Three columns, or two where the text is too large for that. The time is then below the price.
 *
 * As in [TwoColumns], the numbers do not count. Otherwise, one trade could look unlike the others.
 */
@Composable
private fun TradeColumns(
    time: String,
    price: String,
    lots: String,
    numberColor: Color,
    modifier: Modifier = Modifier,
) {
    val columnWidth = textSize() * COLUMN_WIDTH
    Layout(
        content = {
            ColumnText(time, MaterialTheme.colorScheme.onSurfaceVariant)
            ColumnText(price, numberColor)
            ColumnText(lots, numberColor)
        },
        modifier = modifier,
    ) { texts, constraints ->
        val width = constraints.maxWidth
        val column = columnWidth.roundToPx()
        val hasThree = width >= 3 * column
        val (time, price, lots) = texts.map { it.measure(Constraints(maxWidth = width)) }
        val timeTop = if (hasThree) 0 else price.height
        layout(width, timeTop + time.height) {
            time.placeRelative(x = if (hasThree) 0 else column - time.width, y = timeTop)
            // A number is placed by its end, so that the digits line up. Beside the time, both
            // numbers get the same space.
            val priceEnd = if (hasThree) (column + width) / 2 else column
            price.placeRelative(x = priceEnd - price.width, y = 0)
            lots.placeRelative(x = width - lots.width, y = 0)
        }
    }
}

/** TalkBack does not read it, because it says a whole trade as one sentence. */
@Composable
private fun ColumnText(text: String, color: Color) = Text(
    text = text,
    modifier = Modifier.semantics { hideFromAccessibility() },
    color = color,
    style = MaterialTheme.typography.bodyMedium,
)
