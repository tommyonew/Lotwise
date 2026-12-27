package dev.lotwise.core.data

/** Why an order is rejected, or why the exchange refused an amend. */
enum class RejectReason {
    /** The exchange has no stock with this code. */
    UnknownStock,

    /** The exchange does not take an order with so many lots. */
    LotsOutOfRange,

    /** The price was outside the daily limits when the order reached the exchange. */
    OutsideLimits,

    /** The link broke before the order reached the exchange (SPEC.md §6). */
    NeverReceived,
}
