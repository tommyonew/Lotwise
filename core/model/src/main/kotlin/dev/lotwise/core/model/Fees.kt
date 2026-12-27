package dev.lotwise.core.model

/** The fee for buying shares with this total [value]: 15 basis points, half a rupiah rounds up. */
fun buyFee(value: Rupiah): Rupiah = TODO()

/** The fee for selling shares with this total [value]: 25 basis points, half a rupiah rounds up. */
fun sellFee(value: Rupiah): Rupiah = TODO()

/** What a buy of this total [value] costs, with the fee. */
fun buyCost(value: Rupiah): Rupiah = TODO()

/** What a sell of this total [value] brings in, after the fee. */
fun sellNet(value: Rupiah): Rupiah = TODO()

/**
 * What the buyer pays for one fill of [lots] at [price]. [filledValue] is the total value of the
 * earlier fills of the same order.
 */
fun buyCharge(filledValue: Rupiah, price: Price, lots: Lots): Rupiah = TODO()

/**
 * What the seller receives for one fill of [lots] at [price]. [filledValue] is the total value of
 * the earlier fills of the same order.
 */
fun sellProceeds(filledValue: Rupiah, price: Price, lots: Lots): Rupiah = TODO()

/**
 * The cash that an open buy holds for its [remaining] lots. [filledValue] is the total value of its
 * fills so far.
 */
fun heldCash(filledValue: Rupiah, limit: Price, remaining: Lots): Rupiah = TODO()

/**
 * The largest number of lots at [price] whose cost, with the fee, fits [availableCash]. It is 0 when
 * the cash is too little for one lot, 0 or negative.
 *
 * The result can be above 50,000, the most that one order may have (SPEC.md §4.5).
 */
fun maxLots(price: Price, availableCash: Rupiah): Lots = TODO()
