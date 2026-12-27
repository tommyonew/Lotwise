package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.lotwise.core.model.Price
import dev.lotwise.core.ui.ChangeText
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceFlash
import dev.lotwise.core.ui.format
import dev.lotwise.core.ui.formatPlain
import dev.lotwise.core.ui.spoken

/** The name of the stock, its last price, the prices of the day and both daily limits. */
@Composable
internal fun StockHeaderSection(header: StockHeader, modifier: Modifier = Modifier) {
    val spacing = LotwiseTheme.spacing
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.medium)) {
        Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
            Text(header.code.value, style = MaterialTheme.typography.titleLarge)
            Text(
                text = header.name,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LastPrice(header)
        TwoColumns(
            first = {
                Column {
                    LabelledPrice(stringResource(R.string.stock_open), header.open)
                    LabelledPrice(stringResource(R.string.stock_high), header.high)
                    LabelledPrice(stringResource(R.string.stock_low), header.low)
                }
            },
            second = {
                Column {
                    LabelledPrice(
                        label = stringResource(R.string.stock_previous_close),
                        price = header.change.reference,
                    )
                    LabelledPrice(stringResource(R.string.stock_upper_limit), header.limits.upper)
                    LabelledPrice(stringResource(R.string.stock_lower_limit), header.limits.lower)
                }
            },
        )
    }
}

/** The change is on the line of the price, or below it when a large text needs the width. */
@Composable
private fun LastPrice(header: StockHeader) {
    val spacing = LotwiseTheme.spacing
    val price = header.change.last
    val spoken = price.spoken()
    FlowRow(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(spacing.small),
    ) {
        // A flash is a little wider than its price. The offset keeps the price below the name.
        PriceFlash(
            price = price,
            modifier = Modifier
                .alignByBaseline()
                .offset(x = -spacing.extraSmall)
                .clip(MaterialTheme.shapes.extraSmall),
        ) {
            Text(
                text = price.format(),
                modifier = Modifier
                    .padding(horizontal = spacing.extraSmall)
                    .semantics { contentDescription = spoken },
                style = MaterialTheme.typography.displaySmall,
            )
        }
        ChangeText(
            change = header.change,
            modifier = Modifier.alignByBaseline(),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** TalkBack reads both together, as in "Open, 1,010 rupiah". */
@Composable
private fun LabelledPrice(label: String, price: Price) {
    val spoken = price.spoken()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(vertical = LotwiseTheme.spacing.extraSmall),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = price.formatPlain(),
            modifier = Modifier.semantics { contentDescription = spoken },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
