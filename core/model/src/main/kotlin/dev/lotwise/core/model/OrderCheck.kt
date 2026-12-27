package dev.lotwise.core.model

/** A reason why an order may not be sent (SPEC.md §4.5), with the numbers that explain it. */
sealed interface OrderProblem {
    /** An order can have [lowest] to [highest] lots. An amend must leave something to fill. */
    data class LotsOutOfRange(val lowest: Lots, val highest: Lots) : OrderProblem

    /**
     * The price is not on its step. [below] and [above] are the nearest valid prices. [above] is
     * null when it does not fit an Int.
     */
    data class OffStep(val below: Price, val above: Price?) : OrderProblem

    /** The price is below [lower] or above [upper], the limits of the day. */
    data class OutsideLimits(val lower: Price, val upper: Price) : OrderProblem

    /**
     * The buy costs [missing] more than the available cash. [heldByOthers] is the cash that open
     * orders hold, without the order that an amend replaces.
     *
     * [missing] is null when the cost is too large to compute. That takes millions of lots, so
     * [LotsOutOfRange] is then a problem as well.
     */
    data class NotEnoughCash(val missing: Rupiah?, val heldByOthers: Rupiah) : OrderProblem

    /**
     * The sell has [missing] lots more than are available. [heldByOthers] are the lots of this
     * stock that open orders hold, without the order that an amend replaces.
     */
    data class NotEnoughLots(val missing: Lots, val heldByOthers: Lots) : OrderProblem
}

/**
 * Every problem of [draft], in the order of SPEC.md §4.5. The order may be sent when there is none.
 *
 * [limits] are those of the stock of the draft. An order that the draft amends must be from the
 * same moment as [account]. This throws when the account does not hold what that order holds, but
 * never because of a price or a number of lots.
 */
fun checkOrder(draft: OrderDraft, account: Account, limits: DailyLimits): List<OrderProblem> =
    TODO()

/**
 * The largest number of lots with which [draft] has no problem with its lots, the cash or the stock.
 * It is 0 when there is no such number. The lots of the draft itself do not matter.
 *
 * For an amend, the result includes the lots that are already filled.
 */
fun maxOrderLots(draft: OrderDraft, account: Account): Lots = TODO()
