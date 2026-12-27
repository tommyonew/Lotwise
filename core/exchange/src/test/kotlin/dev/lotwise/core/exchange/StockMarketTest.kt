package dev.lotwise.core.exchange

import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.model.price
import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The order book and the trades of SPEC.md §5.2.
 *
 * As in [PriceWalkTest], no test names a random number, and what depends on chance has a wide
 * margin.
 */
class StockMarketTest {
    @Test
    fun `the first book lies around the start price, up to 5 levels a side inside the limits`() {
        // The reference, the start price, and the levels from the best one on. The limits of 1,000
        // are 850 and 1,250, and those of 50 are 50 and 67.
        assertFirstBook(500, 500, listOf(500, 498, 496, 494, 492), listOf(505, 510, 515, 520, 525))
        assertFirstBook(498, 498, listOf(498, 496, 494, 492, 490), listOf(500, 505, 510, 515, 520))
        assertFirstBook(1_000, 860, listOf(860, 855, 850), listOf(865, 870, 875, 880, 885))
        assertFirstBook(1_000, 850, listOf(850), listOf(855, 860, 865, 870, 875))
        assertFirstBook(
            1_000,
            1_240,
            listOf(1_240, 1_235, 1_230, 1_225, 1_220),
            listOf(1_245, 1_250),
        )
        assertFirstBook(1_000, 1_250, listOf(1_250, 1_245, 1_240, 1_235, 1_230), emptyList())
        assertFirstBook(50, 50, listOf(50), listOf(51, 52, 53, 54, 55))
    }

    @Test
    fun `every stock has a full book in every step, also from a daily limit`() {
        for (stock in STOCKS) {
            for (start in stock.startPrice.andItsLimits()) {
                assertBooksAreFull(
                    StockMarket(SEED, stock, price = start),
                    stock.startPrice,
                    SESSION,
                )
            }
        }
    }

    @Test
    fun `a stock has a full book at any price`() = runTest {
        checkAll(FIXED_SEED, Arb.long(), Arb.price()) { seed, reference ->
            for (start in reference.andItsLimits()) {
                assertBooksAreFull(StockMarket(seed, stock(), reference, start), reference, 200)
            }
        }
    }

    @Test
    fun `a trade has the price of the walk and is at the best bid or the best offer before it`() {
        for (stock in STOCKS) {
            for (start in stock.startPrice.andItsLimits()) {
                val walk = PriceWalk(SEED, stock, price = start)
                val market = StockMarket(SEED, stock, price = start)
                repeat(SESSION) {
                    val step = market.step()

                    assertEquals("${stock.code}", walk.step(), step.trade?.price)
                    for (book in listOf(step.bookBeforeTrade, step.book)) {
                        val best = listOf(book.bestBid?.price, book.bestOffer?.price)
                        assertTrue("${stock.code}: ${walk.price} in $book", walk.price in best)
                    }
                }
            }
        }
    }

    @Test
    fun `when one side is empty at a limit, the stock trades on the other side`() {
        // A session soon leaves its limit. The first steps of 1,000 sessions hold many such trades.
        fun oneSidedSteps(limit: Int) = (1L..1_000L).flatMap { seed ->
            val market = StockMarket(seed, stock(price = 1_000), price = Price(limit))
            List(10) { market.step() }
                .filter { it.bookBeforeTrade.run { bids.isEmpty() || offers.isEmpty() } }
        }

        val withoutBids = oneSidedSteps(limit = 850)
        assertTrue("${withoutBids.size}", withoutBids.size >= 100)
        for (step in withoutBids) {
            assertEquals(Price(850), step.bookBeforeTrade.bestOffer?.price)
            assertEquals(Price(850), step.trade?.price)
        }

        val withoutOffers = oneSidedSteps(limit = 1_250)
        assertTrue("${withoutOffers.size}", withoutOffers.size >= 100)
        for (step in withoutOffers) {
            assertEquals(Price(1_250), step.bookBeforeTrade.bestBid?.price)
            assertEquals(Price(1_250), step.trade?.price)
        }
    }

    @Test
    fun `the lots of a trade come from its level and are gone after it`() {
        forEachTrade { stock, before, trade, after ->
            val level = before.levelOf(trade)
            assertTrue("${stock.code}: $trade from $level", trade.lots in Lots(1)..level.lots)
            if (trade.lots < level.lots) assertEquals(before.after(trade), after)
        }
    }

