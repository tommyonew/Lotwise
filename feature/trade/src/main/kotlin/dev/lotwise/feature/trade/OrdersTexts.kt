package dev.lotwise.feature.trade

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.format
import dev.lotwise.core.ui.spoken
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Instant
import kotlin.time.toJavaInstant

// The texts of the Orders screen. With forTalkBack, the numbers in them are words, as in the ticket.

/** `10 lots`, or `4 of 10 lots filled`. */
@Composable
@ReadOnlyComposable
internal fun Order.lotsText(forTalkBack: Boolean = false): String {
    val total = lots.text(forTalkBack)
    if (filledLots == Lots(0)) return total
    val filled = if (forTalkBack) filledLots.spoken() else filledLots.format()
    return stringResource(R.string.trade_filled_of, filled, total)
}

/** All that a row shows, as one sentence. */
@Composable
@ReadOnlyComposable
internal fun OrderRow.spoken(zone: ZoneId): String = listOfNotNull(
    stringResource(
        R.string.trade_order_spoken,
        order.side.orderText(order.lots, forTalkBack = true),
        order.code.value,
        order.limitPrice.spoken(),
    ),
    if (order.filledLots > Lots(0)) {
        stringResource(R.string.trade_filled_spoken, order.filledLots.spoken())
    } else {
        null
    },
    stringResource(stateLabel),
    createdAt.formatDateAndTime(zone),
    rejectReason?.let { stringResource(it.shortText) },
).joinToString()

/** `order to buy 10 lots of BANKA`, for a sentence. */
@Composable
@ReadOnlyComposable
private fun Order.name(forTalkBack: Boolean): String {
    val id = when (side) {
        Side.Buy -> R.string.trade_order_to_buy
        Side.Sell -> R.string.trade_order_to_sell
    }
    return stringResource(id, lots.text(forTalkBack), code.value)
}

@Composable
@ReadOnlyComposable
internal fun Order.spokenName(): String = name(forTalkBack = true)

/** What a cancel does to the order. */
@Composable
@ReadOnlyComposable
internal fun Order.cancelText(forTalkBack: Boolean = false): String {
    val price = if (forTalkBack) limitPrice.spoken() else limitPrice.format()
    return stringResource(R.string.trade_cancel_message, name(forTalkBack), price)
}

/** What a cancel does not do to the lots that are filled already. */
@Composable
@ReadOnlyComposable
internal fun Order.filledStaysText(forTalkBack: Boolean = false): String {
    val id = when (filledLots) {
        Lots(1) -> R.string.trade_cancel_one_filled
        else -> R.string.trade_cancel_many_filled
    }
    return stringResource(id, filledLots.text(forTalkBack))
}

@get:StringRes
internal val OrderRow.stateLabel: Int
    get() = if (cancel == CancelTry.OnItsWay) R.string.trade_cancelling else order.state.label

@get:StringRes
internal val OrderState.label: Int
    get() = when (this) {
        OrderState.Sending -> R.string.trade_checking
        OrderState.Open -> R.string.trade_open
        OrderState.Partial -> R.string.trade_partly_filled
        OrderState.Filled -> R.string.trade_filled
        OrderState.Cancelled -> R.string.trade_cancelled
        OrderState.Expired -> R.string.trade_expired
        OrderState.Rejected -> R.string.trade_rejected
    }

/** What the user can do now, or null when that is to wait. */
@get:StringRes
internal val CancelTry.message: Int?
    get() = when (this) {
        CancelTry.OnItsWay -> null
        CancelTry.NoAnswer -> R.string.trade_cancel_no_answer
        CancelTry.NotOpen -> R.string.trade_cancel_not_open
    }

/** Shorter than in the ticket, where the user is waiting for the answer. */
@get:StringRes
internal val RejectReason.shortText: Int
    get() = when (this) {
        RejectReason.UnknownStock -> R.string.trade_rejected_unknown_stock
        RejectReason.LotsOutOfRange -> R.string.trade_rejected_lots
        RejectReason.OutsideLimits -> R.string.trade_rejected_limits
        RejectReason.NeverReceived -> R.string.trade_rejected_never_received
    }

/** `27 Dec, 10:32:05` in the [zone], and in English whatever the language of the phone is. */
internal fun Instant.formatDateAndTime(zone: ZoneId): String =
    DateFormat.format(toJavaInstant().atZone(zone))

private val DateFormat = DateTimeFormatter.ofPattern("d MMM, HH:mm:ss", Locale.ENGLISH)
