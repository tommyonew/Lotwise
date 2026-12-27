package dev.lotwise.core.model

private const val MOST_LOTS = 50_000

private val HIGHEST_PRICE = Price.floorToStep(Int.MAX_VALUE.toLong())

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
 * [limits] are those of the stock of the draft. This never throws because of a price or a number of
 * lots.
 *
 * An order that the draft amends must be from the same moment as [account]. If it is older, a fill
 * or an amend can make its own hold too large here. This throws only when the account holds less
 * than that order alone.
 */
fun checkOrder(draft: OrderDraft, account: Account, limits: DailyLimits): List<OrderProblem> =
    listOfNotNull(
        lotsOutOfRange(draft),
        offStep(draft.price),
        outsideLimits(draft.price, limits),
        notEnough(draft, draft.lots, account),
    )

/**
 * The largest number of lots with which [draft] has no problem with its lots, the cash or the stock.
 * It is 0 when there is no such number. The lots of the draft itself do not matter.
 *
 * For an amend, the result includes the lots that are already filled.
 */
fun maxOrderLots(draft: OrderDraft, account: Account): Lots {
    // This asks the check itself, so the two cannot disagree. More lots never need less, so a
    // binary search finds the last number that is enough.
    var most = draft.filledLots.value
    var tooMany = MOST_LOTS + 1
    while (tooMany - most > 1) {
        val middle = (most + tooMany) / 2
        if (notEnough(draft, Lots(middle), account) == null) most = middle else tooMany = middle
    }
    return if (most > draft.filledLots.value) Lots(most) else Lots(0)
}

/** The order that an amend replaces. A new order replaces none. */
private val OrderDraft.replaced: Order? get() = (this as? OrderDraft.Amend)?.order

private val OrderDraft.filledLots: Lots get() = replaced?.filledLots ?: Lots(0)

private fun lotsOutOfRange(draft: OrderDraft): OrderProblem? {
    val lowest = draft.filledLots + Lots(1)
    val highest = Lots(MOST_LOTS)
    return if (draft.lots in lowest..highest) null else OrderProblem.LotsOutOfRange(lowest, highest)
}

private fun offStep(price: Int): OrderProblem? {
    // Below 50 there is no valid price, but every whole number is on the step of 1.
    val below = Price.floorToStep(price.toLong())
    if (below == null || below.value == price) return null
    return OrderProblem.OffStep(below, above = if (below == HIGHEST_PRICE) null else below.stepUp())
}

private fun outsideLimits(price: Int, limits: DailyLimits): OrderProblem? =
    if (price in limits.lower.value..limits.upper.value) {
        null
    } else {
        OrderProblem.OutsideLimits(limits.lower, limits.upper)
    }

/** The problem if [draft] had these [lots]: too little cash for a buy, too few lots for a sell. */
private fun notEnough(draft: OrderDraft, lots: Lots, account: Account): OrderProblem? {
    val replaced = draft.replaced
    // Fewer lots than are filled need nothing. They are a problem of the range.
    val remaining = maxOf(lots, draft.filledLots) - draft.filledLots

    return when (draft.side) {
        Side.Buy -> {
            // The amend replaces the order, so what the order itself holds is available.
            val heldByOthers = account.heldCash - (replaced?.heldCash ?: Rupiah(0))
            require(heldByOthers >= Rupiah(0)) { "The account does not hold the cash of $replaced" }
            val available = account.cash - heldByOthers
            val cost = costOrNull(replaced?.filledValue ?: Rupiah(0), draft.price, remaining)
            if (cost != null && cost <= available) {
                null
            } else {
                OrderProblem.NotEnoughCash(cost?.let { it - available }, heldByOthers)
            }
        }

        Side.Sell -> {
            val position = account.position(draft.code)
            val own = replaced?.heldLots ?: Lots(0)
            require(own <= position.heldLots) { "The account does not hold the lots of $replaced" }
            val heldByOthers = position.heldLots - own
            val available = position.lots - heldByOthers
            if (remaining <= available) {
                null
            } else {
                OrderProblem.NotEnoughLots(remaining - available, heldByOthers)
            }
        }
    }
}

/**
 * What [lots] at [price] cost after fills of [filledValue], or null when it is too large to compute.
 * A price below 0 costs nothing, like 0.
 */
private fun costOrNull(filledValue: Rupiah, price: Int, lots: Lots): Rupiah? = try {
    buyCharge(filledValue, valueOf(maxOf(price, 0), lots))
} catch (_: ArithmeticException) {
    null
}
