package dev.lotwise.core.data

import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import kotlinx.collections.immutable.persistentListOf

// Short ways to write a market and its orders for a test.

fun stockInfo(
    code: String,
    name: String = "$code Company",
    sector: StockSector = StockSector.Finance,
) = StockInfo(StockCode(code), name, sector)

/** A quote with one price, except for its [reference]. */
fun stockQuote(price: Int, reference: Int = price, value: Long = 0): StockQuote =
    Price(price).let { StockQuote(it, Price(reference), it, it, it, Rupiah(value)) }

fun stockDetails(
    quote: StockQuote,
    book: StockBook = StockBook(persistentListOf(), persistentListOf()),
    trades: List<StockTrade> = emptyList(),
) = StockDetails(quote, book, persistentListOf<StockTrade>().addingAll(trades))

fun terms(price: Int, lots: Int) = OrderTerms(Price(price), Lots(lots))
