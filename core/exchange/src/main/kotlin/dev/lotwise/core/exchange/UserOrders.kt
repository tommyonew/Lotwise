package dev.lotwise.core.exchange

import dev.lotwise.core.exchange.SubmitResult.Accepted
import dev.lotwise.core.exchange.SubmitResult.Refused
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderEvent
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import java.util.Collections
import kotlin.time.Duration.Companion.milliseconds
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

/**
 * The user's orders at the exchange (SPEC.md §5.3).
 *
 * They are not in the order book, so they never trade with each other. Each function gives `report`
 * what has changed, in the order in which it happened.
 *
 * It is not safe to use from two coroutines at once. [SimExchange] takes care of that.
 */
internal class UserOrders(private val stocks: Map<StockCode, TradedStock>) {
    /** Every order that the exchange has ever received, as it is now. */
    private val known = mutableMapOf<ClientOrderId, RemoteOrder>()

    /** The orders that can still fill, in the order in which they came in. An amend keeps that. */
    private val open = linkedMapOf<ClientOrderId, Order>()

    /** The time of the last fill of all orders. */
    private var lastFillAt = Instant.DISTANT_PAST

    /** The order as it is now, or null when the exchange never received it. */
    fun find(id: ClientOrderId): RemoteOrder? = known[id]

    /** Fills a new order as far as possible. An id that is known only gets its first answer. */
    fun submit(request: OrderRequest, now: Instant, report: (MarketUpdate) -> Unit): SubmitResult {
        val (id, code, side, price, lots) = request
        // Only an order that was refused has a reason.
        known[id]?.let { first -> return first.reason?.let(::Refused) ?: Accepted }

        val reason = problemOf(code, price, lots)
        if (reason != null) {
            // Not an Order, because that cannot have 0 lots.
            val rejected =
                RemoteOrder(id, code, side, price, lots, OrderState.Rejected, reason, emptyList())
            known[id] = rejected
            report(MarketUpdate.OrderChanged(rejected))
            return Refused(reason)
        }

        val sent = Order(id, code, side, price, lots, Lots(0), Rupiah(0), OrderState.Sending)
        fill(sent.after(OrderEvent.Accepted), now, report)
        return Accepted
    }

    /**
     * Gives an open order this [price] and these total [lots], and fills it as far as possible. Only
     * when [knownFilledLots] are filled, neither fewer nor more.
     */
    fun amend(
        id: ClientOrderId,
        knownFilledLots: Lots,
        price: Price,
        lots: Lots,
        now: Instant,
        report: (MarketUpdate) -> Unit,
    ): SubmitResult {
        val order = open[id] ?: return Refused(notOpen(id))
        // First, because the app has checked everything else with the fills that it knows.
        if (knownFilledLots != order.filledLots) return Refused(RefusalReason.FilledLotsDiffer)

        val reason = problemOf(order.code, price, lots)
            ?: RefusalReason.LotsAlreadyFilled.takeIf { lots <= order.filledLots }
        if (reason != null) return Refused(reason)

        fill(order.copy(limitPrice = price, lots = lots), now, report)
        return Accepted
    }

    fun cancel(id: ClientOrderId, report: (MarketUpdate) -> Unit): SubmitResult {
        val order = open[id] ?: return Refused(notOpen(id))
        save(order.after(OrderEvent.Cancel), newFills = emptyList(), report)
        return Accepted
    }

    /** Fills the open orders of a stock whose book has changed. */
    fun match(code: StockCode, now: Instant, report: (MarketUpdate) -> Unit) {
        for (order in open.values.filter { it.code == code }) {
            if (levelFor(order) != null) fill(order, now, report)
        }
    }

    /** Ends all open orders. */
    fun endSession(report: (MarketUpdate) -> Unit) {
        for (order in open.values.toList()) {
            save(order.after(OrderEvent.SessionEnd), newFills = emptyList(), report)
        }
    }

    /** What is wrong with a new or amended order, or null when nothing is. */
    private fun problemOf(code: StockCode, price: Price, lots: Lots): RefusalReason? {
        val stock = stocks[code] ?: return RefusalReason.UnknownStock
        return when {
            lots !in LEAST_LOTS..MOST_LOTS -> RefusalReason.LotsOutOfRange
            price !in stock.limits -> RefusalReason.OutsideLimits
            else -> null
        }
    }

    private fun notOpen(id: ClientOrderId): RefusalReason =
        if (id in known) RefusalReason.OrderIsFinal else RefusalReason.UnknownOrder

    /** The level that [order] can take lots from now, or null when there is none in its limit. */
    private fun levelFor(order: Order): BookLevel? {
        val book = stocks.getValue(order.code).book
        return when (order.side) {
            Side.Buy -> book.bestOffer?.takeIf { it.price <= order.limitPrice }
            Side.Sell -> book.bestBid?.takeIf { it.price >= order.limitPrice }
        }
    }

    /** Fills [order] level by level as far as its limit and the book allow, and saves it. */
    private fun fill(order: Order, now: Instant, report: (MarketUpdate) -> Unit) {
        val stock = stocks.getValue(order.code)
        val earlier = known[order.clientOrderId]?.fills.orEmpty().size
        val newFills = mutableListOf<RemoteFill>()
        var filled = order
        while (filled.state.isAtExchange) {
            val (price, available) = levelFor(filled) ?: break
            val lots = minOf(available, filled.remainingLots)
            stock.take(Trade(price, lots))
            filled = filled.after(OrderEvent.Fill(price, lots))
            newFills +=
                RemoteFill(fillNo = earlier + newFills.size + 1, price, lots, nextFillAt(now))
        }

        save(filled, newFills, report)
        if (newFills.isNotEmpty()) report(MarketUpdate.BookChanged(order.code, stock.book))
    }

    /**
     * The time of the next fill: [now], but at least 1 millisecond after the last one.
     *
     * The app has nothing else that puts the fills of two orders in order. Two of them can happen at
     * one reading of the clock, and the user can set the clock back.
     */
    private fun nextFillAt(now: Instant): Instant {
        lastFillAt = maxOf(now, lastFillAt + 1.milliseconds)
        return lastFillAt
    }

    private fun save(order: Order, newFills: List<RemoteFill>, report: (MarketUpdate) -> Unit) {
        val id = order.clientOrderId
        val remote = RemoteOrder(
            clientOrderId = id,
            code = order.code,
            side = order.side,
            limitPrice = order.limitPrice,
            lots = order.lots,
            state = order.state,
            reason = null,
            // A new list that nobody can change, because reports and answers share it.
            fills = Collections.unmodifiableList(known[id]?.fills.orEmpty() + newFills),
        )
        known[id] = remote
        if (order.state.isFinal) open -= id else open[id] = order
        report(MarketUpdate.OrderChanged(remote))
    }

    private companion object {
        val LEAST_LOTS = Lots(1)

        val MOST_LOTS = Lots(50_000)
    }
}
