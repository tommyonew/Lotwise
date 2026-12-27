package dev.lotwise.core.model

/** The name that the app gives an order, so that sending it twice is still one order. */
@JvmInline
value class ClientOrderId(val value: String) {
    init {
        require(value.isNotBlank()) { "An order id cannot be blank" }
    }
}

enum class Side { Buy, Sell }

/**
 * An order and what is filled of it. [filledValue] is the total value of its fills, without fees.
 *
 * It can be created in any [state], but the constructor throws when the filled lots do not fit the
 * state, for example for a filled order with lots remaining, or when their value does not fit them.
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
        val nothing = Lots(0)
        require(lots > nothing) { "An order has at least 1 lot" }

        val fitsState = when (state) {
            OrderState.Sending, OrderState.Open, OrderState.Rejected -> filledLots == nothing
            OrderState.Partial -> filledLots > nothing && filledLots < lots
            OrderState.Filled -> filledLots == lots
            OrderState.Cancelled, OrderState.Expired -> filledLots < lots
        }
        require(fitsState) { "An order that is $state cannot have $filledLots of $lots filled" }

        val fitsLots = when (filledLots) {
            nothing -> filledValue == Rupiah(0)
            else -> filledValue > Rupiah(0)
        }
        require(fitsLots) { "$filledLots filled cannot have the value $filledValue" }
    }

    val remainingLots: Lots get() = lots - filledLots

    /** The cash that this order holds for its remaining lots. A sell and a final order hold none. */
    val heldCash: Rupiah
        get() = when {
            side == Side.Buy && state.holdsCashOrLots ->
                heldCash(filledValue, limitPrice, remainingLots)

            else -> Rupiah(0)
        }

    /** The lots that this order holds. A buy and a final order hold none. */
    val heldLots: Lots
        get() = if (side == Side.Sell && state.holdsCashOrLots) remainingLots else Lots(0)

    /**
     * This order after [event]. Throws when the diagram in SPEC.md §4.6 has no such change, and for
     * a fill of more than the remaining lots.
     */
    fun after(event: OrderEvent): Order {
        val atExchange = state == OrderState.Open || state == OrderState.Partial
        val isLegal = when (event) {
            OrderEvent.Accepted, OrderEvent.Refused -> state == OrderState.Sending
            is OrderEvent.Fill -> atExchange && event.lots <= remainingLots
            OrderEvent.Cancel, OrderEvent.SessionEnd -> atExchange
        }
        check(isLegal) { "An order that is $state with $remainingLots left cannot take $event" }

        return when (event) {
            OrderEvent.Accepted -> copy(state = OrderState.Open)

            OrderEvent.Refused -> copy(state = OrderState.Rejected)

            is OrderEvent.Fill -> copy(
                filledLots = filledLots + event.lots,
                filledValue = filledValue + event.price * event.lots,
                state = if (event.lots == remainingLots) OrderState.Filled else OrderState.Partial,
            )

            OrderEvent.Cancel -> copy(state = OrderState.Cancelled)

            OrderEvent.SessionEnd -> copy(state = OrderState.Expired)
        }
    }
}
