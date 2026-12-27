package dev.lotwise.core.exchange

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.time.Instant

/**
 * A new order for the exchange (SPEC.md §5.1). The exchange does not check the price step, because
 * a [Price] is always on its step.
 */
data class OrderRequest(
    val clientOrderId: ClientOrderId,
    val code: StockCode,
    val side: Side,
    val limitPrice: Price,
    val lots: Lots,
)

/** The answer of the exchange to a new order, an amend or a cancel. */
sealed interface SubmitResult {
    data object Accepted : SubmitResult

    data class Refused(val reason: RefusalReason) : SubmitResult
}

/**
 * Why the exchange refused a request. It does not know the cash and the lots of the user, so the app
 * has to check those (SPEC.md §4.5).
 */
enum class RefusalReason {
    /** The exchange has no stock with this code. */
    UnknownStock,

    /** An order has 1 to 50,000 lots. */
    LotsOutOfRange,

    /** The price is outside the daily limits of the running session. */
    OutsideLimits,

    /** Only for an amend: at least as many lots are already filled at the exchange. */
    LotsAlreadyFilled,

    /** Only for an amend: the app does not know the lots that are filled at the exchange. */
    FilledLotsDiffer,

    /** Only for an amend or a cancel: the exchange never received the order. */
    UnknownOrder,

    /** Only for an amend or a cancel: the order can never change again. */
    OrderIsFinal,
}

/**
 * An order as the exchange knows it. [limitPrice] and [lots] are those of the last amend, so
 * [fills] can have worse prices than the limit. [reason] is there only for a rejected order, which
 * can have any number of [lots], also 0.
 */
data class RemoteOrder(
    val clientOrderId: ClientOrderId,
    val code: StockCode,
    val side: Side,
    val limitPrice: Price,
    val lots: Lots,
    val state: OrderState,
    val reason: RefusalReason?,
    val fills: List<RemoteFill>,
)

/**
 * A trade of [lots] at [price] for one order. [fillNo] counts the fills of that order from 1 on.
 *
 * [at] is at least 1 millisecond later than at every fill before, also at those of other orders. So
 * it can be ahead of the clock, for example when that was set back.
 */
data class RemoteFill(val fillNo: Int, val price: Price, val lots: Lots, val at: Instant)
