package dev.lotwise.core.model

/**
 * The code of a stock on the simulated exchange: five capital letters from A to Z (SPEC.md D-01).
 *
 * The constructor throws for any other text.
 */
@JvmInline
value class StockCode(val value: String) {
    init {
        require(value.length == 5 && value.all { it in 'A'..'Z' }) {
            "'$value' is not a stock code"
        }
    }
}
