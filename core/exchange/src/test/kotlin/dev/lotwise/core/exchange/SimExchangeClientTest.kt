package dev.lotwise.core.exchange

import dev.lotwise.core.exchange.LinkState.Connected
import dev.lotwise.core.exchange.LinkState.Down
import dev.lotwise.core.exchange.MarketEvent.BookChanged
import dev.lotwise.core.exchange.MarketEvent.OrderChanged
import dev.lotwise.core.exchange.MarketEvent.QuoteChanged
import dev.lotwise.core.exchange.MarketEvent.SessionStarted
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.MarketEvent.Traded
import dev.lotwise.core.exchange.RefusalReason.OutsideLimits
import dev.lotwise.core.exchange.SubmitResult.Accepted
import dev.lotwise.core.exchange.SubmitResult.Refused
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart.UNDISPATCHED
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The link to the exchange, its events and its faults (SPEC.md §5.1 and §5.5), in virtual time.
 *
 * As in [PriceWalkTest], no test names a random number. What the client must say is what a [Twin]
 * says: the same market without a link, which gets the same steps and the same requests.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SimExchangeClientTest {
    @Test
    fun `events start with a snapshot that also has the trades of the start-up session`() =
        runTest {
            val run = connected(listOf(BUSY, CHEAP, QUIET))

            for (codes in listOf(run.codes, setOf(QUIET.code), emptySet())) {
                val snapshot = run.read(codes).events.single() as Snapshot
                // The start-up session was 1.
                assertEquals(2, snapshot.sessionId)
                assertEquals(run.twin.stocks(codes), snapshot.stocks)
            }
            val trades = run.twin.stocks(run.codes).mapValues { it.value.trades.size }
            assertEquals(100, trades[BUSY.code])
            assertTrue("$trades", trades.getValue(QUIET.code) in 1..99)
        }

    @Test
    fun `who applies the events to the snapshot knows the exchange at every step`() = runTest {
        // The first session ends while the link is down, and the second one while it is up.
        val drops = mapOf(
            1_000 to 5.seconds,
            SESSION - 40 to 15.seconds,
            SESSION + 700 to Duration.ZERO,
        )
        for (seed in 1L..2L) {
            val random = Random(seed)
            val run = Run(this, listOf(BUSY, CHEAP, QUIET), seed).also { runCurrent() }
            val replicas = List(3) { Replica() }
            var readers = emptyList<Reader>()
            var downUntil = NOW
            var sessionStarts = 0

            for (step in 1..2 * SESSION + 100) {
                drops[step]?.let {
                    run.faults.dropLink(it)
                    downUntil = run.clock.now() + it
                }
                run.steps(1)
                val isNew = run.client.link.value == Down
                if (isNew) {
                    for (reader in readers) assertTrue("${reader.end}", reader.end is LinkDown)
                    val failure = failureOf { run.client.connect() }
                    assertEquals(run.clock.now() < downUntil, failure is LinkDown)
                    if (failure != null) continue
                    run.twin.takeOrders()
                    readers = listOf(run.codes, setOf(CHEAP.code), emptySet()).map { run.read(it) }
                    run.assertSameOrdersAndCandles()
                } else if (random.nextInt(10) == 0) {
                    run.sendSomething(random)
                }
                runCurrent()

                val orders = run.twin.takeOrders()
                val all = readers.first().take()
                for ((reader, replica) in readers zip replicas) {
                    val events = if (reader == readers.first()) all else reader.take()
                    events.forEach(replica::apply)
                    assertEquals(isNew, events.firstOrNull() is Snapshot)
                    assertEquals(orders, events.filterIsInstance<OrderChanged>().map { it.order })
                    assertEquals(run.twin.stocks(reader.codes), replica.stocks)
                    assertEquals(run.twin.market.sessionId, replica.sessionId)
                    // The same events with the same numbers, but only those of its own stocks.
                    val own = all.filter { it.code == null || it.code in reader.codes }
                    if (!isNew) assertEquals(own, events)
                }
                sessionStarts += all.count { it is SessionStarted }
            }

            run.assertSameOrdersAndCandles()
            assertEquals(4, run.twin.market.sessionId)
            assertEquals(1, sessionStarts)
        }
    }

    @Test
    fun `a flow that starts while others wait for their turn has no gap`() = runTest {
        val run = connected(listOf(BUSY))
        val replica = Replica()
        val order = request("A", Side.Buy, run.limits().upper, lots = 50_000)
        lateinit var reader: Reader

        run.insideNextTurn {
            reader = run.read(run.codes)
            launch(start = UNDISPATCHED) { run.client.submit(order) }
        }
        run.steps(1)

        run.twin.submit(order)
        reader.events.forEach(replica::apply)
        assertEquals(run.twin.stocks(run.codes), replica.stocks)
        assertEquals(run.twin.takeOrders().last(), replica.orders[order.clientOrderId])
    }

    @Test
    fun `while the link is down every call throws LinkDown and the exchange receives nothing`() =
        runTest {
            val run = start(listOf(BUSY))
            // It is down until somebody connects.
            run.steps(10)
            assertEquals(Down, run.client.link.value)
            for (call in run.calls()) assertTrue(failureOf(call) is LinkDown)

            run.client.connect()
            assertEquals(Connected, run.client.link.value)
            assertNull(run.client.orderState(ClientOrderId("new")))
            run.submit(request("open", Side.Buy, run.limits().lower, lots = 5))

            run.faults.dropLink(1.seconds)
            for (call in run.calls()) assertTrue(failureOf(call) is LinkDown)
            // It does not come back by itself.
            run.steps(20)
            assertEquals(Down, run.client.link.value)
            for (call in run.calls()) assertTrue(failureOf(call) is LinkDown)

            run.client.connect()
            assertNull(run.client.orderState(ClientOrderId("new")))
            assertEquals(run.twin.order("open"), run.client.orderState(ClientOrderId("open")))
        }

    @Test
    fun `nobody can connect before the longest drop is over`() = runTest {
        val run = start(listOf(BUSY))
        // The first one starts before anybody has connected.
        for (drops in listOf(listOf(10.seconds, 2.seconds), listOf(2.seconds, 10.seconds))) {
            drops.forEach(run.faults::dropLink)
            advanceTimeBy(9_999.milliseconds)
            assertTrue(failureOf { run.client.connect() } is LinkDown)
            assertEquals(Down, run.client.link.value)

            advanceTimeBy(1.milliseconds)
            run.client.connect()
            assertEquals(Connected, run.client.link.value)

            // A second time changes nothing, not even for a flow that runs, or when somebody has
            // put the clock back in the meantime.
            val reader = run.read(run.codes)
            run.clock.offset -= 5.seconds
            run.client.connect()
            run.clock.offset += 5.seconds
            runCurrent()
            assertNull(reader.end)
            assertEquals(Connected, run.client.link.value)
        }
    }

    @Test
    fun `a flow brings everything from before the drop and then ends, also to a slow reader`() =
        runTest {
            val run = connected(listOf(BUSY, CHEAP))
            val gate = CompletableDeferred<Unit>()
            val quick = run.read(run.codes)
            val slow = run.read(run.codes) { gate.await() }
            val waiting = run.read(emptySet())
            run.submit(request("A", Side.Buy, run.limits().lower, lots = 5))
            run.steps(SESSION)
            val replica = Replica()
            quick.events.forEach(replica::apply)
            assertEquals(run.twin.stocks(run.codes), replica.stocks)

            run.faults.dropLink(Duration.ZERO)
            run.steps(10)

            assertTrue("${quick.end}", quick.end is LinkDown)
            assertTrue("${waiting.end}", waiting.end is LinkDown)
            assertEquals(1, slow.events.size)
            gate.complete(Unit)
            runCurrent()
            assertTrue("${slow.end}", slow.end is LinkDown)
            assertEquals(quick.events.drop(1), slow.events.drop(1))
        }

    @Test
    fun `a lost reply breaks the link, but the exchange has the order`() = runTest {
        val run = connected(listOf(BUSY))
        val limits = run.limits()
        run.submit(request("open", Side.Buy, limits.lower, lots = 5))
        run.faults.loseNextReply()

        // Only an accepted new order uses the fault up.
        val refused = request("refused", Side.Buy, limits.upper.stepUp(), lots = 5)
        assertEquals(Refused(OutsideLimits), run.submit(refused))
        assertEquals(Accepted, run.amend("open", limits.lower, lots = 6))
        assertEquals(Accepted, run.client.cancel(ClientOrderId("open")))
        val reader = run.read(run.codes)

        val lost = request("lost", Side.Buy, limits.upper, lots = 5)
        assertTrue(failureOf { run.client.submit(lost) } is LinkDown)

        runCurrent()
        assertEquals(Down, run.client.link.value)
        // The link broke before the exchange could tell anybody.
        assertTrue("${reader.end}", reader.end is LinkDown)
        assertTrue("${reader.events}", reader.events.single() is Snapshot)

        run.client.connect()
        run.twin.submit(lost)
        val order = checkNotNull(run.client.orderState(lost.clientOrderId))
        assertEquals(run.twin.order("lost"), order)
        assertTrue("$order", order.fills.isNotEmpty())
        val snapshot = run.read(run.codes).events.single() as Snapshot
        assertEquals(run.twin.stocks(run.codes), snapshot.stocks)

        // Sent again, it gets its first answer, because the fault is used up.
        assertEquals(Accepted, run.client.submit(lost))
        assertEquals(Accepted, run.submit(request("next", Side.Buy, limits.lower, lots = 5)))
    }

    @Test
    fun `a drop during a request loses the request or the reply, and nothing in between`() =
        runTest {
            val run = connected(listOf(BUSY))
            val limits = run.limits()
            run.submit(request("open", Side.Buy, limits.lower, lots = 5))
            lateinit var early: List<Deferred<Throwable?>>

            // All wait for their turn on a link that breaks, and there is a new one when it comes.
            run.insideNextTurn {
                early = run.calls().map { async(start = UNDISPATCHED) { failureOf(it) } }
                run.faults.dropLink(Duration.ZERO)
                launch(start = UNDISPATCHED) { run.client.connect() }
            }
            run.steps(1)
            for (failure in early.awaitAll()) assertTrue("$failure", failure is LinkDown)
            assertEquals(Connected, run.client.link.value)
            assertNull(run.client.orderState(ClientOrderId("new")))
            assertEquals(run.twin.order("open"), run.client.orderState(ClientOrderId("open")))

            // The link breaks while the exchange is telling others about the order.
            run.insideNextTurn { run.faults.dropLink(Duration.ZERO) }
            val late = request("late", Side.Buy, limits.upper, lots = 5)
            assertTrue(failureOf { run.client.submit(late) } is LinkDown)
            run.client.connect()
            run.twin.submit(late)
            assertEquals(run.twin.order("late"), run.client.orderState(late.clientOrderId))
            val snapshot = run.read(run.codes).events.single() as Snapshot
            assertEquals(run.twin.stocks(run.codes), snapshot.stocks)
        }

    @Test
    fun `an amend that changes nothing is accepted, and there is no event`() = runTest {
        val run = connected(listOf(BUSY))
        val price = run.limits().lower
        run.client.submit(request("A", Side.Buy, price, lots = 5))
        val reader = run.read(run.codes)

        assertEquals(Accepted, run.amend("A", price, lots = 5))
        assertEquals(Accepted, run.amend("A", price, lots = 6))
        runCurrent()

        val changes = reader.events.drop(1).map { (it as OrderChanged).order.lots }
        assertEquals(listOf(Lots(6)), changes)
    }

    @Test
    fun `a cancelled call ends as cancelled, also when the link is down`() = runTest {
        val run = connected(listOf(BUSY))
        val order = request("A", Side.Buy, run.limits().lower, lots = 5)
        val failures = mutableListOf<Throwable?>()
        lateinit var job: Job

        // While the exchange works on its order.
        run.insideNextTurn {
            job.cancel()
            run.faults.dropLink(Duration.ZERO)
        }
        job = launch { failures += failureOf { run.client.submit(order) } }
        runCurrent()
        // While it reads an event, and no other event waits.
        run.client.connect()
        launch {
            failures += failureOf {
                run.client.events(emptySet()).drop(1).collect {
                    run.faults.dropLink(1.seconds)
                    currentCoroutineContext().cancel()
                }
            }
        }
        runCurrent()
        run.client.cancel(order.clientOrderId)
        runCurrent()
        assertEquals(2, failures.size)
        // Before it calls, with the link down and then up.
        val calls = run.calls() + { run.client.connect() }
        repeat(2) {
            launch {
                currentCoroutineContext().cancel()
                for (call in calls) failures += failureOf(call)
            }
            advanceTimeBy(1.seconds)
            run.client.connect()
        }

        assertEquals(2 + 2 * calls.size, failures.size)
        for (failure in failures) assertTrue("$failure", failure is CancellationException)
        assertNull(run.client.orderState(ClientOrderId("new")))
    }

    @Test
    fun `connect waits for the start-up session, and a drop or a cancel leaves nothing behind`() =
        runTest {
            val run = Run(this, listOf(BUSY), seed = 1)
            val dropped = async(start = UNDISPATCHED) { failureOf { run.client.connect() } }
            // Each yield lets the exchange run one step of the start-up session.
            repeat(10) { yield() }
            assertFalse(dropped.isCompleted)
            assertEquals(Down, run.client.link.value)
            for (call in run.calls()) assertTrue(failureOf(call) is LinkDown)
            run.faults.dropLink(Duration.ZERO)
            repeat(10) { yield() }
            assertTrue(dropped.isCompleted && dropped.await() is LinkDown)

            val cancelled = launch(start = UNDISPATCHED) { run.client.connect() }
            repeat(10) { yield() }
            cancelled.cancel()
            runCurrent()
            assertEquals(Down, run.client.link.value)

            val other = Run(this, listOf(BUSY), seed = 1)
            val connecting = launch(start = UNDISPATCHED) { other.client.connect() }
            repeat(10) { yield() }
            assertFalse(connecting.isCompleted)
            runCurrent()
            assertEquals(Connected, other.client.link.value)
            assertEquals(Accepted, other.submit(request("A", Side.Buy, other.limits().lower, 5)))
        }

    @Test
    fun `a client without faults has all stocks at their saved prices, and no others`() = runTest {
        val code = STOCKS.first().code
        val unknown = StockCode("OTHER")
        val client = SimExchangeClient(1, 7, TestClock(this), mapOf(code to Price(5_000)))
        backgroundScope.launch { client.run() }
        runCurrent()
        client.connect()

        val codes = STOCKS.map { it.code }.toSet()
        // Whoever asks may use the set for something else before the flow starts.
        val asked = codes.toMutableSet()
        val events = client.events(asked).also { asked.clear() }
        val snapshot = events.first() as Snapshot
        assertEquals(8, snapshot.sessionId)
        assertEquals(codes, snapshot.stocks.keys)
        val candles = client.candles(code)
        assertEquals(61, candles.size)
        // In 10 seconds it cannot get far.
        assertTrue("$candles", candles.first().open in Price(4_800)..Price(5_200))

        assertThrows(IllegalArgumentException::class.java) { client.events(setOf(code, unknown)) }
        assertTrue(failureOf { client.candles(unknown) } is IllegalArgumentException)
    }

    @Test
    fun `calls, flows and faults from several threads at once fit together`() = runTest {
        val run = start(listOf(BUSY, CHEAP))
        val seen = ConcurrentHashMap<Long, MarketEvent>()
        val failures = ConcurrentHashMap<ClientOrderId, List<Throwable>>()

        // The exchange itself runs on the thread of the test, as fast as it can.
        withContext(Dispatchers.Default) {
            val readers = List(3) {
                launch {
                    val replica = Replica()
                    while (true) {
                        val failure = failureOf {
                            run.client.connect()
                            run.client.events(run.codes).collect { event ->
                                replica.apply(event)
                                assertEquals(seen.putIfAbsent(event.seq, event) ?: event, event)
                            }
                        }
                        if (failure !is LinkDown) throw checkNotNull(failure)
                    }
                }
            }
            val senders = List(4) { sender ->
                launch {
                    repeat(200) { count ->
                        val side = Side.entries[count % 2]
                        val request = request("$sender-$count", side, BUSY.startPrice, lots = 5)
                        val failure = failureOf {
                            run.client.connect()
                            run.client.submit(request)
                        }
                        failures[request.clientOrderId] = listOfNotNull(failure)
                        if (count % 20 == sender) run.faults.dropLink(Duration.ZERO)
                        if (count % 20 == 10 + sender) run.faults.loseNextReply()
                    }
                }
            }
            senders.joinAll()
            readers.forEach { it.cancelAndJoin() }
        }

        assertEquals(800, failures.size)
        assertTrue(failures.values.flatten().any())
        assertTrue(failures.values.flatten().all { it is LinkDown })
        run.client.connect()
        for ((id, failure) in failures) {
            if (failure.isEmpty()) assertNotNull("$id", run.client.orderState(id))
        }
    }

    @Test
    fun `the link stays down until the drop is over, even when others connect all the time`() =
        runTest {
            val run = start(listOf(BUSY))

            withContext(Dispatchers.Default) {
                val others = List(2) {
                    launch { while (isActive) failureOf { run.client.connect() } }
                }
                repeat(5_000) {
                    run.client.connect()
                    // Longer than the virtual time that passes meanwhile on the thread of the test.
                    run.faults.dropLink(30.days)
                    repeat(3) { assertEquals(Down, run.client.link.value) }
                    run.clock.offset += 30.days
                }
                others.forEach { it.cancelAndJoin() }
            }
        }

    /** What an app knows that applies all events of one flow after the other. */
    private class Replica {
        private var seq = 0L
        var sessionId = 0L
            private set
        var stocks = emptyMap<StockCode, StockSnapshot>()
            private set
        val orders = mutableMapOf<ClientOrderId, RemoteOrder>()

        /** The stock whose book an order has just changed. */
        private var filled: StockCode? = null

        /** The stocks that can start again with a quote without a trade. */
        private val restarted = mutableSetOf<StockCode>()

        /** Fails for an event that is old, changes nothing or does not follow from the last one. */
        fun apply(event: MarketEvent) {
            // Not assertTrue(): it would build its text for every event, which takes seconds.
            check(event.seq > seq) { "$event after $seq" }
            seq = event.seq
            // A drop can come between two events that belong together.
            if (event is Snapshot) {
                restarted.clear()
            } else {
                filled?.let { assertEquals(it, (event as? BookChanged)?.code) }
            }
            filled = null
            when (event) {
                is Snapshot -> {
                    sessionId = event.sessionId
                    stocks = event.stocks
                }

                is Traded -> change(event.code) {
                    it.copy(trades = (it.trades + event.trade).takeLast(100))
                }

                is QuoteChanged -> change(event.code) { (quote, book, trades) ->
                    val expected =
                        if (restarted.remove(event.code)) {
                            Quote(reference = quote.price)
                        } else {
                            quote.after(trades.last().trade)
                        }
                    assertEquals(expected, event.quote)
                    StockSnapshot(event.quote, book, trades)
                }

                is BookChanged -> change(event.code) { it.copy(book = event.book) }

                is OrderChanged -> {
                    val order = event.order
                    val before = orders.put(order.clientOrderId, order)
                    assertNotEquals(before, order)
                    val hasFilled = order.fills.size > before?.fills.orEmpty().size
                    if (hasFilled && order.code in stocks) filled = order.code
                }

                is SessionStarted -> {
                    assertEquals(sessionId + 1, event.sessionId)
                    // The others have the same quote as before.
                    restarted += stocks.filterValues { it.quote.value > Rupiah(0) }.keys
                    sessionId = event.sessionId
                }
            }
        }

        private fun change(code: StockCode, change: (StockSnapshot) -> StockSnapshot) {
            // Throws for a stock that the flow did not ask for.
            val before = stocks.getValue(code)
            val after = change(before)
            assertNotEquals(before, after)
            stocks = stocks + (code to after)
        }
    }

    /** What one flow has brought so far, and how it ended. */
    private class Reader(
        scope: TestScope,
        val codes: Set<StockCode>,
        flow: Flow<MarketEvent>,
        afterEach: suspend () -> Unit,
    ) {
        val events = mutableListOf<MarketEvent>()
        var end: Throwable? = null
            private set

        init {
            scope.backgroundScope.launch(start = UNDISPATCHED) {
                end = failureOf {
                    flow.collect {
                        events += it
                        afterEach()
                    }
                }
            }
        }

        fun take(): List<MarketEvent> = events.toList().also { events.clear() }
    }

    /** The market that the client must show, moved by the test itself. */
    private class Twin(seed: Long, stocks: List<Stock>, private val clock: Clock) {
        private val start = clock.now() - 10.minutes
        val market = Market(seed, 1, emptyMap(), stocks, start)
        private val trades = stocks.associate { it.code to mutableListOf<TimedTrade>() }
        private val orders = mutableListOf<RemoteOrder>()

        init {
            for (step in 1..SESSION) step(start + 250.milliseconds * step)
        }

        fun step(now: Instant = clock.now()) {
            for (update in market.step(now)) {
                report(update)
                val stepped = update as? MarketUpdate.Stepped ?: continue
                stepped.step.trade?.let { trades.getValue(stepped.code) += TimedTrade(it, now) }
            }
        }

        fun submit(request: OrderRequest): SubmitResult =
            market.orders.submit(request, clock.now(), ::report)

        fun report(update: MarketUpdate) {
            if (update is MarketUpdate.OrderChanged) orders += update.order
        }

        fun stocks(codes: Set<StockCode>): Map<StockCode, StockSnapshot> = codes.associateWith {
            StockSnapshot(market.quote(it), market.book(it), trades.getValue(it).takeLast(100))
        }

        fun order(id: String): RemoteOrder? = market.orders.find(ClientOrderId(id))

        /** The order changes since the last call. */
        fun takeOrders(): List<RemoteOrder> = orders.toList().also { orders.clear() }
    }

    /** A client whose exchange runs in virtual time, and its [twin]. */
    private class Run(private val scope: TestScope, stocks: List<Stock>, seed: Long) {
        val clock = TestClock(scope)
        val faults = FaultControl(clock)
        val client = SimExchangeClient(seed, 1, clock, faults = faults, stocks = stocks)
        val codes = stocks.map { it.code }.toSet()
        val twin = Twin(seed, stocks, clock)
        private val ids = mutableListOf<ClientOrderId>()

        init {
            scope.backgroundScope.launch { client.run() }
        }

        fun steps(count: Int) = repeat(count) {
            scope.advanceTimeBy(250.milliseconds)
            scope.runCurrent()
            twin.step()
        }

        fun read(codes: Set<StockCode>, afterEach: suspend () -> Unit = {}): Reader =
            Reader(scope, codes, client.events(codes), afterEach)

        fun limits(code: StockCode = BUSY.code) = DailyLimits(twin.market.quote(code).reference)

        /** One call of each function that needs the link. */
        fun calls(): List<suspend () -> Any?> = listOf(
            { client.submit(request("new", Side.Buy, BUSY.startPrice, lots = 5)) },
            { client.amend(ClientOrderId("open"), Lots(0), BUSY.startPrice, Lots(9)) },
            { client.cancel(ClientOrderId("open")) },
            { client.orderState(ClientOrderId("open")) },
            { client.candles(BUSY.code) },
            { client.events(codes).collect() },
        )

        /**
         * Runs [block] while the exchange tells its next change, which can be a step or a request.
         * So everybody else has to wait for their turn.
         */
        fun insideNextTurn(block: () -> Unit) {
            scope.backgroundScope.launch(Dispatchers.Unconfined) {
                client.events(codes).drop(1).first()
                block()
            }
        }

        suspend fun submit(request: OrderRequest): SubmitResult {
            ids += request.clientOrderId
            return client.submit(request).also { assertEquals(twin.submit(request), it) }
        }

        /** Amends an order of which nothing is filled. */
        suspend fun amend(id: String, price: Price, lots: Int): SubmitResult =
            client.amend(ClientOrderId(id), knownFilledLots = Lots(0), price, Lots(lots))

        suspend fun sendSomething(random: Random) {
            val code = codes.random(random)
            val (bids, offers) = twin.market.book(code).run { bids to offers }
            val price = ((bids + offers).map { it.price } + limits(code).upper.stepUp())
                .random(random)
            val lots = random.nextInt(1, 5_000)
            val id = ids.randomOrNull(random)
            val orders = twin.market.orders
            when {
                id == null || random.nextInt(4) > 0 -> {
                    val side = Side.entries.random(random)
                    submit(
                        OrderRequest(ClientOrderId("${ids.size}"), code, side, price, Lots(lots)),
                    )
                }

                random.nextBoolean() -> {
                    // The twin has the same fills, so it knows what the app has to say.
                    val filled = Lots(orders.find(id)?.fills.orEmpty().sumOf { it.lots.value })
                    assertEquals(
                        orders.amend(id, filled, price, Lots(lots), clock.now(), twin::report),
                        client.amend(id, filled, price, Lots(lots)),
                    )
                }

                else -> assertEquals(orders.cancel(id, twin::report), client.cancel(id))
            }
        }

        suspend fun assertSameOrdersAndCandles() {
            for (id in ids) assertEquals(twin.market.orders.find(id), client.orderState(id))
            for (code in codes) assertEquals(twin.market.candles(code), client.candles(code))
        }
    }

    /** Creates a client whose exchange has just finished its start-up session. */
    private fun TestScope.start(stocks: List<Stock>): Run =
        Run(this, stocks, seed = 1).also { runCurrent() }

    private suspend fun TestScope.connected(stocks: List<Stock>): Run =
        start(stocks).also { it.client.connect() }

    /** The virtual time from [NOW] on, and an [offset] that a test can change. */
    private class TestClock(private val scope: TestScope) : Clock {
        @Volatile
        var offset = Duration.ZERO

        override fun now(): Instant = NOW + scope.currentTime.milliseconds + offset
    }

    private companion object {
        val NOW = Instant.parse("2026-12-27T10:00:00Z")

        /** The steps of a session: 10 minutes of 4 steps a second. */
        const val SESSION = 2_400

        /** Trades in every step. */
        val BUSY = stock("BUSYY", price = 1_000, trades = 1_000)

        /** From 60 it is 9 price steps to the lower limit, so a side is often short or empty. */
        val CHEAP = stock("CHEAP", price = 60, trades = 500)

        /** Trades about 24 times in a session. */
        val QUIET = stock("QUIET", price = 4_980, trades = 10)

        fun stock(code: String, price: Int, trades: Int) =
            Stock(StockCode(code), "Any", Sector.Finance, Price(price), trades)

        fun request(id: String, side: Side, price: Price, lots: Int) =
            OrderRequest(ClientOrderId(id), BUSY.code, side, price, Lots(lots))

        val MarketEvent.code: StockCode?
            get() = when (this) {
                is QuoteChanged -> code
                is BookChanged -> code
                is Traded -> code
                is Snapshot, is OrderChanged, is SessionStarted -> null
            }

        /** What [block] throws, or null when it ends. */
        suspend fun failureOf(block: suspend () -> Any?): Throwable? =
            runCatching { block() }.exceptionOrNull()
    }
}
