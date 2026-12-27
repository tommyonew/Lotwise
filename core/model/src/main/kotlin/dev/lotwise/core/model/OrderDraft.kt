package dev.lotwise.core.model

/**
 * What the user typed for an order that is not sent yet. The numbers may be wrong, and [checkOrder]
 * says what is wrong with them.
 */
sealed interface OrderDraft {
    val code: StockCode

    val side: Side

    /** Not a [Price], because the user can type a number that is not a valid one. */
    val price: Int

    /** All lots of the order. For an amend, these include the lots that are already filled. */
    val lots: Lots

    data class New(
        override val code: StockCode,
        override val side: Side,
        override val price: Int,
        override val lots: Lots,
    ) : OrderDraft

    /**
     * A new price or new lots for [order], which must be as it is now. The stock and the side are
     * those of the order, so a draft cannot contradict them. The constructor throws when the order is
     * not [OrderState.Open] or [OrderState.Partial].
     */
    data class Amend(val order: Order, override val price: Int, override val lots: Lots) :
        OrderDraft {
        init {
            require(order.state == OrderState.Open || order.state == OrderState.Partial) {
                "An order that is ${order.state} cannot be amended"
            }
        }

        override val code: StockCode get() = order.code

        override val side: Side get() = order.side
    }
}
