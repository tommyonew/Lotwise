package dev.lotwise.core.exchange

import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.model.price
import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlin.math.sign
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The price movement of SPEC.md §5.2.
 *
 * No test names a random number or a whole sequence of prices, because a new version of Kotlin may
 * change its generator. What depends on chance is counted over 10,000 steps, with a wide margin.
 */
class PriceWalkTest {
    @Test
    fun `a price stays inside the limits and moves at most one step, only in a trade`() = runTest {
        checkAll(FIXED_SEED, Arb.long(), Arb.start()) { seed, start ->
            val walk = PriceWalk(seed, stock(trades = 500), start.reference, start.price)
            val limits = DailyLimits(start.reference)

            repeat(STEPS) {
                val before = walk.price
                val trade = walk.step()
                val after = walk.price

                // An invalid price needs no check: Price throws when somebody creates one.
                assertTrue("$after is outside $limits", after in limits)
                assertTrue(
                    "$before, then $after",
                    after == before || after == before.stepUp() || after == before.stepDown(),
                )
                assertEquals("the price after a trade at $trade", trade ?: before, after)
            }
        }
    }

    @Test
    fun `a price starts at the start price of the stock, or at another one inside the limits`() {
        val stock = stock(price = 1_000)

        assertEquals(Price(1_000), PriceWalk(SEED, stock).price)
        assertEquals(DailyLimits(Price(1_000)), PriceWalk(SEED, stock).limits)

        val saved = PriceWalk(SEED, stock, reference = Price(2_000))
        assertEquals(Price(2_000), saved.price)
        assertEquals(DailyLimits(Price(2_000)), saved.limits)

        // The limits of 1,000 are 850 and 1,250.
        for (inside in listOf(850, 1_250)) {
            assertEquals(Price(inside), PriceWalk(SEED, stock, price = Price(inside)).price)
        }
        for (outside in listOf(845, 1_255)) {
            assertThrows("$outside", IllegalArgumentException::class.java) {
                PriceWalk(SEED, stock, price = Price(outside))
            }
        }
    }

    @Test
    fun `the same seed gives the same trades`() {
        for (stock in STOCKS) {
            val first = PriceWalk(SEED, stock).trades()
            assertTrue("${stock.code}", first == PriceWalk(SEED, stock).trades())
        }
    }

    @Test
    fun `a stock moves the same alone, among others, in any order and next to a new stock`() {
        val alone = STOCKS.associate { it.code to PriceWalk(SEED, it).trades() }

        for (stocks in listOf(STOCKS, STOCKS.reversed(), listOf(stock("ZZZZZ")) + STOCKS)) {
            val walks = stocks.associate { it.code to PriceWalk(SEED, it) }
            val together = walks.mapValues { mutableListOf<Price?>() }
            repeat(STEPS) {
                for ((code, walk) in walks) together.getValue(code) += walk.step()
            }

            for ((code, trades) in alone) assertTrue("$code", trades == together[code])
        }
    }

    @Test
    fun `two stocks, or two seeds, do not move in the same way`() {
        // Codes and seeds that are easy to mix up: neighbours, the same letters in another order,
        // and a seed that differs from 0 only in the upper half of the Long.
        val codes = listOf("AAAAA", "AAAAB", "AAABA", "BAAAA", "ZZZZZ")
        val seeds = listOf(-1L, 0L, 1L, 2L, 1L shl 32)
        val moves = codes.flatMap { code ->
            seeds.map { seed -> "$code with $seed" to PriceWalk(seed, stock(code)).moves() }
        }

        for ((index, one) in moves.withIndex()) {
            for (other in moves.drop(index + 1)) {
                assertMovesDiffer("${one.first} and ${other.first}", one.second, other.second)
            }
        }
    }

    @Test
    fun `far from the reference, a price moves back more often than away`() {
        var (backFromAbove, awayAbove, backFromBelow, awayBelow) = List(4) { 0 }
        for (stock in STOCKS.map { it.copy(tradesPer1000Steps = 1_000) }) {
            val reference = stock.startPrice.value
            val limits = DailyLimits(stock.startPrice)
            for (start in listOf(limits.lower, limits.upper)) {
                val walk = PriceWalk(SEED, stock, price = start)
                repeat(STEPS) {
                    val percentAway = (walk.price.value - reference) * 100 / reference
                    val move = walk.move()
                    when {
                        percentAway >= 5 && move < 0 -> backFromAbove++
                        percentAway >= 5 && move > 0 -> awayAbove++
                        percentAway <= -5 && move > 0 -> backFromBelow++
                        percentAway <= -5 && move < 0 -> awayBelow++
                    }
                }
            }
        }

        // Without a lean, both ways are about equally likely.
        assertTrue("above: $backFromAbove, $awayAbove", backFromAbove * 100L > awayAbove * 120L)
        assertTrue("below: $backFromBelow, $awayBelow", backFromBelow * 100L > awayBelow * 120L)
    }

    @Test
    fun `a stock that starts at a daily limit stays inside and comes back to the reference`() {
        for (stock in STOCKS.map { it.copy(tradesPer1000Steps = 1_000) }) {
            val reference = stock.startPrice
            val limits = DailyLimits(reference)

            val fromLower = PriceWalk(SEED, stock, price = limits.lower).prices()
            assertTrue("${stock.code}", fromLower.all { it in limits })
            assertTrue("${stock.code} stays low", fromLower.any { it >= reference })

            val fromUpper = PriceWalk(SEED, stock, price = limits.upper).prices()
            assertTrue("${stock.code}", fromUpper.all { it in limits })
            assertTrue("${stock.code} stays high", fromUpper.any { it <= reference })
        }
    }

