package dev.lotwise.core.exchange

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock
import kotlinx.coroutines.CompletableDeferred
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

    /** The market, as soon as the start-up session is over. */
    private val startedMarket = CompletableDeferred<Market>()

    /**
     * Runs the start-up session at full speed and then the live ones, until the caller is cancelled.
     * [onStep] gets the changes of each live step before anybody else gets to the market.
     *
     * Throws when it is called a second time.
     */
    suspend fun run(onStep: (List<MarketUpdate>) -> Unit): Nothing {
        val market = marketAfterStartUp()
        check(startedMarket.complete(market)) { "The exchange has already run" }

        while (true) {
            // A pause, and not a time for each step: after the phone has slept for hours, the
            // exchange goes on where it was and does not make up for thousands of steps.
            delay(STEP)
            mutex.withLock { onStep(market.step(clock.now())) }
        }
    }

    /**
     * Gives [block] the market between two steps. Waits until the start-up session is over.
     *
     * The market must not leave the [block].
     */
    suspend fun <T> withMarket(block: (Market) -> T): T {
        val market = startedMarket.await()
        return mutex.withLock { block(market) }
    }

    suspend fun submit(request: OrderRequest): SubmitResult = TODO()

    suspend fun amend(id: ClientOrderId, price: Price, lots: Lots): SubmitResult = TODO()

    suspend fun cancel(id: ClientOrderId): SubmitResult = TODO()

    suspend fun orderState(id: ClientOrderId): RemoteOrder? = TODO()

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
}
