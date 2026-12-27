package dev.lotwise.core.model

import java.util.Collections

/**
 * A trade of [lots] at [price] for the order [clientOrderId]. The stock and the side are those of
 * that order, so a fill cannot contradict them. The constructor throws for 0 lots.
 */
data class Fill(val clientOrderId: ClientOrderId, val price: Price, val lots: Lots) {
    init {
        require(lots > Lots(0)) { "A fill has at least 1 lot" }
    }
}

/**
 * The lots of one stock in the account. [basis] is what they cost, with the fees. [heldLots] are
 * those of them that open sells hold. The constructor throws when these are more than [lots].
 */
data class Position(val code: StockCode, val lots: Lots, val basis: Rupiah, val heldLots: Lots) {
    init {
        require(heldLots <= lots) { "Open sells of $code hold $heldLots, but there are $lots" }
    }

    /** The lots that a new sell can use. */
    val availableLots: Lots get() = lots - heldLots

    /** The value at [lastPrice] minus the basis. The fee of a future sale is not included. */
    fun unrealisedProfit(lastPrice: Price): Rupiah = lastPrice * lots - basis
}

/**
 * The cash, the positions and the profit of the user (SPEC.md §4.4). It is never stored: [of]
 * computes it from the orders and their fills.
 *
 * [cash] includes [heldCash], the cash that open buys hold. [positions] has one row for each stock
 * of which the user has lots, sorted by code. Nobody can change that list.
 */
@ConsistentCopyVisibility
data class Account private constructor(
    val cash: Rupiah,
    val heldCash: Rupiah,
    val realisedProfit: Rupiah,
    val positions: List<Position>,
) {
    /** The cash that a new buy can use. */
    val availableCash: Rupiah get() = cash - heldCash

    /** The position in this stock. It has 0 lots and a basis of 0 when the user has none. */
    fun position(code: StockCode): Position =
        positions.find { it.code == code } ?: emptyPosition(code)

    fun availableLots(code: StockCode): Lots = position(code).availableLots

    fun unrealisedProfit(code: StockCode, lastPrice: Price): Rupiah =
        position(code).unrealisedProfit(lastPrice)

    companion object {
        val STARTING_CASH = Rupiah(100_000_000)

        /**
         * The account after all [fills], which are in the order in which they happened. That order
         * decides how much of the basis each sell removes.
         *
         * [orders] are those of the fills and all that are not final, as they are now. Other
         * orders change nothing.
         *
         * Throws for a history that cannot have happened: a fill without its order, an order whose
         * filled lots or value are not those of its fills, or more cash or lots spent or held than
         * there are. Also throws when an amount, also one in the middle of the calculation, does
         * not fit a Long.
         */
        fun of(orders: List<Order>, fills: List<Fill>): Account {
            // Each order starts again without fills. So it knows the value of its earlier fills,
            // which the fee of the next one depends on.
            val replayed = orders.associateTo(mutableMapOf()) { it.clientOrderId to it.unfilled() }
            require(replayed.size == orders.size) { "Two orders have the same id" }

            var cash = STARTING_CASH
            var realisedProfit = Rupiah(0)
            val positions = mutableMapOf<StockCode, Position>()

            for (fill in fills) {
                val order = requireNotNull(replayed[fill.clientOrderId]) { "No order for $fill" }
                val position = positions[order.code] ?: emptyPosition(order.code)
                when (order.side) {
                    Side.Buy -> {
                        val charge = buyCharge(order.filledValue, fill.price, fill.lots)
                        require(charge <= cash) { "$fill costs $charge, but there is $cash" }
                        cash -= charge
                        positions[order.code] = position.copy(
                            lots = position.lots + fill.lots,
                            basis = position.basis + charge,
                        )
                    }

                    Side.Sell -> {
                        val removed = position.basisOf(fill.lots)
                        val net = sellProceeds(order.filledValue, fill.price, fill.lots)
                        cash += net
                        realisedProfit += net - removed
                        positions[order.code] = position.copy(
                            lots = position.lots - fill.lots,
                            basis = position.basis - removed,
                        )
                    }
                }
                replayed[fill.clientOrderId] = order.after(OrderEvent.Fill(fill.price, fill.lots))
            }

            var heldCash = Rupiah(0)
            for (order in orders) {
                val filled = replayed.getValue(order.clientOrderId)
                require(filled.hasFillsOf(order)) {
                    "$order does not fit its fills: ${filled.filledLots} for ${filled.filledValue}"
                }

                heldCash += order.heldCash
                val position = positions[order.code] ?: emptyPosition(order.code)
                positions[order.code] = position.copy(heldLots = position.heldLots + order.heldLots)
            }
            require(heldCash <= cash) { "Open buys hold $heldCash, but there is $cash" }

            val rows = positions.values.filter { it.lots > Lots(0) }.sortedBy { it.code.value }
            return Account(cash, heldCash, realisedProfit, Collections.unmodifiableList(rows))
        }
    }
}

private fun emptyPosition(code: StockCode) = Position(code, Lots(0), Rupiah(0), Lots(0))

private fun Order.unfilled(): Order =
    copy(filledLots = Lots(0), filledValue = Rupiah(0), state = OrderState.Open)

private fun Order.hasFillsOf(other: Order): Boolean =
    filledLots == other.filledLots && filledValue == other.filledValue

/** The part of the basis that a sell of [sold] lots removes. Half a rupiah rounds up. */
private fun Position.basisOf(sold: Lots): Rupiah {
    require(sold <= lots) { "A sell of $sold of $code, but there are $lots" }
    val scaled = Math.multiplyExact(basis.value, sold.value.toLong())
    return Rupiah(Math.addExact(scaled, lots.value / 2L) / lots.value)
}
