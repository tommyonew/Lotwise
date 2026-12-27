package dev.lotwise.feature.trade

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.formatPlain
import java.time.ZoneId

/** One order, with its time in the [zone]. Only an order that is at the exchange has buttons. */
@Composable
internal fun OrderItem(
    row: OrderRow,
    zone: ZoneId,
    onAmend: (ClientOrderId) -> Unit,
    onCancel: (ClientOrderId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LotwiseTheme.spacing
    Column(modifier) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.medium, vertical = spacing.small),
            verticalArrangement = Arrangement.spacedBy(spacing.extraSmall),
        ) {
            OrderFacts(row, zone)
            row.cancel?.message?.let { message ->
                // TalkBack reads it as soon as it appears.
                Row(
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                    },
                    horizontalArrangement = Arrangement.spacedBy(spacing.small),
                ) {
                    val color = MaterialTheme.colorScheme.error
                    AlertIcon(tint = color)
                    Text(
                        text = stringResource(message),
                        color = color,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            val order = row.order
            if (order.state.isAtExchange) {
                // They stay in their place while they do not work, so that no other row moves.
                val enabled = row.cancel != CancelTry.OnItsWay
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.small, Alignment.End),
                ) {
                    val name = order.spokenName()
                    OrderButton(
                        label = stringResource(R.string.trade_change),
                        onClick = { onAmend(order.clientOrderId) },
                        spoken = stringResource(R.string.trade_change_spoken, name),
                        enabled = enabled,
                    )
                    OrderButton(
                        label = stringResource(R.string.trade_cancel),
                        onClick = { onCancel(order.clientOrderId) },
                        spoken = stringResource(R.string.trade_cancel_spoken, name),
                        enabled = enabled,
                    )
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = spacing.medium))
    }
}

/** What there is to know of the order. For TalkBack, it is one sentence. */
@Composable
private fun OrderFacts(row: OrderRow, zone: ZoneId) {
    val spacing = LotwiseTheme.spacing
    val order = row.order
    val spoken = row.spoken(zone)
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(spacing.extraSmall),
    ) {
        BothEnds {
            Row(
                horizontalArrangement = Arrangement.spacedBy(spacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FactText(order.code.value, style = MaterialTheme.typography.titleMedium)
                SideLabel(order.side, Modifier.semantics { hideFromAccessibility() })
            }
            FactText(
                text = order.limitPrice.formatPlain(),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        BothEnds {
            FactText(order.lotsText())
            FactText(stringResource(row.stateLabel))
        }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        FactText(row.createdAt.formatDateAndTime(zone), color = muted)
        row.rejectReason?.let { FactText(stringResource(it.shortText), color = muted) }
    }
}

/** The first one starts at the left edge, and the second one ends at the right one if it fits. */
@Composable
private fun BothEnds(content: @Composable () -> Unit) = FlowRow(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    itemVerticalAlignment = Alignment.CenterVertically,
) { content() }

/** Without hiding it, TalkBack reads the text once more after the sentence of its order. */
@Composable
private fun FactText(
    text: String,
    color: Color = Color.Unspecified,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) = Text(text, Modifier.semantics { hideFromAccessibility() }, color = color, style = style)

/** In the colours of the ticket. Green and red would mean up and down. */
@Composable
internal fun SideLabel(side: Side, textModifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (side) {
        Side.Buy -> colors.primaryContainer to colors.onPrimaryContainer
        Side.Sell -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    Surface(shape = MaterialTheme.shapes.extraSmall, color = container, contentColor = content) {
        Row(Modifier.padding(horizontal = LotwiseTheme.spacing.small)) {
            Text(
                text = stringResource(side.label),
                modifier = textModifier,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** TalkBack says [spoken], which can tell more than the [label]. */
@Composable
internal fun OrderButton(
    label: String,
    onClick: () -> Unit,
    spoken: String = label,
    enabled: Boolean = true,
) = TextButton(onClick, Modifier.heightIn(min = MinTouchSize), enabled) {
    Text(label, Modifier.semantics { contentDescription = spoken })
}
