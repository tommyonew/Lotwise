package dev.lotwise.app

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * What the app does while its activity is visible, whatever screen is open (SPEC.md §6).
 *
 * All of it runs in the [scope] of the process and not on the main thread. Nothing here catches an
 * exception: an app that cannot store the orders must not go on as if it could.
 */
internal class AppWork @Inject constructor(
    private val market: MarketRepository,
    private val orders: OrderRepository,
    @param:AppScope private val scope: CoroutineScope,
) : DefaultLifecycleObserver {
    private var whileVisible: Job? = null

    override fun onStart(owner: LifecycleOwner) {
        whileVisible = scope.launch {
            launch { orders.applyOrderEvents() }
            launch { market.saveLastPricesAtSessionEnds() }
            // Without a collector, the market forgets its prices. After a longer visit to another
            // tab, the list would then load again and lose its place.
            launch { market.quotes.collect() }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        whileVisible?.cancel()
        scope.launch { market.saveLastPrices() }
    }
}
