package dev.lotwise.core.data

import dev.lotwise.core.data.ConnectionUpdate.Down
import dev.lotwise.core.data.ConnectionUpdate.Event
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.exchange.MarketEvent.BookChanged
import dev.lotwise.core.exchange.MarketEvent.OrderChanged
import dev.lotwise.core.exchange.MarketEvent.QuoteChanged
import dev.lotwise.core.exchange.MarketEvent.SessionStarted
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.MarketEvent.Traded
import dev.lotwise.core.exchange.StockSnapshot
import dev.lotwise.core.model.StockCode
import kotlin.random.Random
import kotlin.random.nextInt
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn

/** What an [ExchangeConnection] tells its collectors. */
internal sealed interface ConnectionUpdate {
    /**
     * The exchange said something. A [Snapshot] replaces everything that was known before. It also
     * says that the link is up again, and that orders may have changed in the meantime.
     */
    data class Event(val event: MarketEvent) : ConnectionUpdate

    /** The link is down [since] this time. The next snapshot ends that. */
    data class Down(val since: Instant) : ConnectionUpdate
}

/**
 * The one connection to the exchange, for everybody who needs it (SPEC.md §6). It has the events of
 * the stocks with these [codes], and connects again after each drop.
 *
 * It is open while somebody collects the [updates], and for 5 more seconds. After that only the
 * [lastSnapshot] is left. It runs in [scope], and there it fails with everything that the [client]
 * throws except [LinkDown]. After that, no collector hears anything again.
 */
internal class ExchangeConnection(
    private val client: ExchangeClient,
    scope: CoroutineScope,
    private val clock: Clock,
    private val random: Random,
    private val codes: Set<StockCode>,
) {
    // A late collector starts with the last step, which carries the state after it. So nothing is
    // missing or doubled between that state and the next step.
    private val steps = flow { connectAgainAndAgain() }.shareIn(
        scope,
        SharingStarted.WhileSubscribed(stopTimeout = 5.seconds, replayExpiration = Duration.ZERO),
        replay = 1,
    )

    /**
     * Starts with a snapshot of now, and with [Down] after it while the link is down. What is not
     * known yet comes later. Then every update follows.
     *
     * There is no limit for the updates that wait for a slow collector. So it misses nothing, and it
     * holds up the others only when it blocks its thread. The price is memory.
     */
    val updates: Flow<ConnectionUpdate> = flow {
        var isFirst = true
        steps.collect { step ->
            if (isFirst) step.state.asUpdates().forEach { emit(it) } else emit(step.update)
            isFirst = false
        }
    }.buffer(Channel.UNLIMITED)

    /**
     * What a snapshot would have said after the newest event, or null before the first one. It stays
     * when the link is down and when the connection is closed.
     */
    @Volatile
    var lastSnapshot: Snapshot? = null
        private set

    private suspend fun FlowCollector<Step>.connectAgainAndAgain() {
        var state = State()
        var failures = 0
        while (true) {
            try {
                client.connect()
                client.events(codes).collect { event ->
                    if (state.isOld(event)) return@collect
                    if (event is Snapshot) failures = 0
                    state = state.after(event)
                    lastSnapshot = state.snapshot
                    emit(Step(state, Event(event)))
                }
            } catch (_: LinkDown) {
                // What follows is the same for a drop and for a try that failed.
            }
            if (state.downSince == null) {
                val now = clock.now()
                state = state.copy(downSince = now)
                emit(Step(state, Down(now)))
            }
            delay(waitAfter(failures))
            failures++
        }
    }

    /** The wait after a drop or a failed try, when so many [failures] in a row came before it. */
    private fun waitAfter(failures: Int): Duration {
        val base = WAITS.getOrElse(failures) { WAITS.last() }
        // In basis points: 20 percent less up to 20 percent more.
        return base * random.nextInt(8_000..12_000) / 10_000
    }

    /** An [update] and the [state] after it. */
    private class Step(val state: State, val update: ConnectionUpdate)

    /** What is known since the connection was opened. */
    private data class State(val snapshot: Snapshot? = null, val downSince: Instant? = null) {
        fun isOld(event: MarketEvent): Boolean = snapshot != null && event.seq <= snapshot.seq

        fun after(event: MarketEvent): State {
            if (event is Snapshot) return State(event)
            val last = checkNotNull(snapshot) { "$event came before the first snapshot" }
            return copy(snapshot = last.after(event))
        }

        fun asUpdates(): List<ConnectionUpdate> =
            listOfNotNull(snapshot?.let(::Event), downSince?.let(::Down))
    }

    private companion object {
        val WAITS = listOf(1, 2, 4, 8, 16, 30).map { it.seconds }
    }
}

/** What a new snapshot would say after this [event]. */
internal fun Snapshot.after(event: MarketEvent): Snapshot = when (event) {
    is Snapshot -> event

    is QuoteChanged -> withStock(event, event.code) { it.copy(quote = event.quote) }

    is BookChanged -> withStock(event, event.code) { it.copy(book = event.book) }

    is Traded -> withStock(event, event.code) {
        it.copy(trades = (it.trades + event.trade).takeLast(TRADES))
    }

    is SessionStarted -> copy(seq = event.seq, sessionId = event.sessionId)

    is OrderChanged -> copy(seq = event.seq)
}

/** This snapshot after an [event] that is a [change] of one stock. */
private inline fun Snapshot.withStock(
    event: MarketEvent,
    code: StockCode,
    change: (StockSnapshot) -> StockSnapshot,
): Snapshot = copy(seq = event.seq, stocks = stocks + (code to change(stocks.getValue(code))))

/** As many as a [StockSnapshot] has at most. */
internal const val TRADES = 100