    @Test
    fun `next to a band edge, each way has the step of its band`() {
        // The price, then the next ones below and above it, from the table in SPEC.md §4.1.
        val neighbours = listOf(
            Triple(199, 198, 200),
            Triple(200, 199, 202),
            Triple(498, 496, 500),
            Triple(500, 498, 505),
            Triple(1_995, 1_990, 2_000),
            Triple(2_000, 1_995, 2_010),
            Triple(4_990, 4_980, 5_000),
            Triple(5_000, 4_990, 5_025),
        )

        for ((price, below, above) in neighbours) {
            val prices = PriceWalk(SEED, stock(price = price)).prices().map { it.value }
            val next = prices.zipWithNext().filter { it.first == price }.map { it.second }.toSet()
            assertEquals("after $price", setOf(below, price, above), next)
        }
    }

    @Test
    fun `a busy stock trades more often than a quiet one`() {
        for (stock in STOCKS) {
            val expected = stock.tradesPer1000Steps * STEPS / 1_000
            val trades = PriceWalk(SEED, stock).trades().count { it != null }
            assertTrue(
                "${stock.code}: $trades trades instead of about $expected",
                trades in expected * 80 / 100..expected * 120 / 100,
            )
        }

        val busyness = STOCKS.map { it.tradesPer1000Steps }
        assertTrue("$busyness", busyness.max() >= 3 * busyness.min())
    }

    @Test
    fun `a trade that cannot move the price past a limit is still a trade`() {
        // One walk soon leaves the limit, perhaps without a try to go past it. The first steps of
        // 1,000 walks from there hold many such tries.
        val stock = stock(price = 1_000, trades = 1_000)
        for (limit in listOf(Price(850), Price(1_250))) {
            val trades = (1L..1_000L).map { seed -> PriceWalk(seed, stock, price = limit).step() }
            assertEquals("trades from $limit", 1_000, trades.count { it != null })
        }
    }

    @Test
    fun `every stock really moves and does not stick to a limit`() {
        for (stock in STOCKS) {
            val limits = DailyLimits(stock.startPrice)
            val prices = PriceWalk(SEED, stock).prices()
            val atLimit = prices.count { it == limits.lower || it == limits.upper }

            assertTrue("${stock.code}: ${prices.toSet()}", prices.toSet().size >= 10)
            assertTrue("${stock.code}: $atLimit steps at a limit", atLimit < STEPS / 10)
        }
    }

    @Test
    fun `the last price can become the new reference`() {
        val walk = PriceWalk(SEED, stock(price = 1_000), price = Price(1_250))

        walk.resetReference()

        assertEquals(Price(1_250), walk.price)
        // 1,250 × 0.85 = 1,062.5 and 1,250 × 1.25 = 1,562.5.
        assertEquals(Price(1_065), walk.limits.lower)
        assertEquals(Price(1_560), walk.limits.upper)
        val prices = walk.prices().map { it.value }
        assertTrue("${prices.min()} to ${prices.max()}", prices.all { it in 1_065..1_560 })
        // The price now leans towards 1,250, so its average is within 5% of it.
        assertTrue("${prices.average()}", prices.sum() / STEPS in 1_190..1_310)
    }

    @Test
    fun `after a new reference, the moves of the first day do not come again`() {
        val walk = PriceWalk(SEED, stock())
        val firstDay = walk.moves()
        walk.resetReference()

        assertMovesDiffer("the first and the second day", firstDay, walk.moves())
    }

    private class Start(val reference: Price, val price: Price)

    /** Any reference, and a price at its lower limit, at its upper limit or anywhere inside. */
    private fun Arb.Companion.start(): Arb<Start> = arbitrary { source ->
        val reference = Arb.price().bind()
        val limits = DailyLimits(reference)
        val inside = generateSequence(limits.lower) { it.stepUp() }.takeWhile { it in limits }
        val prices = listOf(limits.lower, limits.upper, inside.toList().random(source.random))
        Start(reference, prices.random(source.random))
    }

    private fun stock(code: String = "ABCDE", price: Int = 1_000, trades: Int = 1_000) =
        Stock(StockCode(code), "Any", Sector.Finance, Price(price), trades)

    private fun PriceWalk.trades(): List<Price?> = List(STEPS) { step() }

    private fun PriceWalk.prices(): List<Price> = List(STEPS) {
        step()
        price
    }

    private fun PriceWalk.moves(): List<Int> = List(STEPS) { move() }

    /** Runs one step: 1 when the price rises, -1 when it falls, 0 when it stays. */
    private fun PriceWalk.move(): Int {
        val before = price
        step()
        return price.compareTo(before).sign
    }

    /** Two walks that have nothing to do with each other still move alike in some of the steps. */
    private fun assertMovesDiffer(name: String, one: List<Int>, other: List<Int>) {
        val alike = one.zip(other).count { (a, b) -> a == b }
        assertTrue("$name move alike in $alike of $STEPS steps", alike < STEPS / 2)
    }

    private companion object {
        const val SEED = 1L
        const val STEPS = 10_000

        // A fixed seed gives the same walks in every run, so that a failure can be repeated.
        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1, iterations = 200)
    }
}
