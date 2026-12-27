package dev.lotwise.core.exchange

import dev.lotwise.core.model.StockCode
import kotlin.time.Instant

/**
 * Something that the exchange tells its clients (SPEC.md §5.1).
 *
 * [seq] goes up from event to event as long as the exchange runs, also over a broken link. Numbers
 * can be missing in a flow, because they belong to events that it did not ask for.
 */
sealed interface MarketEvent {
    val seq: Long

    /** Everything that is known about the [stocks] of a flow. It replaces what was known before. */
    data class Snapshot(
        override val seq: Long,
        val sessionId: Long,
        val stocks: Map<StockCode, StockSnapshot>,
    ) : MarketEvent

    data class QuoteChanged(override val seq: Long, val code: StockCode, val quote: Quote) :
        MarketEvent

    data class BookChanged(override val seq: Long, val code: StockCode, val book: OrderBook) :
        MarketEvent

    /** The market traded. A fill of the user is an [OrderChanged] and not a trade of the market. */
    data class Traded(override val seq: Long, val code: StockCode, val trade: TimedTrade) :
        MarketEvent

    /** An order of the user is new or has changed. */
    data class OrderChanged(override val seq: Long, val order: RemoteOrder) : MarketEvent

    /**
     * The session before is over, and this one runs. The new quotes and books of the stocks follow
     * as events of their own.
     */
    data class SessionStarted(override val seq: Long, val sessionId: Long) : MarketEvent
}

/** One stock at one moment. [trades] are the last 100 at most, from the oldest to the newest. */
data class StockSnapshot(val quote: Quote, val book: OrderBook, val trades: List<TimedTrade>)

/** A [trade] of the market and its time. */
data class TimedTrade(val trade: Trade, val at: Instant)
