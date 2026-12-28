package dev.lotwise.app

import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update

const val ORDER_EVENTS = "order events"

const val SESSION_ENDS = "session ends"

/** What the app does with the repositories by itself. The fakes do nothing of it. */
class WatchedWork {
    /** Which of the endless functions are running. */
    val running = MutableStateFlow(emptyList<String>())

    /** How often the last prices were saved. */
    val saves = MutableStateFlow(0)

    val quoteCollectors = MutableStateFlow(0)

    /** What the order events throw, if anything. */
    var failure: Exception? = null

    suspend fun run(name: String): Nothing {
        running.update { (it + name).sorted() }
        try {
            awaitCancellation()
        } finally {
            running.update { it - name }
        }
    }
}

class WatchedMarket(fake: FakeMarketRepository, private val work: WatchedWork) :
    MarketRepository by fake {
    override val quotes = fake.quotes
        .onStart { work.quoteCollectors.update { it + 1 } }
        .onCompletion { work.quoteCollectors.update { it - 1 } }

    override suspend fun saveLastPrices() = work.saves.update { it + 1 }

    override suspend fun saveLastPricesAtSessionEnds() = work.run(SESSION_ENDS)
}

class WatchedOrders(fake: FakeOrderRepository, private val work: WatchedWork) :
    OrderRepository by fake {
    override suspend fun applyOrderEvents() {
        work.failure?.let { throw it }
        work.run(ORDER_EVENTS)
    }
}