    @Test
    fun `when a trade empties the best level, its price goes over to the other side`() {
        val emptied = mutableMapOf<StockCode, Int>()
        val trades = mutableMapOf<StockCode, Int>()
        forEachTrade { stock, before, trade, after ->
            trades.merge(stock.code, 1, Int::plus)
            if (trade.lots == before.levelOf(trade).lots) {
                emptied.merge(stock.code, 1, Int::plus)
                // All other levels keep their lots, but the last one of the growing side drops out.
                if (trade.price == before.bestOffer?.price) {
                    assertEquals(trade.price, after.bestBid?.price)
                    assertEquals(before.bids.take(4), after.bids.drop(1))
                    assertEquals(before.offers.drop(1), after.offers.take(before.offers.size - 1))
                } else {
                    assertEquals(trade.price, after.bestOffer?.price)
                    assertEquals(before.offers.take(4), after.offers.drop(1))
                    assertEquals(before.bids.drop(1), after.bids.take(before.bids.size - 1))
                }
            }
        }

        for (code in STOCKS.map { it.code }) {
            val (some, all) = emptied.getOrDefault(code, 0) to trades.getValue(code)
            assertTrue("$code: $some of $all trades", some > 0 && some < all / 2)
        }
    }

    @Test
    fun `the book moves before a trade only when its price is out of reach`() {
        for (stock in STOCKS) {
            val market = StockMarket(SEED, stock)
            repeat(SESSION) {
                val last = market.book
                val step = market.step()
                val book = step.bookBeforeTrade
                val price = step.trade?.price
                val bid = last.bestBid?.price
                val offer = last.bestOffer?.price
                when {
                    price == null || price == bid || price == offer -> {
                        assertEquals(last.bids.prices(), book.bids.prices())
                        assertEquals(last.offers.prices(), book.offers.prices())
                    }

                    // Somebody buys above the old best offer, or sells below the old best bid.
                    offer != null && price > offer -> assertEquals(price, book.bestOffer?.price)

                    else -> assertEquals(price, book.bestBid?.price)
                }
            }
        }
    }

    @Test
    fun `a step without a trade leaves one book`() {
        val market = StockMarket(SEED, stock(trades = 1))
        val quiet = List(100) { market.step() }.filter { it.trade == null }

        assertTrue("${quiet.size}", quiet.size > 50)
        for (step in quiet) assertEquals(step.bookBeforeTrade, step.book)
    }

    @Test
    fun `most levels keep their lots from one step to the next, but not for ever`() {
        for (stock in STOCKS) {
            val market = StockMarket(SEED, stock)
            var (levels, kept, changedWithoutTrade) = List(3) { 0 }
            repeat(SESSION) {
                val before = market.book
                val step = market.step()
                val same = step.book.bids.count { it in before.bids } +
                    step.book.offers.count { it in before.offers }
                val all = step.book.bids.size + step.book.offers.size
                levels += all
                kept += same
                if (step.trade == null) changedWithoutTrade += all - same
            }

            assertTrue("${stock.code}: $kept of $levels levels", kept * 3 > levels * 2)
            assertTrue("${stock.code}: $changedWithoutTrade", changedWithoutTrade >= 20)
        }
    }

    @Test
    fun `levels have different lots, and more of them in a cheap or a busy stock`() {
        for (stock in STOCKS) {
            val lots = StockMarket(SEED, stock).book.lots()
            assertTrue("${stock.code}: $lots", lots.distinct().size >= 4)
        }

        fun lotsOf(stock: Stock) =
            (1L..20L).sumOf { seed -> StockMarket(seed, stock).book.lots().sum() }
        assertTrue(lotsOf(stock(price = 100)) > 10 * lotsOf(stock(price = 10_000)))
        assertTrue(lotsOf(stock(trades = 1_000)) > 3 * lotsOf(stock(trades = 100)))
    }

    @Test
    fun `the same seed gives the same books and trades, whatever else is traded`() {
        val markets = STOCKS.associate { it.code to StockMarket(SEED, it) }
        val withNewStock = (listOf(stock("ZZZZZ")) + STOCKS.reversed())
            .associate { it.code to StockMarket(SEED, it) }

        repeat(SESSION) {
            val steps = withNewStock.mapValues { (_, market) -> market.step() }
            for ((code, market) in markets) {
                val step = market.step()
                assertTrue("$code: $step, ${steps[code]}", step == steps[code])
            }
        }
    }

    @Test
    fun `two stocks, or two seeds, do not have the same lots`() {
        val books = listOf("AAAAA", "AAAAB", "AAABA", "BAAAA", "ZZZZZ").flatMap { code ->
            listOf(-1L, 0L, 1L, 2L, 1L shl 32).map { seed -> StockMarket(seed, stock(code)).book }
        }

        assertEquals(books.size, books.distinct().size)
    }

