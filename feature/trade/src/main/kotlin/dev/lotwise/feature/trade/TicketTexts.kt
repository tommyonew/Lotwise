package dev.lotwise.feature.trade

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.format
import dev.lotwise.core.ui.formatPlain
import dev.lotwise.core.ui.spoken

// The sentences of the ticket. With forTalkBack, the numbers in them are words, because TalkBack
// would read 1.005 as one and a bit.

/** `10 lots`, or `1 lot`. */
@Composable
@ReadOnlyComposable
internal fun Lots.text(forTalkBack: Boolean = false): String = when {
    forTalkBack -> spoken()
    this == Lots(1) -> stringResource(R.string.trade_one_lot)
    else -> stringResource(R.string.trade_many_lots, format())
}

@Composable
@ReadOnlyComposable
private fun Price.text(forTalkBack: Boolean) = if (forTalkBack) spoken() else formatPlain()

@Composable
@ReadOnlyComposable
private fun Rupiah.text(forTalkBack: Boolean) = if (forTalkBack) spoken() else format()

/** What the button does with these [lots], as in `Buy 10 lots`. */
@Composable
@ReadOnlyComposable
internal fun Side.orderText(lots: Lots, forTalkBack: Boolean = false): String {
    if (lots == Lots(0)) return stringResource(label)
    val id = when (this) {
        Side.Buy -> R.string.trade_buy_lots
        Side.Sell -> R.string.trade_sell_lots
    }
    return stringResource(id, lots.text(forTalkBack))
}

internal val Side.label: Int
    get() = when (this) {
        Side.Buy -> R.string.trade_buy
        Side.Sell -> R.string.trade_sell
    }

@Composable
@ReadOnlyComposable
internal fun OrderProblem.text(forTalkBack: Boolean = false): String = when (this) {
    is OrderProblem.LotsOutOfRange -> stringResource(
        R.string.trade_problem_lots_range,
        lowest.text(forTalkBack),
        highest.text(forTalkBack),
    )

    is OrderProblem.OffStep -> when (val above = above) {
        null -> stringResource(R.string.trade_problem_off_step_highest, below.text(forTalkBack))

        else -> stringResource(
            R.string.trade_problem_off_step,
            below.text(forTalkBack),
            above.text(forTalkBack),
        )
    }

    is OrderProblem.OutsideLimits -> stringResource(
        R.string.trade_problem_limits,
        lower.text(forTalkBack),
        upper.text(forTalkBack),
    )

    is OrderProblem.NotEnoughCash -> withHeld(
        problem = when (val missing = missing) {
            null -> stringResource(R.string.trade_problem_cash_unknown)
            else -> stringResource(R.string.trade_problem_cash, missing.text(forTalkBack))
        },
        held = heldByOthers.takeIf { it > Rupiah(0) }?.text(forTalkBack),
    )

    is OrderProblem.NotEnoughLots -> withHeld(
        problem = stringResource(R.string.trade_problem_lots, missing.text(forTalkBack)),
        held = heldByOthers.takeIf { it > Lots(0) }?.text(forTalkBack),
    )
}

/** Mentions the open orders only when they hold something. */
@Composable
@ReadOnlyComposable
private fun withHeld(problem: String, held: String?) =
    if (held == null) problem else stringResource(R.string.trade_problem_held, problem, held)

@Composable
@ReadOnlyComposable
internal fun TicketMessage.text(): String = stringResource(
    when (this) {
        TicketMessage.NotSent -> R.string.trade_not_sent

        is TicketMessage.Refused -> when (reason) {
            RejectReason.UnknownStock -> R.string.trade_refused_unknown_stock
            RejectReason.LotsOutOfRange -> R.string.trade_refused_lots
            RejectReason.OutsideLimits -> R.string.trade_refused_limits
            RejectReason.NeverReceived -> R.string.trade_refused_never_received
        }

        is TicketMessage.ChangeRefused,
        TicketMessage.ChangeNotSent,
        TicketMessage.FilledMeanwhile,
        TicketMessage.NotOpen,
        TicketMessage.MayHaveChanged,
        -> TODO()
    },
)
