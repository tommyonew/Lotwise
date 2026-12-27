package dev.lotwise.core.exchange

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price

data class BookLevel(val price: Price, val lots: Lots) {
    init {
        TODO()
    }
}

data class Trade(val price: Price, val lots: Lots) {
    init {
        TODO()
    }
}

@Suppress("UNUSED_PARAMETER")
class OrderBook(bids: List<BookLevel>, offers: List<BookLevel>) {
    val bids: List<BookLevel> = TODO()

    val offers: List<BookLevel> = TODO()

    val bestBid: BookLevel? get() = TODO()

    val bestOffer: BookLevel? get() = TODO()

    internal fun after(trade: Trade): OrderBook = TODO()
}
