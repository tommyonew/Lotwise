package dev.lotwise.core.data

import dev.lotwise.core.exchange.BookLevel
import dev.lotwise.core.exchange.Candle
import dev.lotwise.core.exchange.OrderBook
import dev.lotwise.core.exchange.Quote
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.exchange.TimedTrade
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

// The only place where types of the exchange become those that a feature can see (SPEC.md §8).

internal fun Stock.toStockInfo() = StockInfo(code, name, StockSector.valueOf(sector.name))

internal fun Quote.toStockQuote() = StockQuote(price, reference, open, high, low, value)

internal fun OrderBook.toStockBook() = StockBook(bids.toPriceLevels(), offers.toPriceLevels())

private fun List<BookLevel>.toPriceLevels(): ImmutableList<PriceLevel> =
    map { PriceLevel(it.price, it.lots) }.toImmutableList()

internal fun TimedTrade.toStockTrade(number: Long) = StockTrade(number, trade.price, trade.lots, at)

internal fun Candle.toStockCandle() = StockCandle(start, open, high, low, close, lots)
