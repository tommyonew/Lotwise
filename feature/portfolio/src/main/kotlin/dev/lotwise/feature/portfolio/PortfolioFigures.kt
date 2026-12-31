package dev.lotwise.feature.portfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceDirection
import dev.lotwise.core.ui.RupiahText
import dev.lotwise.core.ui.spoken
import dev.lotwise.core.ui.spokenAsStale

/** In multiples of the text size, so that a label and an amount of ten digits fit. */
private const val MIN_WIDTH_FOR_TWO = 20

internal val Rupiah.isLoss: Boolean get() = this < Rupiah(0)

/** For TalkBack, which says "loss" instead of a minus. */
internal fun Rupiah.withoutSign(): Rupiah = if (isLoss) Rupiah(0) - this else this

/** The total value, both cash figures and both profits. */
@Composable
internal fun Figures(state: PortfolioUiState.Loaded, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small)) {
        TotalValue(state.totalValue, state.isStale)
        CashFigure(stringResource(R.string.portfolio_available_cash), state.availableCash)
        CashFigure(stringResource(R.string.portfolio_held_cash), state.heldCash)
        ProfitFigure(
            label = stringResource(R.string.portfolio_realised_profit),
            lossLabel = stringResource(R.string.portfolio_realised_loss),
            profit = state.realisedProfit,
            // It comes from the fills, and no new price changes it.
            isStale = false,
        )
        ProfitFigure(
            label = stringResource(R.string.portfolio_unrealised_profit),
            lossLabel = stringResource(R.string.portfolio_unrealised_loss),
            profit = state.unrealisedProfit,
            isStale = state.isStale,
        )
    }
}

@Composable
private fun TotalValue(amount: Rupiah?, isStale: Boolean) {
    val label = stringResource(R.string.portfolio_total_value)
    // What is not known yet is not old.
    val isOld = isStale && amount != null
    Column(Modifier.spokenAs(spokenFigure(label, amount)).spokenAsStale(isOld)) {
        Label(label)
        AmountText(
            amount = amount,
            style = MaterialTheme.typography.displaySmall,
            color = LotwiseTheme.prices.ofPlain(isOld),
        )
    }
}

@Composable
private fun CashFigure(label: String, amount: Rupiah) = SideBySide(
    modifier = Modifier.spokenAs(spokenFigure(label, amount)),
    first = { Label(label) },
    second = { AmountText(amount, MaterialTheme.typography.bodyMedium) },
)

@Composable
private fun ProfitFigure(label: String, lossLabel: String, profit: Rupiah?, isStale: Boolean) =
    SideBySide(
        modifier = Modifier
            .spokenAs(
                spokenFigure(
                    label = if (profit?.isLoss == true) lossLabel else label,
                    amount = profit?.withoutSign(),
                ),
            )
            .spokenAsStale(isStale && profit != null),
        first = { Label(label) },
        second = { ProfitText(profit, isStale, MaterialTheme.typography.bodyMedium) },
    )

@Composable
private fun Label(text: String) = Text(
    text = text,
    modifier = Modifier.spokenByParent(),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium,
)

/** The [amount], or a dash while it is not known. */
@Composable
internal fun AmountText(
    amount: Rupiah?,
    style: TextStyle,
    signed: Boolean = false,
    color: Color = Color.Unspecified,
) {
    val modifier = Modifier.spokenByParent()
    if (amount == null) {
        Text(stringResource(R.string.portfolio_unknown), modifier, style = style)
    } else {
        RupiahText(amount, modifier, signed, color, style)
    }
}

/** `▲ +Rp3.500` or `▼ −Rp1.250` in the colour of the direction, or in grey with [isStale]. */
@Composable
internal fun ProfitText(profit: Rupiah?, isStale: Boolean, style: TextStyle) {
    val (arrow, direction) = when {
        profit == null || profit == Rupiah(0) -> null to PriceDirection.Unchanged
        profit.isLoss -> "▼" to PriceDirection.Down
        else -> "▲" to PriceDirection.Up
    }
    val color = LotwiseTheme.prices.of(direction, isStale)
    Row(
        horizontalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.extraSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (arrow != null) {
            // It comes from a font with higher lines. Smaller, it leaves the line as it is.
            val small = style.copy(fontSize = style.fontSize * 0.75f)
            Text(arrow, Modifier.spokenByParent(), color = color, style = small)
        }
        AmountText(profit, style, signed = true, color = color)
    }
}

/**
 * [first] at the start and [second] at the end of a line, or of two lines where the text is too large
 * for one.
 *
 * What counts is the width that this element gets. The amounts do not count: a line would otherwise
 * jump whenever one gets a digit more.
 */
@Composable
internal fun SideBySide(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textSize = MaterialTheme.typography.bodyMedium.fontSize
    val minWidth = with(LocalDensity.current) { textSize.toPx() * MIN_WIDTH_FOR_TWO }
    val gap = LotwiseTheme.spacing.small
    Layout(
        content = {
            Box { first() }
            Box { second() }
        },
        modifier = modifier,
    ) { parts, constraints ->
        val width = constraints.maxWidth
        val isOneLine = width >= minWidth
        val end = parts[1].measure(Constraints(maxWidth = width))
        val free = if (isOneLine) (width - end.width - gap.roundToPx()).coerceAtLeast(0) else width
        val start = parts[0].measure(Constraints(maxWidth = free))
        val endTop = if (isOneLine) 0 else start.height
        layout(width, maxOf(start.height, endTop + end.height)) {
            start.placeRelative(x = 0, y = 0)
            end.placeRelative(x = width - end.width, y = endTop)
        }
    }
}

/** "Held cash, 901,350 rupiah" */
@Composable
private fun spokenFigure(label: String, amount: Rupiah?): String = stringResource(
    R.string.portfolio_spoken_figure,
    label,
    amount?.spoken() ?: stringResource(R.string.portfolio_spoken_unknown),
)

/** One element for TalkBack, which says the [sentence]. The texts in it are [spokenByParent]. */
internal fun Modifier.spokenAs(sentence: String): Modifier =
    semantics(mergeDescendants = true) { contentDescription = sentence }

/** Without this, TalkBack reads the text once more after the sentence that it is a part of. */
internal fun Modifier.spokenByParent(): Modifier = semantics { hideFromAccessibility() }
