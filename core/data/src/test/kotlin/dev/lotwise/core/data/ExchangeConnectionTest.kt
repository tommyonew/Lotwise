package dev.lotwise.core.data

import dev.lotwise.core.data.ConnectionUpdate.Down
import dev.lotwise.core.data.ConnectionUpdate.Event
import dev.lotwise.core.exchange.BookLevel
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.LinkState
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.MarketEvent.BookChanged
import dev.lotwise.core.exchange.MarketEvent.OrderChanged
import dev.lotwise.core.exchange.MarketEvent.QuoteChanged
import dev.lotwise.core.exchange.MarketEvent.SessionStarted
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.MarketEvent.Traded
import dev.lotwise.core.exchange.OrderBook
import dev.lotwise.core.exchange.Quote
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.STOCKS
import dev.lotwise.core.exchange.SimExchangeClient
import dev.lotwise.core.exchange.StockSnapshot
import dev.lotwise.core.exchange.TimedTrade
import dev.lotwise.core.exchange.Trade
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared connection to the exchange (SPEC.md §6), in virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExchangeConnectionTest {
    @Test
    fun `the waits grow up to 30 seconds, and each is up to 20 percent shorter or longer`() =
        runTest {
            val waits = List(7) { mutableListOf<Duration>() }
            for (seed in 1L..200L) {
                val run = Run(this, seed)
                run.client.onConnect = { throw LinkDown() }
                val start = run.clock.now()
                val collector = run.collect()
                // The 7 waits take 91 seconds, so with 20 percent more less than 110.
                advanceTimeBy(110.seconds)
                collector.job.cancel()

                val tries = run.client.tries
                assertEquals(start, tries.first())
                for (i in 0..6) waits[i] += tries[i + 1] - tries[i]
            }
            for ((seconds, actual) in listOf(1, 2, 4, 8, 16, 30, 30) zip waits) {
                assertTrue("$actual", actual.all { it in around(seconds) })
                assertTrue("${actual.min()}", actual.min() < (seconds * 820).milliseconds)
                assertTrue("${actual.max()}", actual.max() > (seconds * 1_180).milliseconds)
            }
        }

    @Test
    fun `the waits start again at 1 second after a snapshot, but not after a mere connect`() =
        runTest {
            val run = Run(this)
            val collector = run.collect()

            for (seconds in listOf(1, 2, 4)) assertTrue(run.waitAfterDrop() in around(seconds))
            run.send(snapshot(1))
            for (seconds in listOf(1, 2)) assertTrue(run.waitAfterDrop() in around(seconds))
            run.send(snapshot(2))
            assertTrue(run.waitAfterDrop() in around(1))
            // Only the first drop, and then each one that comes after a snapshot.
            assertEquals(3, collector.updates.count { it is Down })
        }

    @Test
    fun `two collectors share one connection, which has the events of all stocks`() = runTest {
        val run = Run(this)
        val collectors = List(2) { run.collect() }
        run.send(snapshot(1), SessionStarted(2, 8))

        val expected = listOf(Event(snapshot(1)), Event(SessionStarted(2, 8)))
        for (collector in collectors) assertEquals(expected, collector.updates)
        assertEquals(1, run.client.tries.size)
        assertEquals(CODES, run.client.askedCodes)
    }

    @Test
    fun `the connection closes 5 seconds after the last collector and forgets everything`() =
        runTest {
            val run = Run(this)
            val (first, second) = List(2) { run.collect() }
            run.send(snapshot(9))
            first.job.cancel()
            advanceTimeBy(1.minutes)
            second.job.cancel()
            advanceTimeBy(4_999.milliseconds)
            val last = run.collect()
            advanceTimeBy(1.minutes)
            assertEquals(listOf(Event(snapshot(9))), last.updates)
            last.job.cancel()
            advanceTimeBy(5.seconds)
            assertEquals(1, run.client.open.size)
            runCurrent()
            assertEquals(0, run.client.open.size)
            advanceTimeBy(1.hours)
            assertEquals(1, run.client.tries.size)

            val next = run.collect()
            assertEquals(run.clock.now(), run.client.tries.last())
            assertEquals(emptyList<ConnectionUpdate>(), next.updates)
        }

    @Test
    fun `the close also ends a wait, and the next collector does not wait`() = runTest {
        val run = Run(this)
        run.client.onConnect = { throw LinkDown() }
        val collector = run.collect()
        // After 31 seconds of waits, give or take 6.2, comes one of at least 24 seconds.
        advanceTimeBy(40.seconds)
        collector.job.cancel()
        assertEquals(6, run.client.tries.size)
        advanceTimeBy(1.hours)
        assertEquals(6, run.client.tries.size)

        val next = run.collect()
        assertEquals(run.clock.now(), run.client.tries.last())
        assertEquals(listOf(Down(run.clock.now())), next.updates)
    }

    @Test
    fun `the close also ends a connect that hangs`() = runTest {
        val run = Run(this)
        val connect = Job()
        run.client.onConnect = {
            currentCoroutineContext().job.invokeOnCompletion { connect.complete() }
            awaitCancellation()
        }
        val collector = run.collect()
        advanceTimeBy(1.minutes)
        assertTrue(connect.isActive)
        collector.job.cancel()
        advanceTimeBy(1.hours)

        assertTrue(connect.isCompleted)
        assertEquals(1, run.client.tries.size)
    }

    @Test
    fun `a late collector starts with the state of now and then gets each event once`() = runTest {
        val id = ClientOrderId("any")
        val order =
            RemoteOrder(id, CODE, Side.Buy, Price(50), Lots(1), OrderState.Open, null, emptyList())
        val start = snapshot(1)
        val (stock, other) = listOf(CODE, OTHER_CODE).map(start.stocks::getValue)
        val withQuote = stock.copy(quote = quote(1_010))
        val withTrade = withQuote.copy(trades = (2..101).map(::trade))
        val withBook = other.copy(book = book(1_005))
        fun stocks(stock: StockSnapshot, other: StockSnapshot) =
            mapOf(CODE to stock, OTHER_CODE to other)
        // Each event with the state after it. The first one has the trades from 1 to 100.
        val history = listOf(
            start to start,
            SessionStarted(2, 8) to Snapshot(2, 8, start.stocks),
            QuoteChanged(4, CODE, quote(1_010)) to Snapshot(4, 8, stocks(withQuote, other)),
            Traded(5, CODE, trade(101)) to Snapshot(5, 8, stocks(withTrade, other)),
            BookChanged(6, OTHER_CODE, book(1_005)) to Snapshot(6, 8, stocks(withTrade, withBook)),
            OrderChanged(9, order) to Snapshot(9, 8, stocks(withTrade, withBook)),
        )
        val run = Run(this)
        val early = run.collect()
        val late = history.map { (event) ->
            run.send(event)
            run.collect()
        }

        val events = history.map { (event) -> Event(event) }
        assertEquals(events, early.updates)
        for ((i, collector) in late.withIndex()) {
            assertEquals(listOf(Event(history[i].second)) + events.drop(i + 1), collector.updates)
        }
    }

    @Test
    fun `each drop is told once with its time, also to a late collector`() = runTest {
        val run = Run(this)
        val start = run.clock.now()
        run.client.onConnect = { throw LinkDown() }
        val early = run.collect()
        advanceTimeBy(20.seconds)
        val late = run.collect()
        assertEquals(listOf(Down(start)), early.updates)
        assertEquals(listOf(Down(start)), late.updates)

        run.client.onConnect = {}
        advanceTimeBy(40.seconds)
        run.send(snapshot(1), SessionStarted(2, 8))
        advanceTimeBy(10.seconds)
        val drop = run.clock.now()
        run.client.onConnect = { throw LinkDown() }
        run.client.drop()
        advanceTimeBy(20.seconds)
        val later = run.collect()
        run.client.onConnect = {}
        advanceTimeBy(40.seconds)
        run.send(snapshot(3))
        val last = run.collect()

        val connected = listOf(Event(snapshot(1)), Event(SessionStarted(2, 8)))
        val dropped = listOf(Down(drop), Event(snapshot(3)))
        assertEquals(listOf(Down(start)) + connected + dropped, early.updates)
        assertEquals(early.updates, late.updates)
        assertEquals(listOf(Event(snapshot(2).copy(sessionId = 8))) + dropped, later.updates)
        assertEquals(listOf(Event(snapshot(3))), last.updates)
    }

    @Test
    fun `an event or a snapshot with an old number is ignored, also from the next connection`() =
        runTest {
            val run = Run(this)
            val collector = run.collect()
            run.send(snapshot(5), SessionStarted(6, 8))
            run.send(SessionStarted(6, 9), SessionStarted(4, 9), snapshot(6), snapshot(3))
            val drop = run.clock.now()
            run.waitAfterDrop()
            run.send(snapshot(6), SessionStarted(5, 9), snapshot(7), SessionStarted(7, 9))

            val expected = listOf(
                Event(snapshot(5)),
                Event(SessionStarted(6, 8)),
                Down(drop),
                Event(snapshot(7)),
            )
            assertEquals(expected, collector.updates)
        }

    @Test
    fun `a collector that hangs holds up nobody and misses nothing`() = runTest {
        val run = Run(this)
        val goOn = CompletableDeferred<Unit>()
        val slow = run.collect(beforeEach = goOn::await)
        val fast = run.collect()
        val events = listOf(snapshot(1)) + (2L..1_000L).map { SessionStarted(it, it) }
        run.send(*events.toTypedArray())
        run.client.drop()
        runCurrent()
        assertEquals(events.map(::Event) + Down(run.clock.now()), fast.updates)
        assertEquals(emptyList<ConnectionUpdate>(), slow.updates)

        goOn.complete(Unit)
        runCurrent()
        assertEquals(fast.updates, slow.updates)
    }

    @Test
    fun `only a link that is down leads to another try, and other failures end the scope`() =
        runTest {
            val failures = mutableListOf<Throwable>()
            val handler = CoroutineExceptionHandler { _, failure -> failures += failure }
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job() + handler)
            val run = Run(this, scope = scope)
            run.client.onConnect = { throw IllegalStateException("any") }
            run.collect()
            advanceTimeBy(1.minutes)

            // Not the same object: on its way, coroutines copy it for a better stack trace.
            assertEquals("any", (failures.single() as IllegalStateException).message)
            assertFalse(scope.isActive)
            assertEquals(1, run.client.tries.size)
        }

    @Test
    fun `a late collector knows the simulated exchange as well as a new connection`() = runTest {
        val clock = TestClock(this)
        val faults = FaultControl(clock)
        val stocks = STOCKS.take(5)
        val codes = stocks.map { it.code }.toSet()
        val client = SimExchangeClient(1, 1, clock, faults = faults, stocks = stocks)
        backgroundScope.launch { client.run() }
        val connection = ExchangeConnection(client, backgroundScope, clock, Random(1), codes)
        collect(connection)
        val random = Random(1)
        val sessions = mutableSetOf<Long>()
        var timesDown = 0

        // 400 times 2 seconds on average are more than a session of 10 minutes.
        repeat(400) {
            if (random.nextInt(20) == 0) faults.dropLink(random.nextInt(5).seconds)
            advanceTimeBy(random.nextInt(4_000).milliseconds)
            runCurrent()
            val late = collect(connection)
            late.job.cancel()
            val snapshot = (late.updates.first() as Event).event as Snapshot
            if (client.link.value == LinkState.Down) {
                assertTrue("${late.updates}", late.updates.last() is Down)
                timesDown++
            } else {
                val expected = client.events(codes).first() as Snapshot
                assertEquals(1, late.updates.size)
                assertEquals(expected.copy(seq = snapshot.seq), snapshot)
                sessions += snapshot.sessionId
            }
        }
        assertEquals(setOf(2L, 3L), sessions)
        assertTrue("$timesDown", timesDown > 10)
    }

    @Test
    fun `collectors on several threads share one connection without a gap or a repetition`() =
        runTest {
            repeat(20) {
                val run = Run(this, scope = backgroundScope + Dispatchers.Default)
                val sent = MutableStateFlow(0L)
                val last = 1_000L
                run.client.onEvents = {
                    emit(snapshot(1).copy(sessionId = 1))
                    for (seq in 2..last) {
                        emit(SessionStarted(seq, sessionId = seq))
                        sent.value = seq
                    }
                    awaitCancellation()
                }
                // Two come at once, and the others while the events are on their way.
                val collectors = listOf(0L, 0L, 200L, 500L, 900L).map { start ->
                    async(Dispatchers.Default) {
                        sent.first { it >= start }
                        run.connection.updates.map { (it as Event).event }
                            .transformWhile { event -> emit(event).let { event.seq < last } }
                            .toList()
                    }
                }
                for (events in collectors.awaitAll()) {
                    val first = events.first() as Snapshot
                    assertEquals(first.seq, first.sessionId)
                    assertEquals((first.seq..last).toList(), events.map { it.seq })
                }
                assertEquals(1, run.client.tries.size)
            }
        }

    /** A connection to a [FakeExchangeClient]. */
    private class Run(
        private val test: TestScope,
        seed: Long = 1,
        scope: CoroutineScope = test.backgroundScope,
    ) {
        val clock = TestClock(test)
        val client = FakeExchangeClient(clock)
        val connection = ExchangeConnection(client, scope, clock, Random(seed), CODES)

        fun collect(beforeEach: suspend () -> Unit = {}): Collector =
            test.collect(connection, beforeEach)

        fun send(vararg events: MarketEvent) {
            for (event in events) client.open.single().trySend(event)
            test.runCurrent()
        }

        /** Breaks the link, and returns the time until the next try. */
        fun waitAfterDrop(): Duration {
            val drop = clock.now()
            client.drop()
            test.advanceTimeBy(40.seconds)
            return client.tries.last() - drop
        }
    }

    private class Collector(val job: Job, val updates: List<ConnectionUpdate>)

    /** An exchange whose events and faults come from the test. The rest of it is never up. */
    private class FakeExchangeClient(private val clock: Clock) :
        ExchangeClient by SimExchangeClient(1, 1, clock, stocks = emptyList()) {
        /** When somebody tried to connect. */
        val tries = CopyOnWriteArrayList<Instant>()

        /** The connections that somebody reads. */
        val open = mutableListOf<Channel<MarketEvent>>()

        var askedCodes = emptySet<StockCode>()

        var onConnect: suspend () -> Unit = {}

        /** What a connection brings. */
        var onEvents: suspend FlowCollector<MarketEvent>.() -> Unit = {
            val connection = Channel<MarketEvent>(Channel.UNLIMITED)
            open += connection
            try {
                emitAll(connection)
            } finally {
                open -= connection
            }
        }

        fun drop() {
            open.single().close(LinkDown())
        }

        override suspend fun connect() {
            tries += clock.now()
            onConnect()
        }

        override fun events(codes: Set<StockCode>): Flow<MarketEvent> {
            askedCodes = codes
            return flow(onEvents)
        }
    }

    /** The virtual time from [NOON] on. */
    private class TestClock(private val test: TestScope) : Clock {
        override fun now(): Instant = NOON + test.currentTime.milliseconds
    }

    private companion object {
        val CODES = setOf(CODE, OTHER_CODE)

        /** Starts a collector and runs everything that happens at once. */
        fun TestScope.collect(
            connection: ExchangeConnection,
            beforeEach: suspend () -> Unit = {},
        ): Collector {
            val updates = mutableListOf<ConnectionUpdate>()
            val job = backgroundScope.launch {
                connection.updates.collect {
                    beforeEach()
                    updates += it
                }
            }
            runCurrent()
            return Collector(job, updates)
        }

        fun around(seconds: Int): ClosedRange<Duration> =
            (seconds * 800).milliseconds..(seconds * 1_200).milliseconds

        fun snapshot(seq: Long): Snapshot {
            val stock = StockSnapshot(quote(1_000), book(1_000), (1..100).map(::trade))
            return Snapshot(seq, sessionId = 7, CODES.associateWith { stock })
        }

        fun quote(price: Int): Quote = Price(price).let { Quote(it, it, it, it, it, Rupiah(0)) }

        fun book(bid: Int) = OrderBook(listOf(BookLevel(Price(bid), Lots(1))), emptyList())

        fun trade(lots: Int) = TimedTrade(Trade(Price(1_000), Lots(lots)), NOON)
    }
}
