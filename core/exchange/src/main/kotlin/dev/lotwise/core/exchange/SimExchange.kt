package dev.lotwise.core.exchange

import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Clock

/** Runs a [Market] in real time (SPEC.md §5.4). */
internal class SimExchange(
    private val seed: Long,
    private val firstSessionId: Long,
    private val clock: Clock,
    private val savedPrices: Map<StockCode, Price> = emptyMap(),
    private val stocks: List<Stock> = STOCKS,
) {
    suspend fun run(onStep: (List<MarketUpdate>) -> Unit): Nothing = TODO()

    suspend fun <T> withMarket(block: (Market) -> T): T = TODO()
}
