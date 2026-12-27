package dev.lotwise.core.model

/** The name that the app gives an order, so that sending it twice is still one order. */
@JvmInline
value class ClientOrderId(val value: String) {
    init {
        TODO()
    }
}

enum class Side { Buy, Sell }

/**
 * An order and what is filled of it. [filledValue] is the total value of its fills, without fees.
 *
 * It can be created in any [state], but the constructor throws when the filled lots do not fit the
 * state, for example for a filled order with lots remaining.
 */
data class Order(
    val clientOrderId: ClientOrderId,
    val code: StockCode,
    val side: Side,
    val limitPrice: Price,
    val lots: Lots,
    val filledLots: Lots,
    val filledValue: Rupiah,
    val state: OrderState,
) {
    init {
        TODO()
    }

    val remainingLots: Lots get() = TODO()

    /**
     * This order after [event]. Throws when the diagram in SPEC.md §4.6 has no such change, and for
     * a fill of more than the remaining lots.
     */
    fun after(event: OrderEvent): Order = TODO()
}
