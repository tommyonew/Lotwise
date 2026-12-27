package dev.lotwise.core.exchange

import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/** The pause between two market steps (SPEC.md §5.2). */
internal val STEP = 250.milliseconds

private const val STEPS_PER_CANDLE = 40

private const val CANDLES_PER_SESSION = 60

/** 10 minutes (SPEC.md §5.4). */
internal const val STEPS_PER_SESSION = CANDLES_PER_SESSION * STEPS_PER_CANDLE

/**
 * All stocks of the exchange, step by step and session after session (SPEC.md §5.4).
 *
 * The first session begins at [start] with the id [firstSessionId]. Its references are the
 * [savedPrices], and for a stock without one its start price. The same arguments and the same times
 * always give the same sessions.
 *
 * It is not safe to use from two coroutines at once. [SimExchange] takes care of that.
 */
internal class Market(
    seed: Long,
    firstSessionId: Long,
    savedPrices: Map<StockCode, Price>,
    stocks: List<Stock>,
    start: Instant,
) {
    /** The id of the running session. */
    var sessionId: Long = firstSessionId
        private set

    private var stepsInSession = 0

    // The session id is a part of the seed. Without it, every start of the app would replay the same
    // moves, only from other prices.
    private val listings = stocks.associate { stock ->
        val price = savedPrices[stock.code] ?: stock.startPrice
        val market = StockMarket(seed * MORE_THAN_ALL_SESSIONS + firstSessionId, stock, price)
        stock.code to Listing(market, price, start)
    }

    /** The user's orders. A [step] fills them, and the end of a session ends them. */
    val orders = UserOrders(listings.mapValues { (_, listing) -> listing.market })

    /** The running session of a stock. */
    fun quote(code: StockCode): Quote = listings.getValue(code).quote

    /** The order book of a stock, without the lots that the user's orders have taken. */
    fun book(code: StockCode): OrderBook = listings.getValue(code).market.book

    /** The last [TRADES] trades of a stock at most, from the oldest to the newest. */
    fun trades(code: StockCode): List<TimedTrade> = listings.getValue(code).trades.toList()

    /** The candles of the session before and of the running one, up to the unfinished candle. */
    fun candles(code: StockCode): List<Candle> = listings.getValue(code).candles

    /**
     * Runs one market step of every stock, which ends at [now]. The last step of a candle also starts
     * the next candle, and the last step of a session also starts the next session.
     *
     * Returns what has changed, in this order.
     */
    fun step(now: Instant): List<MarketUpdate> {
        val updates = mutableListOf<MarketUpdate>()
        for ((code, listing) in listings) {
            val lastBook = listing.market.book
            val step = listing.step(now)
            val hasNewBook = step.book != lastBook
            updates += MarketUpdate.Stepped(code, step, listing.quote, now, hasNewBook)
            // After the trade of the market, so the user gets only lots that are left in this book.
            orders.match(code, now, updates::add)
        }

        stepsInSession++
        if (stepsInSession % STEPS_PER_CANDLE == 0) {
            for (listing in listings.values) listing.startCandle(now)
        }
        if (stepsInSession == STEPS_PER_SESSION) {
            orders.endSession(updates::add)
            stepsInSession = 0
            sessionId++
            updates += MarketUpdate.SessionStarted(sessionId)
            for ((code, listing) in listings) {
                val lastBook = listing.market.book
                listing.startSession()
                // The user has emptied levels in the last step, or the new limits leave more room.
                val book = listing.market.book
                if (book != lastBook) updates += MarketUpdate.BookChanged(code, book)
            }
        }
        return updates
    }

    /** One stock with its running session. */
    private class Listing(val market: StockMarket, price: Price, start: Instant) {
        var quote = Quote(reference = price)
            private set

        val trades = ArrayDeque<TimedTrade>()

        private var finishedCandles = emptyList<Candle>()

        private var candle = Candle(start, lastPrice = price)

        val candles: List<Candle> get() = finishedCandles + candle

        fun step(now: Instant): MarketStep {
            val step = market.step()
            step.trade?.let { trade ->
                quote = quote.after(trade)
                candle = candle.after(trade)
                if (trades.size == TRADES) trades.removeFirst()
                trades += TimedTrade(trade, now)
            }
            return step
        }

        fun startCandle(now: Instant) {
            finishedCandles = candles
            candle = Candle(now, lastPrice = quote.price)
        }

        fun startSession() {
            market.resetReference()
            quote = Quote(reference = quote.price)
            // Only the session that has just ended. Otherwise the list would grow for ever.
            finishedCandles = finishedCandles.takeLast(CANDLES_PER_SESSION)
        }
    }

    private companion object {
        /**
         * A prime above the number of sessions in 19 years. So a seed with one session id never gives
         * the same number as a neighbouring seed with another one.
         */
        const val MORE_THAN_ALL_SESSIONS = 1_000_003L

        /** As many as a screen shows of one stock (SPEC.md §7). */
        const val TRADES = 100
    }
}

/** Something that changed in the [Market]. */
internal sealed interface MarketUpdate {
    /**
     * One stock did its part of a step, which ended [at] this time. The [quote] is the one after it,
     * and [hasNewBook] says whether the book is another one than before the step.
     */
    data class Stepped(
        val code: StockCode,
        val step: MarketStep,
        val quote: Quote,
        val at: Instant,
        val hasNewBook: Boolean,
    ) : MarketUpdate

    /** An order of the user is new or has changed. */
    data class OrderChanged(val order: RemoteOrder) : MarketUpdate

    /** A stock has another book, without a step of the market. */
    data class BookChanged(val code: StockCode, val book: OrderBook) : MarketUpdate

    /** The session before is over, and this one runs. Every stock has a new quote. */
    data class SessionStarted(val sessionId: Long) : MarketUpdate
}
