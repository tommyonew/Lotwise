package dev.lotwise.core.exchange

import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.times
import kotlin.random.Random

/**
 * The order book and the trades of one [stock], market step by market step (SPEC.md §5.2). Its
 * prices are those of a [PriceWalk] with the same arguments.
 *
 * The last price is always the best bid or the best offer, and the other one of the two is one price
 * step away. At a daily limit it can be missing. At the start, the price is the best bid.
 */
internal class StockMarket(
    seed: Long,
    private val stock: Stock,
    reference: Price = stock.startPrice,
    price: Price = reference,
) : TradedStock {
    private val walk = PriceWalk(seed, stock, reference, price)

    // A generator of its own, so that the prices do not depend on the lots in the book. Its seed is a
    // number of the first generator, because with the same seed both would give the same numbers.
    private val random = Random(randomOf(seed, stock.code).nextLong())

    /** Whether the last price is the best bid. If not, it is the best offer. */
    private var isAtBid = true

    override val limits: DailyLimits get() = walk.limits

    override var book: OrderBook = OrderBook(emptyList(), emptyList())
        private set

    init {
        fillBook()
    }

    /**
     * Runs one market step:
     *
     * 1. Some levels get more or fewer lots.
     * 2. When the price of the next trade is not in reach, the book moves by one price step: up to a
     *    price above the best offer, or down to a price below the best bid.
     * 3. The trade takes lots from the best bid or the best offer.
     * 4. When it takes all of them, the price goes over to the other side: an empty best offer
     *    becomes the best bid, and the offers start one price step higher.
     */
    fun step(): MarketStep {
        val lastPrice = walk.price
        val hasTraded = walk.step() != null
        // Who lifts the price buys at the best offer, and who lowers it sells at the best bid.
        if (walk.price > lastPrice) isAtBid = false
        if (walk.price < lastPrice) isAtBid = true
        book = OrderBook(book.bids.map(::changed), book.offers.map(::changed))
        fillBook()

        val bookBeforeTrade = book
        val trade = if (hasTraded) trade() else null
        return MarketStep(bookBeforeTrade, trade, book)
    }

    private fun trade(): Trade {
        val level = checkNotNull(if (isAtBid) book.bestBid else book.bestOffer) {
            "The last price has no level in $book"
        }
        val trade = Trade(level.price, tradedLots(level.lots))
        take(trade)
        if (trade.lots == level.lots) {
            isAtBid = !isAtBid
            fillBook()
        }
        return trade
    }

    /** As in [TradedStock]. An empty level is missing until the next step fills the book up. */
    override fun take(trade: Trade) {
        book = book.after(trade)
    }

    /** Makes the last price the new reference. The book then reaches up to the new limits. */
    fun resetReference() {
        walk.resetReference()
        fillBook()
    }

    /** Gives each side its levels around the last price. A level that exists keeps its lots. */
    private fun fillBook() {
        val price = walk.price
        val bestBid = if (isAtBid) price else below(price)
        val bestOffer = if (isAtBid) above(price) else price
        book = OrderBook(
            bids = levels(generateSequence(bestBid, ::below), book.bids),
            offers = levels(generateSequence(bestOffer, ::above), book.offers),
        )
    }

    private fun levels(prices: Sequence<Price>, existing: List<BookLevel>): List<BookLevel> =
        prices.take(LEVELS)
            .map { price ->
                existing.find { it.price == price } ?: BookLevel(price, newLots(price))
            }
            .toList()

    private fun below(price: Price): Price? =
        if (price > walk.limits.lower) price.stepDown() else null

    private fun above(price: Price): Price? =
        if (price < walk.limits.upper) price.stepUp() else null

    /**
     * Lots for a new level at [price]: more for a busy stock, and more for a cheap one. The average
     * is rounded down, but a level has at least 1 lot.
     */
    private fun newLots(price: Price): Lots {
        val value = stock.tradesPer1000Steps * VALUE_PER_TRADE
        val average = (value / (price * Lots(1)).value).toInt()
        return Lots(1 + random.nextInt(maxOf(1, 2 * average)))
    }

    /** The [level] after one step. Most of the time it is the same. */
    private fun changed(level: BookLevel): BookLevel {
        if (random.nextInt(10_000) >= stock.tradesPer1000Steps) return level
        // Half of the way to new lots, so that a level neither jumps nor grows without an end.
        return level.copy(lots = Lots((level.lots.value + newLots(level.price).value) / 2))
    }

    /** Most trades take up to a quarter of the [available] lots, and some take all of them. */
    private fun tradedLots(available: Lots): Lots = when {
        random.nextInt(TRADES_PER_EMPTY_LEVEL) == 0 -> available
        else -> Lots(1 + random.nextInt(maxOf(1, available.value / 4)))
    }

    private companion object {
        /** The levels of each side, unless a daily limit cuts it off. */
        const val LEVELS = 5

        /**
         * A new level is worth about this many rupiah for each trade of its stock in 1,000 steps. So
         * a user with Rp100.000.000 can take a few levels of most stocks.
         */
        const val VALUE_PER_TRADE = 250_000L

        const val TRADES_PER_EMPTY_LEVEL = 8
    }
}

/**
 * What one market step did, in this order: the book became [bookBeforeTrade], then the [trade] took
 * lots from its best bid or best offer, and that left [book]. Without a trade, both books are the
 * same.
 */
internal data class MarketStep(
    val bookBeforeTrade: OrderBook,
    val trade: Trade?,
    val book: OrderBook,
)
