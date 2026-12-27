package dev.lotwise.core.exchange

import dev.lotwise.core.model.Price

@Suppress("UNUSED_PARAMETER")
internal class StockMarket(
    seed: Long,
    stock: Stock,
    reference: Price = stock.startPrice,
    price: Price = reference,
) {
    val book: OrderBook get() = TODO()

    fun step(): MarketStep = TODO()

    fun take(trade: Trade): Unit = TODO()

    fun resetReference(): Unit = TODO()
}

internal data class MarketStep(
    val bookBeforeTrade: OrderBook,
    val trade: Trade?,
    val book: OrderBook,
)
