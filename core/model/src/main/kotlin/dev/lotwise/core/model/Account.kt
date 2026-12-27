package dev.lotwise.core.model

/**
 * A trade of [lots] at [price] for the order [clientOrderId]. The stock and the side are those of
 * that order, so a fill cannot contradict them.
 */
data class Fill(val clientOrderId: ClientOrderId, val price: Price, val lots: Lots)

/**
 * The lots of one stock in the account. [basis] is what they cost, with the fees. [heldLots] are
 * those of them that open sells hold.
 */
data class Position(val code: StockCode, val lots: Lots, val basis: Rupiah, val heldLots: Lots) {
    val availableLots: Lots get() = TODO()

    fun unrealisedProfit(lastPrice: Price): Rupiah = TODO()
}

/** The cash, the positions and the profit of the user (SPEC.md §4.4). */
@ConsistentCopyVisibility
data class Account private constructor(
    val cash: Rupiah,
    val heldCash: Rupiah,
    val realisedProfit: Rupiah,
    val positions: List<Position>,
) {
    val availableCash: Rupiah get() = TODO()

    fun position(code: StockCode): Position = TODO()

    fun availableLots(code: StockCode): Lots = TODO()

    fun unrealisedProfit(code: StockCode, lastPrice: Price): Rupiah = TODO()

    companion object {
        fun of(orders: List<Order>, fills: List<Fill>): Account = TODO()
    }
}
