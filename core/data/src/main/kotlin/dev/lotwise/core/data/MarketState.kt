package dev.lotwise.core.data

import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.MarketEvent.BookChanged
import dev.lotwise.core.exchange.MarketEvent.OrderChanged
import dev.lotwise.core.exchange.MarketEvent.QuoteChanged
import dev.lotwise.core.exchange.MarketEvent.SessionStarted
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.MarketEvent.Traded
import dev.lotwise.core.exchange.TimedTrade
import dev.lotwise.core.model.StockCode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentMap

/**
 * What the exchange has told about all stocks. The [quotes] are those of the [stocks], once more in
 * a map of their own.
 *
 * An event makes a new state, and everything that it does not change stays the same object in it.
 */
internal data class MarketState(
    val quotes: PersistentMap<StockCode, StockQuote>,
    val stocks: PersistentMap<StockCode, StockDetails>,
)

/** The state after the [event], which has to be a snapshot when nothing is known yet. */
internal fun MarketState?.after(event: MarketEvent): MarketState {
    if (event is Snapshot) return event.toState(before = this)
    checkNotNull(this) { "$event came before the first snapshot" }
    return when (event) {
        is Snapshot, is OrderChanged, is SessionStarted -> this

        is QuoteChanged -> {
            val quote = event.quote.toStockQuote()
            withStock(event.code) { it.copy(quote = quote) }
                .copy(quotes = quotes.putting(event.code, quote))
        }

        is BookChanged -> withStock(event.code) { it.copy(book = event.book.toStockBook()) }

        is Traded -> withStock(event.code) { it.copy(trades = it.trades.after(event.trade)) }
    }
}

private fun Snapshot.toState(before: MarketState?): MarketState {
    val details = stocks.mapValues { (code, stock) ->
        StockDetails(
            quote = stock.quote.toStockQuote(),
            book = stock.book.toStockBook(),
            trades = stock.trades.numberedAfter(before?.stocks?.get(code)?.trades?.firstOrNull()),
        )
    }
    val quotes = details.mapValues { it.value.quote }
    return MarketState(quotes.toPersistentMap(), details.toPersistentMap())
}

private inline fun MarketState.withStock(
    code: StockCode,
    change: (StockDetails) -> StockDetails,
): MarketState = copy(stocks = stocks.putting(code, change(stocks.getValue(code))))

private fun ImmutableList<StockTrade>.after(trade: TimedTrade): ImmutableList<StockTrade> {
    val number = (firstOrNull()?.number ?: 0) + 1
    return (listOf(trade.toStockTrade(number)) + take(TRADES - 1)).toImmutableList()
}

/**
 * The trades of a snapshot, from the newest to the oldest. The exchange does not number them. So
 * the [newest] trade that was known before says which numbers they had.
 */
private fun List<TimedTrade>.numberedAfter(newest: StockTrade?): ImmutableList<StockTrade> {
    val known = indexOfLast { newest != null && it.toStockTrade(newest.number) == newest }
    // Without the known one, all of them are newer.
    val first = (newest?.number ?: 0) - known
    return mapIndexed { i, trade -> trade.toStockTrade(first + i) }.asReversed().toImmutableList()
}
