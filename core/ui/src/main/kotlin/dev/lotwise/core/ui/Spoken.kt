package dev.lotwise.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah

// What TalkBack says for a number, as a part of a sentence in English. It would read the text on the
// screen wrongly: in English, 1.005 is one and a bit, and an arrow is a "black triangle".

/** "1,001,500 rupiah", or "minus 1,250 rupiah". */
@Composable
@ReadOnlyComposable
fun Rupiah.spoken(): String = stringResource(
    if (value < 0) R.string.ui_spoken_amount_minus else R.string.ui_spoken_amount,
    value.grouped(","),
)

/** For a profit or a loss: [spoken] with "plus" in front of a positive amount. */
@Composable
@ReadOnlyComposable
fun Rupiah.spokenSigned(): String =
    if (value > 0) stringResource(R.string.ui_spoken_amount_plus, value.grouped(",")) else spoken()

/** "1,005 rupiah" */
@Composable
@ReadOnlyComposable
fun Price.spoken(): String = Rupiah(value.toLong()).spoken()

/** "1,174 lots", or "1 lot". */
@Composable
@ReadOnlyComposable
fun Lots.spoken(): String = if (value == 1) {
    stringResource(R.string.ui_spoken_lot)
} else {
    stringResource(R.string.ui_spoken_lots, value.toLong().grouped(","))
}

/** "up 1.25 percent", "down 0.50 percent" or "unchanged". */
@Composable
@ReadOnlyComposable
fun PriceChange.spoken(): String {
    val percentage = percentage(thousands = ",", decimals = ".")
    return when (direction) {
        PriceDirection.Up -> stringResource(R.string.ui_spoken_change_up, percentage)
        PriceDirection.Down -> stringResource(R.string.ui_spoken_change_down, percentage)
        PriceDirection.Unchanged -> stringResource(R.string.ui_spoken_change_none)
    }
}

/**
 * For an element that TalkBack reads as a whole. With [isStale], it also says once that the prices in
 * it are not live.
 *
 * Not for an element that is selected: Compose only passes on one state, and would leave that out.
 */
@Composable
fun Modifier.spokenAsStale(isStale: Boolean): Modifier {
    val notLive = stringResource(R.string.ui_not_live)
    return if (isStale) semantics { stateDescription = notLive } else this
}
