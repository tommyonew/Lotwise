package dev.lotwise.core.exchange

import dev.lotwise.core.exchange.MarketUpdate.BookChanged
import dev.lotwise.core.exchange.MarketUpdate.OrderChanged
import dev.lotwise.core.exchange.MarketUpdate.SessionStarted
import dev.lotwise.core.exchange.MarketUpdate.Stepped
import dev.lotwise.core.exchange.RefusalReason.FilledLotsDiffer
import dev.lotwise.core.exchange.RefusalReason.OutsideLimits
import dev.lotwise.core.exchange.SubmitResult.Accepted
import dev.lotwise.core.exchange.SubmitResult.Refused
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState.Cancelled
import dev.lotwise.core.model.OrderState.Expired
import dev.lotwise.core.model.OrderState.Filled
import dev.lotwise.core.model.OrderState.Open
import dev.lotwise.core.model.OrderState.Partial
import dev.lotwise.core.model.OrderState.Rejected
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The user's orders of SPEC.md §5.3 on the running exchange, in virtual time.
 *
 * As in [PriceWalkTest], no test names a random number. A test that must know what the market does
 * looks at a second exchange with the same seed and without orders.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SimExchangeOrdersTest {
    @Test
    fun `random orders keep all rules for several sessions, and the prices are as without them`() =
        runTest {
            val stocks = listOf(
                // From 60 it is 9 price steps to the lower limit, so a side is often short or empty.
                stock("CHEAP", price = 60),
                stock("BUSYY", price = 1_000),
                stock("QUIET", price = 4_980, trades = 200),
            )
            val counts = sortedMapOf<String, Int>()
            for (seed in 1L..3L) {
                val random = Random(seed)
                val run = start(stocks, seed)
                val withoutOrders = start(stocks, seed)
                val referee = Referee(run, counts, run.books())
                repeat(3 * SESSION) { step ->
                    steps(1)
                    assertEquals(withoutOrders.takeUpdates().prices(), referee.check().prices())
                    // More of them at the end, so that a session does not end without open orders.
                    if (step % SESSION > SESSION - 50 || random.nextInt(8) == 0) {
                        repeat(random.nextInt(1, 4)) { referee.sendSomething(random) }
                    }
                }
            }

            // The rules say nothing about a case that never comes up.
            for (case in CASES.flatMap { listOf("Buy $it", "Sell $it") }) {
                assertTrue("$case: $counts", counts.getOrDefault(case, 0) >= 5)
            }
        }

    @Test
    fun `the last step of a session still fills orders, and only then the others expire`() =
        runTest {
            val ahead = start(BUSY_STOCKS)
            steps(SESSION - 1)
            val booksBefore = ahead.books()
            ahead.takeUpdates()
            steps(1)
            val lastBooks = ahead.takeUpdates().filterIsInstance<Stepped>()
                .associate { it.code to it.step.book }

            val run = start(BUSY_STOCKS)
            steps(SESSION - 1)
            // Each wants all lots of a best price that only the last step brings.
            val requests = run.codes.flatMap { code ->
                val (before, last) = booksBefore.getValue(code) to lastBooks.getValue(code)
                Side.entries.mapNotNull { side ->
                    val level = last.bestFor(side) ?: return@mapNotNull null
                    request("$code $side", code, side, level.price, level.lots.value)
                        .takeUnless { before.canFill(side, limit = level.price) }
                }
            }
            assertEquals(Side.entries.toSet(), requests.map { it.side }.toSet())
            run.takeUpdates()
            val other = run.codes.first { code -> requests.none { it.code == code } }
            val waiting = request("waits", other, Side.Buy, run.limits(other).lower, lots = 1)
            for (request in listOf(waiting) + requests) {
                assertEquals(Accepted, run.exchange.submit(request))
            }
            val orders = run.takeUpdates().map { (it as OrderChanged).order }
            assertTrue("$orders", orders.all { it.fills.isEmpty() })

            steps(1)

            // The start-up session was 1.
            val updates = run.takeUpdates()
            val end = updates.indexOf(SessionStarted(3))
            val changed = updates.take(end).filterIsInstance<OrderChanged>().map { it.order }
            val expected = requests.map { it.clientOrderId to Filled } +
                (waiting.clientOrderId to Expired)
            assertEquals(expected, changed.map { it.clientOrderId to it.state })
            // The levels that the orders have emptied are there again, and the reports say so.
            val newBooks = updates.drop(end + 1).map { it as BookChanged }
                .associate { it.code to it.book }
            for (code in requests.map { it.code }) {
                assertEquals(run.books().getValue(code), newBooks[code])
            }
        }

    @Test
    fun `an order in a new session has the limits of its new reference`() = runTest {
        val run = start(BUSY_STOCKS)
        val oldLimits = run.codes.map { run.limits(it) }

        steps(SESSION)

        val newLimits = run.codes.associateWith { run.limits(it) }
        assertTrue(newLimits.values.zip(oldLimits).count { (new, old) -> new != old } > 8)
        for ((code, limits) in newLimits) {
            val answers = mapOf(
                (Side.Buy to limits.lower) to Accepted,
                (Side.Sell to limits.upper) to Accepted,
                (Side.Sell to limits.upper.stepUp()) to Refused(OutsideLimits),
                (Side.Buy to limits.lower.stepDown()) to Refused(OutsideLimits),
            )
            for ((order, answer) in answers) {
                val (side, price) = order
                val request = request("$code $price", code, side, price, lots = 1)
                assertEquals("$request, $limits", answer, run.exchange.submit(request))
            }
        }
    }

    @Test
    fun `fills of the user change neither the quote nor the candles`() = runTest {
        val run = start(STOCKS)
        steps(50)

        for (code in run.codes) {
            suspend fun market() = run.exchange.withMarket { it.quote(code) to it.candles(code) }
            val before = market()
            val limits = run.limits(code)
            for ((side, limit) in listOf(Side.Buy to limits.upper, Side.Sell to limits.lower)) {
                run.exchange.submit(request("$code $side", code, side, limit, lots = 50_000))
                assertTrue("$code $side", run.order("$code $side")?.fills.orEmpty().size > 1)
            }
            assertEquals(before, market())
        }
    }

    @Test
    fun `an order that is sent during the start-up session waits for the live one`() = runTest {
        val run = Run(this, listOf(BUSY), seed = 1)
        val request = request("A", BUSY.code, Side.Buy, BUSY.startPrice, lots = 5)
        // The start-up session begins before this coroutine and lets it run in between.
        val answer = async { run.exchange.submit(request) }
        val state = async(start = CoroutineStart.UNDISPATCHED) { run.order("A") }
        assertFalse(state.isCompleted)

        runCurrent()

        assertEquals(Accepted, answer.getCompleted())
        val order = checkNotNull(run.order("A"))
        assertFalse("$order", order.state == Expired)
        assertEquals(OrderChanged(order), run.updates.first())
    }

    @Test
    fun `a request that is cancelled while it waits for its turn has changed nothing`() = runTest {
        val run = start(listOf(BUSY))
        val limits = run.limits(BUSY.code)
        run.exchange.submit(request("open", BUSY.code, Side.Buy, limits.lower, lots = 5))
        val open = run.order("open")
        val books = run.books()
        run.takeUpdates()
        val requests = listOf<suspend SimExchange.() -> Unit>(
            { submit(request("new", BUSY.code, Side.Buy, limits.upper, lots = 5)) },
            { amend(ClientOrderId("open"), Lots(0), limits.upper, Lots(9)) },
            { cancel(ClientOrderId("open")) },
        )

        for (send in requests) {
            // Cancelled before its turn, and cancelled when its turn has just come.
            for (isEarly in listOf(true, false)) {
                val job = run.exchange.withMarket {
                    launch(start = CoroutineStart.UNDISPATCHED) { run.exchange.send() }
                        .also { if (isEarly) it.cancel() }
                }
                job.cancel()
                runCurrent()
                assertTrue(job.isCancelled && job.isCompleted)
            }
        }

        assertNull(run.order("new"))
        assertEquals(open, run.order("open"))
        assertEquals(books, run.books())
        assertEquals(emptyList<MarketUpdate>(), run.updates)
    }

    @Test
    fun `nobody gets in before a request is complete and reported`() = runTest {
        val exchange = SimExchange(1, 1, TestClock(this), stocks = listOf(BUSY))
        val id = ClientOrderId("A")
        val seen = mutableListOf<String>()
        backgroundScope.launch {
            exchange.run {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    exchange.orderState(id)
                    seen += "another coroutine"
                }
                seen += "report"
            }
        }
        runCurrent()

        // Too many lots to fill at once, so that the order can be amended and cancelled.
        val low = BUSY.startPrice.stepDown()
        exchange.submit(request("A", BUSY.code, Side.Buy, low, lots = 50_000))
        runCurrent()
        val filled = exchange.orderState(id)?.fills.orEmpty().sumOf { it.lots.value }
        exchange.amend(id, Lots(filled), low, Lots(49_999))
        runCurrent()
        exchange.cancel(id)
        runCurrent()

        assertEquals(List(3) { listOf("report", "another coroutine") }.flatten(), seen)
    }

    @Test
    fun `a fill has the time of its turn and not the time when the request was sent`() = runTest {
        val run = start(listOf(BUSY))
        val (lower, upper) = run.limits(BUSY.code).let { it.lower to it.upper }
        run.exchange.submit(request("amended", BUSY.code, Side.Buy, lower, lots = 1))

        run.exchange.withMarket {
            launch(start = CoroutineStart.UNDISPATCHED) {
                run.exchange.submit(request("new", BUSY.code, Side.Buy, upper, lots = 1))
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                run.exchange.amend(ClientOrderId("amended"), Lots(0), upper, Lots(1))
            }
            run.clock.slept = 1.seconds
        }
        runCurrent()

        // Both have their turn at the same time, and the new order is the first.
        for ((id, at) in listOf("new" to 1.seconds, "amended" to 1_001.milliseconds)) {
            assertEquals(id, listOf(NOW + at), run.order(id)?.fills?.map { it.at })
        }
    }

    @Test
    fun `fills with one reading of the clock have growing times across all stocks`() = runTest {
        val run = start(BUSY_STOCKS)
        val (first, last) = run.codes.first() to run.codes.last()
        // Each of these fills as soon as the price of its stock goes up.
        for ((code, book) in run.books()) {
            val price = checkNotNull(book.bestOffer).price
            run.exchange.submit(request("$code", code, Side.Sell, price, lots = 1))
        }
        run.takeUpdates()

        // The time of the next step has come, but this request gets its turn before it.
        advanceTimeBy(STEP)
        run.exchange.submit(request("before", first, Side.Buy, run.limits(first).upper, lots = 1))
        runCurrent()
        run.exchange.submit(request("after", last, Side.Buy, run.limits(last).upper, lots = 1))

        val updates = run.takeUpdates()
        val filled = updates.filterIsInstance<OrderChanged>().map { it.order }
        val ids = filled.map { it.clientOrderId.value }
        assertTrue("$ids", ids.size > 4 && ids.first() == "before" && ids.last() == "after")
        val time = NOW + STEP
        val expected = ids.indices.map { time + it.milliseconds }
        assertEquals(expected, filled.map { it.fills.single().at })
        // The market itself keeps the time of the clock.
        assertEquals(setOf(time), updates.filterIsInstance<Stepped>().map { it.at }.toSet())
    }

    @Test
    fun `steps and candles have the time of the clock, also when the last fill is ahead of it`() =
        runTest {
            val run = start(listOf(BUSY))
            val upper = run.limits(BUSY.code).upper
            run.exchange.submit(request("A", BUSY.code, Side.Buy, upper, lots = 1))
            assertEquals(Filled, run.order("A")?.state)
            run.takeUpdates()

            // The last of these steps also starts a candle.
            run.clock.slept = (-1).hours
            steps(40)

            val times = run.takeUpdates().filterIsInstance<Stepped>().map { it.at }
            assertEquals(List(40) { NOW - 1.hours + STEP * (it + 1) }, times)
            val candle = run.exchange.withMarket { it.candles(BUSY.code) }.last()
            assertEquals(times.last(), candle.start)
        }

    /**
     * Sends random requests to an exchange, and checks every report against the rules. It knows only
     * the first [books], the daily limits, the answers and the reports. From these it works out what
     * the exchange must say when it is asked.
     */
    private class Referee(
        private val run: Run,
        private val counts: MutableMap<String, Int>,
        books: Map<StockCode, OrderBook>,
    ) {
        private val books = books.toMutableMap()
        private val orders = mutableMapOf<ClientOrderId, RemoteOrder>()
        private val answers = mutableMapOf<ClientOrderId, SubmitResult>()
        private var lastFillAt = Instant.DISTANT_PAST

        /**
         * Checks and returns what was reported since the last call. That was one market step, or a
         * request that has made the order [asked], apart from what filled at once.
         */
        suspend fun check(asked: RemoteOrder? = null): List<MarketUpdate> {
            val updates = run.takeUpdates()
            if (asked != null) assertTrue("$asked", updates.firstOrNull() is OrderChanged)
            val served = mutableSetOf<Pair<StockCode, Side>>()
            for ((index, update) in updates.withIndex()) {
                when (update) {
                    is Stepped -> books[update.code] = update.step.book

                    is BookChanged -> books[update.code] = update.book

                    is SessionStarted -> assertTrue(orders.values.all { it.state.isFinal })

                    is OrderChanged -> {
                        val order = update.order
                        val before = orders.put(order.clientOrderId, order)
                        val fills = newFills(order, before)
                        // Nothing but a request, a fill or the end of the session changes an order.
                        val isAtEnd = updates.drop(index).any { it is SessionStarted }
                        assertEquals(expected(asked ?: before, order, isAtEnd), order)
                        if (fills.isNotEmpty()) {
                            val book = bookAfter(fills, order)
                            assertEquals(
                                BookChanged(order.code, book),
                                updates.getOrNull(index + 1),
                            )
                            if (asked == null) order.count("filled in a step")
                            if (!served.add(order.code to order.side)) {
                                order.count("filled after another order in the same step")
                            }
                        }
                        // Nothing expires that the last step could still fill.
                        if (order.state == Expired) {
                            assertFalse("$order", order.canFill())
                            order.count("expired")
                            if (order.fills.isNotEmpty()) order.count("expired after a fill")
                        }
                        assertEquals(
                            order.lastIn(updates),
                            run.exchange.orderState(order.clientOrderId),
                        )
                    }
                }
            }

            assertEquals(run.books(), books)
            val missed = orders.values.filter { it.state.isAtExchange && it.canFill() }
            assertEquals(emptyList<RemoteOrder>(), missed)
            return updates
        }

        suspend fun sendSomething(random: Random) {
            val open = orders.values.filter { it.state.isAtExchange }.randomOrNull(random)
            when (random.nextInt(10)) {
                in 0..5 -> submitNew(random)
                6 -> orders.values.randomOrNull(random)?.let { sendAgain(it, random) }
                7, 8 -> open?.let { amend(it, random) }
                else -> open?.let { cancel(it) }
            }
        }

        private suspend fun submitNew(random: Random) {
            val code = run.codes.random(random)
            val price = randomPrice(code, random)
            val lots = randomLots(code, random)
            val side = Side.entries.random(random)
            val request = request("${orders.size}", code, side, price, lots)

            val answer = run.exchange.submit(request)

            val isInside = price in run.limits(code)
            assertEquals(if (isInside) Accepted else Refused(OutsideLimits), answer)
            answers[request.clientOrderId] = answer
            val state = if (isInside) Open else Rejected
            val reason = if (isInside) null else OutsideLimits
            val id = request.clientOrderId
            check(RemoteOrder(id, code, side, price, Lots(lots), state, reason, emptyList()))
            val order = orders.getValue(id)
            if (!isInside) order.count("refused")
            if (order.state == Filled) order.count("filled at once")
        }

        private suspend fun sendAgain(order: RemoteOrder, random: Random) {
            val price = randomPrice(order.code, random)
            val request =
                request(order.clientOrderId.value, order.code, order.side, price, lots = 9)

            assertEquals(answers[order.clientOrderId], run.exchange.submit(request))

            assertUnchanged(order)
            order.count("sent twice")
        }

        private suspend fun amend(order: RemoteOrder, random: Random) {
            val price = randomPrice(order.code, random)
            val filled = order.filledLots()
            val lots = (random.nextInt(filled + 1) + randomLots(order.code, random))
                .coerceAtMost(50_000)

            // Now and then the app does not know the last fill yet.
            val known = if (random.nextInt(4) == 0) order.fills.dropLast(1) else order.fills
            val knownLots = known.sumOf { it.lots.value }

            val answer =
                run.exchange.amend(order.clientOrderId, Lots(knownLots), price, Lots(lots))

            if (knownLots != filled) {
                assertEquals(Refused(FilledLotsDiffer), answer)
                assertUnchanged(order)
                order.count("amended without the last fill")
            } else if (lots > filled && price in run.limits(order.code)) {
                assertEquals(Accepted, answer)
                check(order.copy(limitPrice = price, lots = Lots(lots)))
                val amended = orders.getValue(order.clientOrderId)
                order.count("amended")
                if (filled > 0) order.count("amended after a fill")
                if (amended.fills.size > order.fills.size) order.count("amended and filled at once")
            } else {
                assertTrue("$answer", answer is Refused)
                assertUnchanged(order)
                order.count("amend refused")
            }
        }

        private suspend fun cancel(order: RemoteOrder) {
            assertEquals(Accepted, run.exchange.cancel(order.clientOrderId))

            check(order.copy(state = Cancelled))
            order.count("cancelled")
            if (order.fills.isNotEmpty()) order.count("cancelled after a fill")
        }

        private suspend fun assertUnchanged(order: RemoteOrder) {
            assertEquals(emptyList<MarketUpdate>(), run.updates)
            assertEquals(order, run.exchange.orderState(order.clientOrderId))
        }

        /** The fills that [order] has and its state [before] had not. */
        private fun newFills(order: RemoteOrder, before: RemoteOrder?): List<RemoteFill> {
            assertFalse("${order.clientOrderId}", before?.state?.isFinal ?: false)
            val old = before?.fills.orEmpty()
            val new = order.fills.drop(old.size)
            assertEquals(old + new, order.fills)
            assertEquals(List(order.fills.size) { it + 1 }, order.fills.map { it.fillNo })
            return new
        }

        /**
         * The order that [asked] must be now, with the fills that [order] has. The end of a session
         * is the only reason for an order to expire.
         */
        private fun expected(
            asked: RemoteOrder?,
            order: RemoteOrder,
            isAtEnd: Boolean,
        ): RemoteOrder {
            checkNotNull(asked) { "Nobody has sent $order" }
            // Cancelled or refused, so without another fill.
            if (asked.state.isFinal) return asked
            val filled = order.filledLots()
            assertTrue("$order", filled <= asked.lots.value)
            val state = when {
                filled == asked.lots.value -> Filled
                isAtEnd && order.state == Expired -> Expired
                filled > 0 -> Partial
                else -> Open
            }
            return asked.copy(state = state, fills = order.fills)
        }

        /** The book after these [fills] of [order]. Each one must be possible in the book before it. */
        private fun bookAfter(fills: List<RemoteFill>, order: RemoteOrder): OrderBook {
            var book = books.getValue(order.code)
            for (fill in fills) {
                assertEquals(book.bestFor(order.side)?.price, fill.price)
                assertTrue("$fill", order.side.accepts(fill.price, order.limitPrice))
                // The time of the clock, unless the fill before it is too close to that.
                lastFillAt = maxOf(run.clock.now(), lastFillAt + 1.milliseconds)
                assertEquals(lastFillAt, fill.at)
                // Throws for more lots than there are.
                book = book.after(Trade(fill.price, fill.lots))
            }
            if (order.state == Partial) order.count("partly filled")
            if (fills.map { it.price }.distinct().size > 1) order.count("filled across levels")
            return book
        }

        private fun RemoteOrder.lastIn(updates: List<MarketUpdate>): RemoteOrder =
            updates.filterIsInstance<OrderChanged>().map { it.order }
                .last { it.clientOrderId == clientOrderId }

        private fun RemoteOrder.canFill(): Boolean = books.getValue(code).canFill(side, limitPrice)

        private fun RemoteOrder.filledLots(): Int = fills.sumOf { it.lots.value }

        private fun RemoteOrder.count(case: String) {
            counts.merge("$side $case", 1, Int::plus)
        }

        /** Mostly a price of the book, so that an order fills from no, some or all levels. */
        private suspend fun randomPrice(code: StockCode, random: Random): Price {
            val limits = run.limits(code)
            val levels = books.getValue(code).run { bids + offers }.map { it.price }
            return (levels + limits.lower + limits.upper + limits.upper.stepUp()).random(random)
        }

        /**
         * Up to about the lots of two levels, or as many as an order can have. These take so long to
         * fill that some are still open at the end of a session.
         */
        private fun randomLots(code: StockCode, random: Random): Int {
            if (random.nextInt(10) == 0) return 50_000
            val levels = books.getValue(code).run { bids + offers }
            val most = 2 * (levels.maxOfOrNull { it.lots.value } ?: 1)
            return random.nextInt(1, most + 1).coerceAtMost(50_000)
        }
    }

    /** An exchange that runs in virtual time, and what it has reported since [takeUpdates]. */
    private class Run(scope: TestScope, stocks: List<Stock>, seed: Long) {
        val clock = TestClock(scope)
        val exchange = SimExchange(seed, firstSessionId = 1, clock, stocks = stocks)
        val codes = stocks.map { it.code }
        val updates = mutableListOf<MarketUpdate>()

        init {
            scope.backgroundScope.launch { exchange.run { updates += it } }
        }

        fun takeUpdates(): List<MarketUpdate> = updates.toList().also { updates.clear() }

        suspend fun books(): Map<StockCode, OrderBook> =
            exchange.withMarket { market -> codes.associateWith { market.book(it) } }

        suspend fun limits(code: StockCode): DailyLimits =
            exchange.withMarket { DailyLimits(it.quote(code).reference) }

        suspend fun order(id: String): RemoteOrder? = exchange.orderState(ClientOrderId(id))
    }

    /** The virtual time from [NOW] on. While the phone has [slept], only this clock went on. */
    private class TestClock(private val scope: TestScope) : Clock {
        var slept = Duration.ZERO

        override fun now(): Instant = NOW + scope.currentTime.milliseconds + slept
    }

    /** Creates an exchange that has just finished its start-up session. */
    private fun TestScope.start(stocks: List<Stock>, seed: Long = 1): Run =
        Run(this, stocks, seed).also { runCurrent() }

    private fun TestScope.steps(count: Int) {
        advanceTimeBy(250.milliseconds * count)
        runCurrent()
    }

    /** The quotes and the sessions, without the value of the trades. */
    private fun List<MarketUpdate>.prices(): List<Any> = mapNotNull { update ->
        when (update) {
            is Stepped -> update.code to update.quote.copy(value = Rupiah(0))
            is SessionStarted -> update
            is OrderChanged, is BookChanged -> null
        }
    }

    private companion object {
        val NOW = Instant.parse("2026-12-27T10:00:00Z")

        /** The steps of a session: 10 minutes of 4 steps a second. */
        const val SESSION = 2_400

        /** Each of them trades in every step, and every time its price can move. */
        val BUSY_STOCKS = ('A'..'P').map { stock("BUSY$it", price = 1_000) }

        val BUSY = BUSY_STOCKS.first()

        val CASES = listOf(
            "filled at once",
            "filled in a step",
            "filled across levels",
            "filled after another order in the same step",
            "partly filled",
            "amended",
            "amended after a fill",
            "amended and filled at once",
            "amend refused",
            "amended without the last fill",
            "cancelled",
            "cancelled after a fill",
            "expired",
            "expired after a fill",
            "refused",
            "sent twice",
        )

        fun stock(code: String, price: Int, trades: Int = 1_000) =
            Stock(StockCode(code), "Any", Sector.Finance, Price(price), trades)

        fun request(id: String, code: StockCode, side: Side, price: Price, lots: Int) =
            OrderRequest(ClientOrderId(id), code, side, price, Lots(lots))

        /** The level that an order of this [side] takes lots from. */
        fun OrderBook.bestFor(side: Side): BookLevel? = if (side == Side.Buy) bestOffer else bestBid

        /** Whether the best price is inside the [limit] of an order of this [side]. */
        fun OrderBook.canFill(side: Side, limit: Price): Boolean =
            bestFor(side)?.let { side.accepts(it.price, limit) } ?: false

        fun Side.accepts(price: Price, limit: Price): Boolean =
            if (this == Side.Buy) price <= limit else price >= limit
    }
}
