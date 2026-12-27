package dev.lotwise.core.exchange

import dev.lotwise.core.exchange.MarketEvent.BookChanged
import dev.lotwise.core.exchange.MarketEvent.OrderChanged
import dev.lotwise.core.exchange.MarketEvent.QuoteChanged
import dev.lotwise.core.exchange.MarketEvent.SessionStarted
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.MarketEvent.Traded
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.StockCode
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.channels.Channel

/**
 * Makes numbered events of what happens in the market, and gives them to the readers.
 *
 * Only who has the market from [SimExchange] may call [tell] and [open]. So the numbers have the
 * order in which things happened, and nothing happens between a snapshot and the next event.
 */
internal class EventFeed {
    /** The number of the last event. */
    private var seq = 0L

    /** Every order as the last event had it. */
    private val orders = mutableMapOf<ClientOrderId, RemoteOrder>()

    /** Safe to use from several threads, because [close] can come at any time. */
    private val readers = CopyOnWriteArraySet<Reader>()

    /** Tells the readers what has changed in the [market]. */
    fun tell(market: Market, updates: List<MarketUpdate>) {
        for (update in updates) {
            when (update) {
                is MarketUpdate.Stepped -> tell(update)

                is MarketUpdate.OrderChanged -> {
                    val order = update.order
                    // An amend can ask for the price and the lots that the order already has.
                    val isNew = orders.put(order.clientOrderId, order) != order
                    if (isNew) tell(null) { OrderChanged(it, order) }
                }

                is MarketUpdate.BookChanged -> tell(update.code) {
                    BookChanged(it, update.code, update.book)
                }

                is MarketUpdate.SessionStarted -> {
                    tell(null) { SessionStarted(it, update.sessionId) }
                    // The market reports no quotes here. The old ones are in the same updates,
                    // because a session ends with a step of every stock.
                    for ((code, _, lastQuote) in updates.filterIsInstance<MarketUpdate.Stepped>()) {
                        val quote = market.quote(code)
                        if (quote != lastQuote) tell(code) { QuoteChanged(it, code, quote) }
                    }
                }
            }
        }
    }

    private fun tell(update: MarketUpdate.Stepped) {
        val (code, step, quote, at, hasNewBook) = update
        if (step.trade != null) {
            tell(code) { Traded(it, code, TimedTrade(step.trade, at)) }
            tell(code) { QuoteChanged(it, code, quote) }
        }
        // Never bookBeforeTrade. It can show lots that the user could not get.
        if (hasNewBook) tell(code) { BookChanged(it, code, step.book) }
    }

    /** Without a [code], the event is for every reader. */
    private inline fun tell(code: StockCode?, event: (seq: Long) -> MarketEvent) {
        val numbered = event(++seq)
        for (reader in readers) {
            if (code == null || code in reader.codes) reader.channel.trySend(numbered)
        }
    }

    /** Gives [reader] a snapshot of its stocks and from now on every event. */
    fun open(reader: Reader, market: Market) {
        val stocks = reader.codes.associateWith { code ->
            StockSnapshot(market.quote(code), market.book(code), market.trades(code))
        }
        // A number of its own. Otherwise, a snapshot right after a drop would look like an old event.
        reader.channel.trySend(Snapshot(++seq, market.sessionId, stocks))
        readers += reader
    }

    fun close(reader: Reader) {
        readers -= reader
    }

    /** Somebody who wants the events of the stocks with these [codes]. */
    class Reader(val codes: Set<StockCode>) {
        /**
         * It has no limit, so that a slow reader neither holds up the exchange nor misses an event.
         * The price is memory: about 15 MB for each session of all stocks that nobody reads.
         */
        val channel = Channel<MarketEvent>(Channel.UNLIMITED)
    }
}
