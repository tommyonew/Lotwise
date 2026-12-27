package dev.lotwise.core.model

// Every function here throws when an amount, also one in the middle of the calculation, does not
// fit a Long.

private const val BUY_FEE_BASIS_POINTS = 15
private const val SELL_FEE_BASIS_POINTS = 25

/** 100% in basis points. */
private const val WHOLE = 10_000L
private const val HALF = WHOLE / 2

/** The fee for buying shares with this total [value]: 15 basis points, half a rupiah rounds up. */
fun buyFee(value: Rupiah): Rupiah = fee(value, BUY_FEE_BASIS_POINTS)

/** The fee for selling shares with this total [value]: 25 basis points, half a rupiah rounds up. */
fun sellFee(value: Rupiah): Rupiah = fee(value, SELL_FEE_BASIS_POINTS)

/** What a buy of this total [value] costs, with the fee. */
fun buyCost(value: Rupiah): Rupiah = value + buyFee(value)

/** What a sell of this total [value] brings in, after the fee. */
fun sellNet(value: Rupiah): Rupiah = value - sellFee(value)

/**
 * What the buyer pays for one fill of [lots] at [price]. [filledValue] is the total value of the
 * earlier fills of the same order.
 *
 * The fee is computed on the running total of the order, and a fill pays the difference. So the
 * number of fills never changes what the order costs (SPEC.md §4.3).
 */
fun buyCharge(filledValue: Rupiah, price: Price, lots: Lots): Rupiah =
    buyCharge(filledValue, price * lots)

/** What the buyer pays for shares with this [value], after fills of [filledValue]. */
internal fun buyCharge(filledValue: Rupiah, value: Rupiah): Rupiah =
    buyCost(filledValue + value) - buyCost(filledValue)

/**
 * What the seller receives for one fill of [lots] at [price]. [filledValue] is the total value of
 * the earlier fills of the same order. The fee runs on the total of the order, as in [buyCharge].
 */
fun sellProceeds(filledValue: Rupiah, price: Price, lots: Lots): Rupiah =
    sellNet(filledValue + price * lots) - sellNet(filledValue)

/**
 * The cash that an open buy holds for its [remaining] lots. [filledValue] is the total value of its
 * fills so far.
 *
 * It is the charge for filling all of them at the [limit]. A fill at or below the limit therefore
 * never needs more cash than the order held.
 */
fun heldCash(filledValue: Rupiah, limit: Price, remaining: Lots): Rupiah =
    buyCharge(filledValue, limit, remaining)

/**
 * The largest number of lots at [price] whose cost, with the fee, fits [availableCash]. It is 0 when
 * the cash is too little for one lot, 0 or negative.
 *
 * The result is not capped at 50,000, the most that one order may have: the order checks report that
 * (SPEC.md §4.5). It throws when the result does not fit an Int, and for more than Rp922 trillion,
 * where the calculation does not fit a Long.
 */
fun maxLots(price: Price, availableCash: Rupiah): Lots {
    if (availableCash <= Rupiah(0)) return Lots(0)

    // The cost of a value v fits the cash c when v + (15v + 5,000) / 10,000 ≤ c. The division
    // rounds down, so this is the same as 15v + 5,000 < 10,000 × (c − v + 1), and that is the same
    // as 10,015v ≤ 10,000c + 4,999. No search or estimate is needed.
    val scaledCash = Math.addExact(Math.multiplyExact(availableCash.value, WHOLE), HALF - 1)
    val highestValue = scaledCash / (WHOLE + BUY_FEE_BASIS_POINTS)
    return Lots(Math.toIntExact(highestValue / (price * Lots(1)).value))
}

private fun fee(value: Rupiah, basisPoints: Int): Rupiah {
    // Below 0, the integer division would not round to the nearest rupiah.
    require(value >= Rupiah(0)) { "An order cannot have the value $value" }
    val scaled = Math.multiplyExact(value.value, basisPoints.toLong())
    return Rupiah(Math.addExact(scaled, HALF) / WHOLE)
}
