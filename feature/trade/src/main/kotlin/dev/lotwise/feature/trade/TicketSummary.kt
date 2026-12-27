package dev.lotwise.feature.trade

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.RupiahText
import dev.lotwise.core.ui.format
import dev.lotwise.core.ui.spoken

/** In multiples of the text size, so that a label and an amount fit next to each other. */
private const val MIN_ROW_WIDTH = 13

/** What the order can use, and what it is worth. All values end at the right edge. */
@Composable
internal fun TicketSummary(form: TicketContent.Form, modifier: Modifier = Modifier) {
    val amounts = form.amounts
    val held = if (form.order == null) R.string.trade_held else R.string.trade_held_others
    BoxWithConstraints(modifier) {
        // One decision for all rows, and not by their numbers, so that nothing jumps.
        val inOneLine = maxWidth >= LocalTextStyle.current.fontSize.inDp() * MIN_ROW_WIDTH
        Column(verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small)) {
            when (val funds = form.funds) {
                is Funds.Cash -> {
                    ValueRow(R.string.trade_available_cash, inOneLine) {
                        AmountText(funds.available)
                    }
                    ValueRow(held, inOneLine) { AmountText(funds.held) }
                }

                is Funds.Stock -> {
                    ValueRow(R.string.trade_available_lots, inOneLine) { LotsText(funds.available) }
                    ValueRow(held, inOneLine) { LotsText(funds.held) }
                }
            }
            HorizontalDivider()
            if (form.order != null && form.order.filledLots > Lots(0)) {
                val spoken = forLotsLeft(form.lotsLeft, forTalkBack = true)
                Text(
                    text = forLotsLeft(form.lotsLeft),
                    modifier = Modifier.semantics { contentDescription = spoken },
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            ValueRow(R.string.trade_value, inOneLine) { AmountText(amounts?.value) }
            ValueRow(R.string.trade_fee, inOneLine) { AmountText(amounts?.fee) }
            ProvideTextStyle(MaterialTheme.typography.titleLarge) {
                val label = when (form.side) {
                    Side.Buy -> R.string.trade_total_buy
                    Side.Sell -> R.string.trade_total_sell
                }
                ValueRow(label, inOneLine) { AmountText(amounts?.total) }
            }
        }
    }
}

/** TalkBack reads both together, as in "Fee, 1,500 rupiah". */
@Composable
private fun ValueRow(@StringRes label: Int, inOneLine: Boolean, value: @Composable () -> Unit) {
    val rowModifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    val labelText = @Composable { modifier: Modifier ->
        Text(stringResource(label), modifier, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (inOneLine) {
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small)) {
            labelText(Modifier.weight(1f))
            value()
        }
    } else {
        Column(rowModifier) {
            labelText(Modifier)
            Box(Modifier.align(Alignment.End)) { value() }
        }
    }
}

/** A dash when there is no [amount]. */
@Composable
private fun AmountText(amount: Rupiah?) {
    if (amount != null) {
        RupiahText(amount)
    } else {
        val spoken = stringResource(R.string.trade_no_amount_spoken)
        Text(
            text = stringResource(R.string.trade_no_amount),
            modifier = Modifier.semantics { contentDescription = spoken },
        )
    }
}

@Composable
private fun LotsText(lots: Lots) {
    val spoken = lots.spoken()
    Text(lots.format(), Modifier.semantics { contentDescription = spoken })
}
