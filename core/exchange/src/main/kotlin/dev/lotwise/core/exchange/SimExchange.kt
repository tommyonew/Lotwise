package dev.lotwise.core.exchange

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

/**
 * Runs a [Market] in real time (SPEC.md §5.4). The parameters are those of the [Market].
 *
 * Only one coroutine at a time gets to the market, so nobody sees or changes it in the middle of a
 * step.
 */
internal class SimExchange(
    private val seed: Long,
    private val firstSessionId: Long,
    private val clock: Clock,
    private val savedPrices: Map<StockCode, Price> = emptyMap(),
    private val stocks: List<Stock> = STOCKS,
) {
    private val mutex = Mutex()

    /** The market and the one who gets its changes, as soon as the start-up session is over. */
    private val started = CompletableDeferred<Started>()

    /** Completes when the start-up session is over. */
    val startUp: Job get() = started

    /**
     * Runs the start-up session at full speed and then the live ones, until the caller is cancelled.
     * [onUpdates] gets the market and the changes of each live step and of each request of the user,
     * before anybody else gets to the market.
     *
     * Throws when it is called a second time.
     */
    suspend fun run(onUpdates: Market.(List<MarketUpdate>) -> Unit): Nothing {
        val market = marketAfterStartUp()
        check(started.complete(Started(market, onUpdates))) { "The exchange has already run" }

        while (true) {
            // A pause, and not a time for each step: after the phone has slept for hours, the
            // exchange goes on where it was and does not make up for thousands of steps.
            delay(STEP)
            mutex.withLock { market.onUpdates(market.step(clock.now())) }
        }
    }

    /**
     * Gives [block] the market between two steps. Waits until the start-up session is over.
     *
     * The market must not leave the [block].
     */
    suspend fun <T> withMarket(block: (Market) -> T): T {
        val (market) = started.await()
        return mutex.withLock { block(market) }
    }

    // These four wait like withMarket, and have the meaning of SPEC.md §5.1. When it is the turn of a
    // request, onTurn can still throw, and then nothing has happened. The answer goes to onAnswer
    // before the changes go to onUpdates.

    suspend fun submit(
        request: OrderRequest,
        onTurn: () -> Unit = {},
        onAnswer: (SubmitResult) -> Unit = {},
    ): SubmitResult = change(onTurn, onAnswer) { orders, report ->
        orders.submit(request, clock.now(), report)
    }

    suspend fun amend(
        id: ClientOrderId,
        price: Price,
        lots: Lots,
        onTurn: () -> Unit = {},
    ): SubmitResult = change(onTurn) { orders, report ->
        orders.amend(id, price, lots, clock.now(), report)
    }

    suspend fun amend(
        id: ClientOrderId,
        knownFilledLots: Lots,
        price: Price,
        lots: Lots,
        onTurn: () -> Unit = {},
    ): SubmitResult = TODO()

    suspend fun cancel(id: ClientOrderId, onTurn: () -> Unit = {}): SubmitResult =
        change(onTurn) { orders, report -> orders.cancel(id, report) }

    suspend fun orderState(id: ClientOrderId): RemoteOrder? = withMarket { it.orders.find(id) }

    private suspend fun change(
        onTurn: () -> Unit,
        onAnswer: (SubmitResult) -> Unit = {},
        block: (UserOrders, (MarketUpdate) -> Unit) -> SubmitResult,
    ): SubmitResult {
        val (market, onUpdates) = started.await()
        // Nothing in the block suspends. So who is cancelled has changed all of it or nothing.
        return mutex.withLock {
            onTurn()
            val updates = mutableListOf<MarketUpdate>()
            val answer = block(market.orders, updates::add)
            onAnswer(answer)
            if (updates.isNotEmpty()) market.onUpdates(updates)
            answer
        }
    }

    /** The session before the live one. It has the times that end now. */
    private suspend fun marketAfterStartUp(): Market {
        val start = clock.now() - STEP * STEPS_PER_SESSION
        val market = Market(seed, firstSessionId, savedPrices, stocks, start)
        for (step in 1..STEPS_PER_SESSION) {
            // The only place where this loop can be cancelled.
            yield()
            market.step(start + STEP * step)
        }
        return market
    }

    private data class Started(
        val market: Market,
        val onUpdates: Market.(List<MarketUpdate>) -> Unit,
    )
}