    @Test
    fun `lots that somebody else takes are gone, and the next step fills up the levels`() {
        // This stock hardly ever trades or changes its lots by itself.
        val market = StockMarket(SEED, stock(trades = 1))
        val (first, second, third) = market.book.offers
        val bids = market.book.bids

        market.take(Trade(first.price, first.lots))
        market.take(Trade(second.price, Lots(1)))

        val left = BookLevel(second.price, second.lots - Lots(1))
        assertEquals(listOf(left, third), market.book.offers.take(2))
        val next = market.step()
        assertNull(next.trade)
        assertEquals(first.price, next.book.bestOffer?.price)
        assertEquals(listOf(left, third), next.book.offers.drop(1).take(2))
        assertEquals(bids, next.book.bids)
    }

    @Test
    fun `prices do not depend on what somebody else takes`() {
        val stock = stock()
        val walk = PriceWalk(SEED, stock)
        val market = StockMarket(SEED, stock)
        repeat(SESSION) {
            // Whole levels, up to all of them.
            repeat(it % 6) {
                market.book.bestOffer?.let { best -> market.take(Trade(best.price, best.lots)) }
            }
            assertEquals(walk.step(), market.step().trade?.price)
            assertFull(market.book, stock.startPrice.pricesInside())
        }
    }

    @Test
    fun `with a new reference, the book at a limit is full again at once`() {
        val market = StockMarket(SEED, stock(price = 1_000), price = Price(1_250))
        val bids = market.book.bids

        market.resetReference()

        assertEquals(bids, market.book.bids)
        assertEquals(listOf(1_255, 1_260, 1_265, 1_270, 1_275), market.book.offers.prices())
        // The new limits are 1,065 and 1,560, as in PriceWalkTest.
        assertBooksAreFull(market, reference = Price(1_250), steps = SESSION)
    }

    private fun assertFirstBook(reference: Int, price: Int, bids: List<Int>, offers: List<Int>) {
        val book = StockMarket(SEED, stock(), Price(reference), Price(price)).book
        assertEquals("bids at $price", bids, book.bids.prices())
        assertEquals("offers at $price", offers, book.offers.prices())
    }

    private fun assertBooksAreFull(market: StockMarket, reference: Price, steps: Int) {
        val inside = reference.pricesInside()
        assertFull(market.book, inside)
        repeat(steps) {
            val step = market.step()
            assertFull(step.bookBeforeTrade, inside)
            assertFull(step.book, inside)
            assertTrue(step.book == market.book)
        }
    }

    /**
     * The best bid and the best offer are neighbours in [inside], all prices of the day from the
     * lowest one on. Each side has the 5 prices from there, or all that are left.
     */
    private fun assertFull(book: OrderBook, inside: List<Price>) {
        val bids = book.bids.map { it.price }
        val firstOffer = if (bids.isEmpty()) 0 else inside.indexOf(bids.first()) + 1
        assertEquals(inside.take(firstOffer).takeLast(5).reversed(), bids)
        assertEquals(inside.drop(firstOffer).take(5), book.offers.map { it.price })
    }

    /** Runs a session of every stock from its reference and from both limits. */
    private fun forEachTrade(check: (Stock, OrderBook, Trade, OrderBook) -> Unit) {
        for (stock in STOCKS) {
            for (start in stock.startPrice.andItsLimits()) {
                val market = StockMarket(SEED, stock, price = start)
                repeat(SESSION) {
                    val step = market.step()
                    step.trade?.let { check(stock, step.bookBeforeTrade, it, step.book) }
                }
            }
        }
    }

    private fun OrderBook.levelOf(trade: Trade): BookLevel =
        listOfNotNull(bestBid, bestOffer).single { it.price == trade.price }

    private fun OrderBook.lots(): List<Int> = (bids + offers).map { it.lots.value }

    private fun List<BookLevel>.prices(): List<Int> = map { it.price.value }

    private fun Price.andItsLimits(): List<Price> =
        DailyLimits(this).let { listOf(this, it.lower, it.upper) }

    /** All prices inside the daily limits of this reference. */
    private fun Price.pricesInside(): List<Price> {
        val limits = DailyLimits(this)
        return generateSequence(limits.lower) { it.stepUp() }.takeWhile { it in limits }.toList()
    }

    private fun stock(code: String = "ABCDE", price: Int = 1_000, trades: Int = 1_000) =
        Stock(StockCode(code), "Any", Sector.Finance, Price(price), trades)

    private companion object {
        const val SEED = 1L

        /** The steps of a session: 10 minutes of 4 steps a second. */
        const val SESSION = 2_400

        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1, iterations = 200)
    }
}
