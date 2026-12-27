package dev.lotwise.core.model

/** Where an order is in its life (SPEC.md §4.6). [Order.after] has the ways between the states. */
enum class OrderState {
    /** Sent, but the exchange has not answered yet. */
    Sending,

    /** The exchange has it, and nothing is filled. */
    Open,

    /** The exchange has it, and some of the lots are filled. */
    Partial,

    /** All lots are filled. */
    Filled,

    /** The user cancelled what was left of it. */
    Cancelled,

    /** The session ended before all of it was filled. */
    Expired,

    /** The exchange refused it. */
    Rejected,
    ;

    /** Whether the order can never change again. */
    val isFinal: Boolean
        get() = when (this) {
            Sending, Open, Partial -> false
            Filled, Cancelled, Expired, Rejected -> true
        }

    /** Whether the exchange has the order and can still fill it. Only then can it be amended. */
    val isAtExchange: Boolean get() = this == Open || this == Partial

    /** Whether the order holds cash (a buy) or lots (a sell) for what is not filled yet. */
    val holdsCashOrLots: Boolean get() = !isFinal
}

/** What can happen to an order. */
sealed interface OrderEvent {
    data object Accepted : OrderEvent

    data object Refused : OrderEvent

    /** A trade of [lots] at [price]. The constructor throws for 0 lots. */
    data class Fill(val price: Price, val lots: Lots) : OrderEvent {
        init {
            require(lots > Lots(0)) { "A fill has at least 1 lot" }
        }
    }

    data object Cancel : OrderEvent

    data object SessionEnd : OrderEvent
}
