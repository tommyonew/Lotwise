package dev.lotwise.core.exchange

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import kotlin.time.Instant

/** One stock as the user's orders see it. */
internal interface TradedStock {
    /** The limits of the running session. */
    val limits: DailyLimits

    val book: OrderBook

    /**
     * Takes the lots of a [trade] from the best bid or the best offer. Throws when they are not
     * there.
     */
    fun take(trade: Trade)
}

/** The user's orders at the exchange (SPEC.md §5.3). */
internal class UserOrders(private val stocks: Map<StockCode, TradedStock>) {
    fun find(id: ClientOrderId): RemoteOrder? = TODO()

    fun submit(request: OrderRequest, now: Instant, report: (MarketUpdate) -> Unit): SubmitResult =
        TODO()

    fun amend(
        id: ClientOrderId,
        price: Price,
        lots: Lots,
        now: Instant,
        report: (MarketUpdate) -> Unit,
    ): SubmitResult = TODO()

    fun cancel(id: ClientOrderId, report: (MarketUpdate) -> Unit): SubmitResult = TODO()

    fun match(code: StockCode, now: Instant, report: (MarketUpdate) -> Unit): Unit = TODO()

    fun endSession(report: (MarketUpdate) -> Unit): Unit = TODO()
}
