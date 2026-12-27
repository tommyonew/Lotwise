package dev.lotwise.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.exchange.BookLevel
import dev.lotwise.core.exchange.Candle
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.MarketEvent.BookChanged
import dev.lotwise.core.exchange.MarketEvent.QuoteChanged
import dev.lotwise.core.exchange.MarketEvent.SessionStarted
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.MarketEvent.Traded
import dev.lotwise.core.exchange.OrderBook
import dev.lotwise.core.exchange.Quote
import dev.lotwise.core.exchange.Sector
import dev.lotwise.core.exchange.SimExchangeClient
import dev.lotwise.core.exchange.Stock
import dev.lotwise.core.exchange.StockSnapshot
import dev.lotwise.core.exchange.TimedTrade
import dev.lotwise.core.exchange.Trade
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.StockCode
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** The repository with an exchange whose events come from the test, in virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class MarketRepositoryTest {
    private val dispatcher = StandardTestDispatcher()
    private val database = openDatabase(queryContext = dispatcher)
    private val clock = VirtualClock(dispatcher.scheduler)
    private val client = TestExchangeClient(clock)

    @After
    fun close() = database.close()

    @Test
    fun `50 quote changes inside 100 ms arrive as one update with the newest values`() =
        runTest(dispatcher) {
            val quotes = record(repository().quotes)
            client.send(snapshot(1))
            for (i in 1..50) {
                advanceTimeBy(1.milliseconds)
                val code = if (i % 2 == 0) CODE else OTHER_CODE
                client.send(QuoteChanged(1L + i, code, quote(1_000 + 5 * i)))
            }
            advanceTimeBy(1.minutes)

            val expected = listOf(
                0L to Latest(null, null),
                0L to live(1_000, 1_000),
                100L to live(1_250, 1_245),
            )
            assertEquals(expected, quotes.updates)
        }

    @Test
    fun `the first change after a quiet time comes at once, and the last one is never lost`() =
        runTest(dispatcher) {
            val quotes = record(repository().quotes)
            client.send(snapshot(1))
            advanceTimeBy(1.seconds)
            client.send(QuoteChanged(2, CODE, quote(1_005)))
            advanceTimeBy(60.milliseconds)
            client.send(QuoteChanged(3, CODE, quote(1_010)))
            advanceTimeBy(30.milliseconds)
            client.send(QuoteChanged(4, CODE, quote(1_015)))
            advanceTimeBy(1.minutes)

            val expected = listOf(1_000L to live(1_005, 1_000), 1_100L to live(1_015, 1_000))
            assertEquals(expected, quotes.updates.drop(2))
        }

    @Test
    fun `after a drop the last values are stale since then, until the next snapshot`() =
        runTest(dispatcher) {
            val repository = repository()
            val quotes = record(repository.quotes)
            val stock = record(repository.stock(CODE))
            client.send(snapshot(1))
            val details = stock.last.value
            advanceTimeBy(1.seconds)
            client.isUp = false
            val drop = clock.now()
            // Long enough for some tries that fail.
            advanceTimeBy(1.minutes)

            val stale = live(1_000, 1_000).copy(downSince = drop)
            assertEquals(1_000L to stale, quotes.updates.drop(2).single())
            assertEquals(1_000L to Latest(details, drop), stock.updates.drop(2).single())

            // The connection is still open and down, but this flow starts again.
            quotes.job.cancel()
            stock.job.cancel()
            runCurrent()
            assertEquals(listOf(Latest(null, null), stale), values(repository.quotes))

            client.isUp = true
            val next = record(repository.quotes)
            advanceTimeBy(40.seconds)
            client.send(snapshot(2, price = 1_050))
            assertEquals(live(1_050, 1_050), next.last)
        }

    @Test
    fun `without any value, no link is not the same as still loading`() = runTest(dispatcher) {
        val repository = repository()
        client.isUp = false
        val since = clock.now()

        assertEquals(listOf(Latest(null, null), Latest(null, since)), values(repository.quotes))
        val stock = record(repository.stock(CODE))
        advanceTimeBy(1.minutes)
        assertEquals(Latest(null, since), stock.last)
    }

    @Test
    fun `the newest event wins over a snapshot, and a new session has a new reference`() =
        runTest(dispatcher) {
            val quotes = record(repository().quotes)
            client.send(
                snapshot(1),
                QuoteChanged(2, CODE, quote(1_005)),
                SessionStarted(3, sessionId = 8),
                QuoteChanged(4, CODE, quote(1_005)),
                QuoteChanged(5, CODE, quote(1_010, reference = 1_005)),
            )
            advanceTimeBy(1.seconds)

            assertEquals(stockQuote(1_010, reference = 1_005), quotes.last.value?.get(CODE))
        }

    @Test
    fun `a change of one stock changes neither the other stocks nor what somebody has already`() =
        runTest(dispatcher) {
            val repository = repository()
            val quotes = record(repository.quotes)
            val stock = record(repository.stock(CODE))
            client.send(snapshot(1))
            val before = checkNotNull(quotes.last.value)
            val details = checkNotNull(stock.last.value)
            advanceTimeBy(1.seconds)
            client.send(QuoteChanged(2, CODE, quote(1_005)), Traded(3, CODE, trade(101)))
            advanceTimeBy(1.seconds)

            assertSame(before.getValue(OTHER_CODE), quotes.last.value?.get(OTHER_CODE))
            assertEquals(live(1_000, 1_000).value, before)
            assertEquals(100, details.trades.first().lots.value)
            assertEquals(101, stock.last.value?.trades?.first()?.lots?.value)
            assertSame(details.book, stock.last.value?.book)

            // Neither another book nor another stock is news for everybody.
            val counts = quotes.updates.size to stock.updates.size
            client.send(BookChanged(4, OTHER_CODE, OrderBook(emptyList(), emptyList())))
            advanceTimeBy(1.seconds)
            assertEquals(counts, quotes.updates.size to stock.updates.size)
        }

    @Test
    fun `a stock has its quote, its book and its last 100 trades from the newest on`() =
        runTest(dispatcher) {
            val stock = record(repository().stock(CODE))
            val quote =
                Quote(Price(1_010), Price(1_000), Price(1_005), Price(1_020), Price(995), Rupiah(7))
            val book = OrderBook(
                bids = listOf(level(1_005, 2), level(1_000, 3)),
                offers = listOf(level(1_010, 4)),
            )
            client.send(
                snapshot(1),
                QuoteChanged(2, CODE, quote),
                BookChanged(3, CODE, book),
                Traded(4, CODE, trade(101)),
            )
            advanceTimeBy(1.seconds)

            val details = checkNotNull(stock.last.value)
            val expectedQuote = StockQuote(
                price = Price(1_010),
                reference = Price(1_000),
                open = Price(1_005),
                high = Price(1_020),
                low = Price(995),
                value = Rupiah(7),
            )
            assertEquals(expectedQuote, details.quote)
            val expectedBook = StockBook(
                bids = persistentListOf(
                    PriceLevel(Price(1_005), Lots(2)),
                    PriceLevel(Price(1_000), Lots(3)),
                ),
                offers = persistentListOf(PriceLevel(Price(1_010), Lots(4))),
            )
            assertEquals(expectedBook, details.book)
            assertEquals((101 downTo 2).toList(), details.trades.map { it.lots.value })
            val newest = details.trades.first()
            assertEquals(StockTrade(newest.number, Price(1_000), Lots(101), NOON), newest)
        }

    @Test
    fun `a trade keeps its number over a drop, and every newer one has a higher number`() =
        runTest(dispatcher) {
            val stock = record(repository().stock(CODE))
            val numbers = mutableMapOf<Int, Long>()
            // The third one has no trade that the second one had.
            for ((seq, trades) in listOf(1L to 1..100, 2L to 52..151, 3L to 300..399)) {
                client.send(snapshot(seq, trades = trades))
                advanceTimeBy(1.seconds)
                for (trade in checkNotNull(stock.last.value).trades) {
                    assertEquals(trade.number, numbers.getOrPut(trade.lots.value) { trade.number })
                }
                client.reconnect()
                advanceTimeBy(2.seconds)
            }

            val inOrder = numbers.toSortedMap().values.toList()
            assertEquals(inOrder.distinct().sorted(), inOrder)
        }

    @Test
    fun `candles come after each snapshot and then once a second while the link is up`() =
        runTest(dispatcher) {
            val repository = repository()
            val candles = record(repository.candles(CODE))
            val second = record(repository.candles(CODE))
            assertEquals(0, client.candleRequests)
            client.send(snapshot(1))
            advanceTimeBy(2_300.milliseconds)
            client.send(QuoteChanged(2, CODE, quote(1_005)))
            advanceTimeBy(200.milliseconds)
            // The link can break before the events tell it.
            client.candlesFail = true
            advanceTimeBy(1.seconds)
            client.candlesFail = false
            client.reconnect()
            advanceTimeBy(2.seconds)
            client.send(snapshot(3))
            advanceTimeBy(1_500.milliseconds)

            // Each request gets a candle with one lot more, and nobody asks twice for the two.
            val expected = listOf(0L to 1, 1_000L to 2, 2_000L to 3, 5_500L to 4, 6_500L to 5)
            assertEquals(expected, candles.updates.map { (at, it) -> at to it.single().lots.value })
            assertEquals(candles.updates, second.updates)
            val candle = candles.last.single()
            val (open, high, low, close) = listOf(1_005, 1_020, 995, 1_010).map(::Price)
            assertEquals(StockCandle(NOON, open, high, low, close, Lots(5)), candle)

            candles.job.cancel()
            second.job.cancel()
            advanceTimeBy(1.minutes)
            assertEquals(5, client.candleRequests)
        }

    @Test
    fun `a collector that hangs holds up nobody and then gets only the newest values`() =
        runTest(dispatcher) {
            val repository = repository()
            val goOn = Job()
            val slowQuotes = record(repository.quotes.onEach { goOn.join() })
            val slowCandles = record(repository.candles(CODE).onEach { goOn.join() })
            val quotes = record(repository.quotes)
            val candles = record(repository.candles(CODE))
            client.send(snapshot(1))
            for (i in 1..5) {
                advanceTimeBy(1.seconds)
                client.send(QuoteChanged(1L + i, CODE, quote(1_000 + 5 * i)))
            }
            assertEquals(live(1_025, 1_000), quotes.last)
            assertEquals(6, candles.last.single().lots.value)

            // It hangs with the first value that it got, and what came in between is old.
            goOn.complete()
            runCurrent()
            val expected = listOf(quotes.updates.first().second, quotes.last)
            assertEquals(expected, slowQuotes.updates.map { it.second })
            assertEquals(
                listOf(1, 6),
                slowCandles.updates.map { (_, it) ->
                    it.single().lots.value
                },
            )
        }

    @Test
    fun `everybody shares one connection, which closes 5 seconds after the last one`() =
        runTest(dispatcher) {
            val repository = repository()
            val jobs = listOf(
                record(repository.quotes).job,
                record(repository.stock(CODE)).job,
                record(repository.stock(OTHER_CODE)).job,
                record(repository.candles(CODE)).job,
                backgroundScope.launch { repository.saveLastPricesAtSessionEnds() },
            )
            client.send(snapshot(1))
            advanceTimeBy(1.minutes)
            assertEquals(1, client.connections)
            jobs.forEach { it.cancel() }
            advanceTimeBy(4_999.milliseconds)
            assertTrue(client.isRead)
            advanceTimeBy(2.milliseconds)
            assertTrue(!client.isRead)
        }

    @Test
    fun `the watchlist keeps the order in which the user added the stocks`() = runTest(dispatcher) {
        val repository = repository()
        val watchlist = record(repository.watchlist)
        repository.addToWatchlist(OTHER_CODE)
        advanceTimeBy(1.seconds)
        repository.addToWatchlist(CODE)
        repository.addToWatchlist(OTHER_CODE)
        runCurrent()
        assertEquals(listOf(OTHER_CODE, CODE), watchlist.last.toList())

        repository.removeFromWatchlist(OTHER_CODE)
        runCurrent()
        assertEquals(listOf(CODE), watchlist.last.toList())
    }

    @Test
    fun `an unknown stock is a mistake of the caller`() = runTest(dispatcher) {
        val repository = repository()
        val unknown = StockCode("XXXXX")
        val calls = listOf<suspend () -> Unit>(
            { repository.stock(unknown) },
            { repository.candles(unknown) },
            { repository.addToWatchlist(unknown) },
            { repository.removeFromWatchlist(unknown) },
        )
        for ((i, call) in calls.withIndex()) {
            try {
                call()
            } catch (_: IllegalArgumentException) {
                continue
            }
            fail("Call $i accepted a stock that is not there")
        }
    }

    @Test
    fun `the last prices are saved with the running session, also without a collector`() =
        runTest(dispatcher) {
            val repository = repository()
            repository.saveLastPrices()
            assertEquals(emptyList<LastPriceRow>(), database.market.lastPrices())

            val quotes = record(repository.quotes)
            client.send(snapshot(1), QuoteChanged(2, CODE, quote(1_005)))
            quotes.job.cancel()
            runCurrent()
            repository.saveLastPrices()
            assertEquals(saved(1_005, 1_000, sessionId = 7), database.market.lastPrices().toSet())

            // Now nobody looks at the quotes, and the newest prices still count.
            val saver = backgroundScope.launch { repository.saveLastPricesAtSessionEnds() }
            client.send(SessionStarted(3, sessionId = 8), QuoteChanged(4, CODE, quote(1_010)))
            saver.cancel()
            advanceTimeBy(1.hours)
            repository.saveLastPrices()
            assertEquals(saved(1_010, 1_000, sessionId = 8), database.market.lastPrices().toSet())
        }

    @Test
    fun `the end of a session saves its last prices, also when the link was down then`() =
        runTest(dispatcher) {
            val repository = repository()
            val saver = backgroundScope.launch { repository.saveLastPricesAtSessionEnds() }
            runCurrent()
            client.send(snapshot(1), QuoteChanged(2, CODE, quote(1_005)))
            assertEquals(emptyList<LastPriceRow>(), database.market.lastPrices())
            client.send(SessionStarted(3, sessionId = 8), QuoteChanged(4, CODE, quote(1_010)))
            assertEquals(saved(1_005, 1_000, sessionId = 7), database.market.lastPrices().toSet())

            client.reconnect()
            advanceTimeBy(2.seconds)
            client.send(snapshot(5, price = 1_050, sessionId = 9))
            assertEquals(saved(1_010, 1_000, sessionId = 8), database.market.lastPrices().toSet())

            saver.cancel()
            client.send(SessionStarted(6, sessionId = 10))
            assertEquals(saved(1_010, 1_000, sessionId = 8), database.market.lastPrices().toSet())
        }

    private fun TestScope.repository() = DefaultMarketRepository(
        connection = ExchangeConnection(client, backgroundScope, clock, Random(1), CODES),
        client = client,
        dao = database.market,
        clock = clock,
        scope = backgroundScope,
        stocks = CODES.map { Stock(it, "Any", Sector.Media, Price(1_000), 1) },
    )

    /** What a new collector of the [flow] gets at once. */
    private fun <T> TestScope.values(flow: Flow<T>): List<T> {
        val recording = record(flow)
        recording.job.cancel()
        return recording.updates.map { it.second }
    }

    private fun TestExchangeClient.send(vararg events: MarketEvent) {
        for (event in events) channel.trySend(event)
        dispatcher.scheduler.runCurrent()
    }

    /** An exchange whose events and candles come from the test. It cannot take an order. */
    private class TestExchangeClient(clock: Clock) :
        ExchangeClient by SimExchangeClient(1, 1, clock, stocks = emptyList()) {
        /** A change to false breaks the link. */
        var isUp = true
            set(value) {
                field = value
                if (!value) channel.close(LinkDown())
            }

        var channel = Channel<MarketEvent>(Channel.UNLIMITED)

        /** Whether somebody reads the events. */
        var isRead = false

        var connections = 0

        var candleRequests = 0

        var candlesFail = false

        /** Breaks the link. The next try, after a second or so, brings it back. */
        fun reconnect() {
            isUp = false
            isUp = true
        }

        override suspend fun connect() {
            if (!isUp) throw LinkDown()
            connections++
        }

        override fun events(codes: Set<StockCode>): Flow<MarketEvent> = flow {
            channel = Channel(Channel.UNLIMITED)
            isRead = true
            try {
                emitAll(channel)
            } finally {
                isRead = false
            }
        }

        override suspend fun candles(code: StockCode): List<Candle> {
            if (!isUp || candlesFail) throw LinkDown()
            candleRequests++
            val (open, high, low, close) = listOf(1_005, 1_020, 995, 1_010).map(::Price)
            return listOf(Candle(NOON, open, high, low, close, Lots(candleRequests)))
        }
    }

    private companion object {
        val CODES = setOf(CODE, OTHER_CODE)

        fun snapshot(
            seq: Long,
            price: Int = 1_000,
            sessionId: Long = 7,
            trades: IntRange = 1..100,
        ): Snapshot {
            val book = OrderBook(emptyList(), emptyList())
            val stock = StockSnapshot(quote(price), book, trades.map(::trade))
            return Snapshot(seq, sessionId, CODES.associateWith { stock })
        }

        fun quote(price: Int, reference: Int = price): Quote =
            Price(price).let { Quote(it, Price(reference), it, it, it, Rupiah(0)) }

        /** A trade that the test knows by its [lots]. All of them have the same time. */
        fun trade(lots: Int) = TimedTrade(Trade(Price(1_000), Lots(lots)), NOON)

        fun level(price: Int, lots: Int) = BookLevel(Price(price), Lots(lots))

        fun live(price: Int, otherPrice: Int): Latest<ImmutableMap<StockCode, StockQuote>> = Latest(
            persistentMapOf(CODE to stockQuote(price), OTHER_CODE to stockQuote(otherPrice)),
            downSince = null,
        )

        fun saved(price: Int, otherPrice: Int, sessionId: Long): Set<LastPriceRow> = setOf(
            LastPriceRow(CODE, Price(price), sessionId),
            LastPriceRow(OTHER_CODE, Price(otherPrice), sessionId),
        )
    }
}
