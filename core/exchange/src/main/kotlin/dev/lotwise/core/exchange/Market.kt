package dev.lotwise.core.exchange

import dev.lotwise.core.model.StockCode

/** All stocks of the exchange, session after session (SPEC.md §5.4). */
internal class Market {
    /** The id of the running session. */
    val sessionId: Long get() = TODO()

    /** The running session of a stock. */
    fun quote(code: StockCode): Quote = TODO()

    /** The candles of the session before and of the running one, up to the unfinished candle. */
    fun candles(code: StockCode): List<Candle> = TODO()
}

/** Something that a step of the [Market] changed. */
internal sealed interface MarketUpdate {
    /** One stock did its part of a step. The [quote] is the one after it. */
    data class Stepped(val code: StockCode, val step: MarketStep, val quote: Quote) : MarketUpdate

    /** The session before is over, and this one runs. */
    data class SessionStarted(val sessionId: Long) : MarketUpdate
}
