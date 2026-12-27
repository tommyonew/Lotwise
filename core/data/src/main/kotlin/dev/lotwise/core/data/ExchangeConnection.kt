package dev.lotwise.core.data

import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.MarketEvent
import dev.lotwise.core.model.StockCode
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

/** What an [ExchangeConnection] tells its collectors. */
internal sealed interface ConnectionUpdate {
    data class Event(val event: MarketEvent) : ConnectionUpdate

    data class Down(val since: Instant) : ConnectionUpdate
}

internal class ExchangeConnection(
    private val client: ExchangeClient,
    scope: CoroutineScope,
    private val clock: Clock,
    private val random: Random,
    private val codes: Set<StockCode>,
) {
    val updates: Flow<ConnectionUpdate> get() = TODO()
}
