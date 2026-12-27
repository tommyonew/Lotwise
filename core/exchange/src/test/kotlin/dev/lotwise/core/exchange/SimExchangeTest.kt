package dev.lotwise.core.exchange

import dev.lotwise.core.exchange.MarketUpdate.SessionStarted
import dev.lotwise.core.exchange.MarketUpdate.Stepped
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sessions, candles and quotes of SPEC.md §5.4, in virtual time.
 *
 * As in [PriceWalkTest], no test names a random number. What a candle or a quote must be is worked
 * out from the trades that the exchange reports.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SimExchangeTest {
    @Test
    fun `the start-up session takes no time, and its 60 candles end when the live one starts`() =
        runTest {
            val run = start(STOCKS + QUIET)

            assertEquals(0, currentTime)
            for (code in run.codes) {
                val candles = run.candles(code)
                val starts = List(61) { NOW - 10.minutes + 10.seconds * it }
                assertEquals(starts, candles.map { it.start })
                for (candle in candles) {
                    val (_, open, high, low, close) = candle
                    assertTrue("$code: $candle", low <= minOf(open, close))
                    assertTrue("$code: $candle", high >= maxOf(open, close))
                }
                // The last price is the reference of the live session, which has no trade yet.
                val last = candles[59].close
                assertEquals(candleOf(NOW, before = last, trades = emptyList()), candles[60])
                assertEquals(quoteOf(last, trades = emptyList()), run.quote(code))
            }
        }

    @Test
    fun `each of the 60 candles of a session has the trades of its 40 steps`() = runTest {
        val run = start(STOCKS + QUIET)
        val references = run.codes.associateWith { run.quote(it).reference }

        steps(SESSION)

        for (code in run.codes) {
            var last = references.getValue(code)
            val expected = run.stepsOf(code).chunked(40).mapIndexed { index, steps ->
                candleOf(NOW + 10.seconds * index, last, steps.trades()).also { last = it.close }
            }
            assertEquals(60, expected.size)
            // Behind them is the first candle of the next session.
            assertEquals("$code", expected, run.candles(code).dropLast(1))
        }
        assertTrue(run.candles(QUIET.code).any { it.lots == Lots(0) })
    }

    @Test
    fun `the last candle is the unfinished one with the trades so far`() = runTest {
        val run = start(listOf(BUSY))
        val reference = run.quote(BUSY.code).reference
        fun trades() = run.stepsOf(BUSY.code).trades()

        steps(39)
        assertEquals(61, run.candles(BUSY.code).size)
        assertEquals(candleOf(NOW, reference, trades()), run.candles(BUSY.code).last())

        steps(1)
        val first = candleOf(NOW, reference, trades())
        val empty = candleOf(NOW + 10.seconds, before = first.close, trades = emptyList())
        assertEquals(listOf(first, empty), run.candles(BUSY.code).drop(60))

        steps(1)
        val second = candleOf(NOW + 10.seconds, first.close, trades().drop(40))
        assertEquals(listOf(first, second), run.candles(BUSY.code).drop(60))
    }

    @Test
    fun `a quote sums up the trades of its session and agrees with the candles`() = runTest {
        val run = start(STOCKS + QUIET)
        val references = run.codes.associateWith { run.quote(it).reference }

        steps(SESSION - 1)

        for (code in run.codes) {
            val steps = run.stepsOf(code)
            for (count in 1..steps.size step 30) {
                val expected = quoteOf(references.getValue(code), steps.take(count).trades())
                assertEquals("$code after $count steps", expected, steps[count - 1].quote)
            }

            val quote = run.quote(code)
            assertEquals(steps.last().quote, quote)
            val candles = run.candles(code).drop(60)
            val traded = candles.filter { it.lots > Lots(0) }
            assertEquals("$code", traded.first().open, quote.open)
            assertEquals("$code", traded.maxOf { it.high }, quote.high)
            assertEquals("$code", traded.minOf { it.low }, quote.low)
            assertEquals("$code", candles.last().close, quote.price)
        }
        assertEquals(Rupiah(0), run.stepsOf(QUIET.code).first().quote.value)
    }

    @Test
    fun `a session has 2,400 steps, and its last prices are the references of the next one`() =
        runTest {
            val run = start(listOf(BUSY, QUIET), firstSessionId = 7)
            // The start-up session was 7.
            assertEquals(8, run.sessionId())

            for (next in 9L..11L) {
                run.updates.clear()
                steps(SESSION - 1)
                assertEquals(next - 1, run.sessionId())
                // The session before and this one, however long the exchange runs.
                for (code in run.codes) assertEquals(120, run.candles(code).size)

                steps(1)
                assertEquals(next, run.sessionId())
                assertEquals(SessionStarted(next), run.updates.last())
                // Every stock in every step, and the new session only after all of them.
                val codes = run.updates.dropLast(1).map { (it as Stepped).code }
                assertEquals(List(SESSION) { run.codes }.flatten(), codes)
                for (code in run.codes) {
                    val last = run.stepsOf(code).last().quote.price
                    assertEquals(quoteOf(last, trades = emptyList()), run.quote(code))
                    assertEquals(61, run.candles(code).size)
                }
            }
        }

    @Test
    fun `every session trades inside the limits of its own reference`() = runTest {
        // From 60 it is only 9 price steps to the lower limit, so these stocks often reach it.
        val cheap = listOf("AAAAA", "BBBBB", "CCCCC", "DDDDD", "EEEEE").map { stock(it, 60) }
        val run = start(cheap)

        steps(2 * SESSION)

        for (code in run.codes) {
            for ((_, step, quote) in run.stepsOf(code)) {
                val limits = DailyLimits(quote.reference)
                val (bids, offers) = step.bookBeforeTrade.run { bids to offers }
                val prices = (bids + offers).map { it.price }
                // A side has 5 levels, or it ends at the limit.
                assertTrue("$prices, $limits", prices.all { it in limits })
                assertTrue("$prices, $limits", bids.size == 5 || prices.min() == limits.lower)
                assertTrue("$prices, $limits", offers.size == 5 || prices.max() == limits.upper)
            }
        }
    }

    @Test
    fun `a stock starts from its saved price, or from its start price without one`() = runTest {
        val old = stock("SAVED", price = 1_000, trades = 1)
        val new = stock("ADDED", price = 1_000, trades = 1)
        val savedPrices = mapOf(old.code to Price(5_000), StockCode("OTHER") to Price(100))

        val run = start(listOf(old, new), savedPrices = savedPrices)

        // There is hardly a trade in the first candle, and one moves the price by one step at most.
        assertTrue(run.candles(old.code).first().open in Price(4_990)..Price(5_025))
        assertTrue(run.candles(new.code).first().open in Price(995)..Price(1_005))
    }

    @Test
    fun `the same arguments give the same sessions`() = runTest {
        val (one, other) = List(2) { start(seed = 5, firstSessionId = 3) }

        steps(100)

        assertTrue(one.updates == other.updates)
        for (code in one.codes) assertEquals(one.candles(code), other.candles(code))
    }

    @Test
    fun `another seed or another first session id gives other moves from the same prices`() =
        runTest {
            val runs = listOf(1L to 1L, 1L to 2L, 1L to 3L, 2L to 1L, 2L to 2L, 0L to 1L)
                .map { (seed, id) -> start(seed = seed, firstSessionId = id) }

            for (code in STOCKS.map { it.code }) {
                val moves = runs.map { run -> run.candles(code).map { it.close } }
                assertEquals("$code", runs.size, moves.distinct().size)
            }
        }

    @Test
    fun `after the phone has slept, no steps are made up for, and new candles have the new time`() =
        runTest {
            val run = start(listOf(BUSY))
            steps(20)

            run.clock.slept = 3.hours
            steps(20)

            assertEquals(40, run.updates.size)
            val starts = run.candles(BUSY.code).drop(60).map { it.start }
            assertEquals(listOf(NOW, NOW + 3.hours + 10.seconds), starts)
        }

    @Test
    fun `nobody gets in before a step is complete and reported`() = runTest {
        val exchange = SimExchange(1, 1, TestClock(this), stocks = listOf(BUSY))
        val seen = mutableListOf<String>()
        backgroundScope.launch {
            exchange.run {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    exchange.withMarket { seen += "another coroutine" }
                }
                seen += "step"
            }
        }

        steps(2)

        assertEquals(List(2) { listOf("step", "another coroutine") }.flatten(), seen)
    }

    @Test
    fun `a cancelled exchange stops, can still be read, and does not run twice`() = runTest {
        val run = start(listOf(BUSY))
        steps(50)
        val candles = run.candles(BUSY.code)

        run.job.cancel()
        steps(SESSION)

        assertTrue(run.job.isCancelled && run.job.isCompleted)
        assertEquals(50, run.updates.size)
        assertEquals(candles, run.candles(BUSY.code))
        val again = async { runCatching { run.exchange.run {} } }
        runCurrent()
        assertThrows(IllegalStateException::class.java) { again.getCompleted().getOrThrow() }
    }

    @Test
    fun `the start-up session can be cancelled, and nobody gets a half of it`() = runTest {
        val exchange = SimExchange(1, 1, TestClock(this), stocks = listOf(BUSY))
        val job = backgroundScope.launch { exchange.run {} }
        val reader = backgroundScope.launch { exchange.withMarket { it.candles(BUSY.code) } }
        launch { job.cancel() }

        runCurrent()

        assertTrue(job.isCompleted)
        assertFalse(reader.isCompleted)
    }

    /** An exchange that runs in virtual time, and what it has reported from the live sessions. */
    private class Run(
        scope: TestScope,
        stocks: List<Stock>,
        seed: Long,
        firstSessionId: Long,
        savedPrices: Map<StockCode, Price>,
    ) {
        val clock = TestClock(scope)
        val exchange = SimExchange(seed, firstSessionId, clock, savedPrices, stocks)
        val codes = stocks.map { it.code }
        val updates = mutableListOf<MarketUpdate>()
        val job = scope.backgroundScope.launch { exchange.run { updates += it } }

        fun stepsOf(code: StockCode): List<Stepped> =
            updates.filterIsInstance<Stepped>().filter { it.code == code }

        suspend fun candles(code: StockCode) = exchange.withMarket { it.candles(code) }

        suspend fun quote(code: StockCode) = exchange.withMarket { it.quote(code) }

        suspend fun sessionId() = exchange.withMarket { it.sessionId }
    }

    /** Creates an exchange that has just finished its start-up session. */
    private fun TestScope.start(
        stocks: List<Stock> = STOCKS,
        seed: Long = 1,
        firstSessionId: Long = 1,
        savedPrices: Map<StockCode, Price> = emptyMap(),
    ): Run = Run(this, stocks, seed, firstSessionId, savedPrices).also { runCurrent() }

    private fun TestScope.steps(count: Int) {
        advanceTimeBy(250.milliseconds * count)
        runCurrent()
    }

    /** The virtual time from [NOW] on. While the phone has [slept], only this clock went on. */
    private class TestClock(private val scope: TestScope) : Clock {
        var slept = Duration.ZERO

        override fun now(): Instant = NOW + scope.currentTime.milliseconds + slept
    }

    private fun List<Stepped>.trades(): List<Trade> = mapNotNull { it.step.trade }

    private fun candleOf(start: Instant, before: Price, trades: List<Trade>): Candle {
        val prices = trades.map { it.price }.ifEmpty { listOf(before) }
        val lots = Lots(trades.sumOf { it.lots.value })
        return Candle(start, prices.first(), prices.max(), prices.min(), prices.last(), lots)
    }

    private fun quoteOf(reference: Price, trades: List<Trade>): Quote {
        val prices = trades.map { it.price }.ifEmpty { listOf(reference) }
        return Quote(
            price = prices.last(),
            reference = reference,
            open = prices.first(),
            high = prices.max(),
            low = prices.min(),
            // 1 lot is 100 shares.
            value = Rupiah(trades.sumOf { it.price.value * 100L * it.lots.value }),
        )
    }

    private companion object {
        val NOW = Instant.parse("2026-12-27T10:00:00Z")

        /** The steps of a session: 10 minutes of 4 steps a second. */
        const val SESSION = 2_400

        /** Trades in every step. */
        val BUSY = stock("BUSYY", trades = 1_000)

        /** Trades once in 25 seconds, so that many of its candles have no trade. */
        val QUIET = stock("QUIET", trades = 10)

        fun stock(code: String, price: Int = 1_000, trades: Int = 1_000) =
            Stock(StockCode(code), "Any", Sector.Finance, Price(price), trades)
    }
}
