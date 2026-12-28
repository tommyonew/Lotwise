package dev.lotwise.core.data

import dev.lotwise.core.model.Account
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.model.Price
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.Flow

/** An [order] of the user as it is now. Only a rejected one has a [rejectReason]. */
data class PlacedOrder(val order: Order, val createdAt: Instant, val rejectReason: RejectReason?)

/** All [orders], from the newest to the oldest, and the [account] that they make at that moment. */
data class OrdersAndAccount(val orders: ImmutableList<PlacedOrder>, val account: Account)

/** What an amend can change of an order: its limit [price] and its total [lots]. */
data class OrderTerms(val price: Price, val lots: Lots)

/** The terms that this order has now. */
val Order.terms: OrderTerms get() = OrderTerms(limitPrice, lots)

/** What became of a request of the user. */
sealed interface OrderAnswer {
    /** An answer to [OrderRepository.place]. */
    sealed interface ToPlace : OrderAnswer

    /** An answer to [OrderRepository.amend]. */
    sealed interface ToAmend : OrderAnswer

    /** An answer to [OrderRepository.cancel]. */
    sealed interface ToCancel : OrderAnswer

    /**
     * The exchange has the request. What follows from it, like a fill or the end of a cancelled
     * order, comes a moment later with [OrderRepository.ordersAndAccount].
     */
    data object Accepted : ToPlace, ToAmend, ToCancel

    /** The order check found these [problems], at least one. Nothing was sent or stored. */
    data class Problems(val problems: ImmutableList<OrderProblem>) :
        ToPlace,
        ToAmend

    /**
     * The exchange refused it. A new order is now a rejected one with this [reason]. After an amend,
     * the order is as it was before.
     */
    data class Refused(val reason: RejectReason) :
        ToPlace,
        ToAmend

    /**
     * The order has filled further than the app knew, so the exchange refused the amend. The new
     * fill comes with [OrderRepository.ordersAndAccount]. Then the user can try again.
     */
    data object FilledMeanwhile : ToAmend

    /**
     * The order has other terms than the user has seen, so nothing was sent or stored. [now] is what
     * it has. That can be here before [OrderRepository.ordersAndAccount] brings it.
     */
    data class ChangedMeanwhile(val now: OrderTerms) : ToAmend

    /** The order is still on its way to the exchange, or it can never change again. */
    data object NotOpen : ToAmend, ToCancel

    /**
     * It was sent, but the answer got lost. Nobody knows yet whether the exchange has it. After the
     * next connection, [OrderRepository.ordersAndAccount] shows what became of it. A new order that
     * never arrived is then rejected as [RejectReason.NeverReceived], and it is not sent again.
     */
    data object Unknown : ToPlace, ToAmend, ToCancel

    /**
     * This request was neither sent nor stored, because something is not known without a connection:
     * the daily limits before the very first one, or what an earlier amend did whose answer got lost
     * or could not be stored. With a connection, the app finds that out by itself.
     */
    data object NoConnection : ToPlace, ToAmend
}

/**
 * The orders of the user and the account that comes from them (SPEC.md §6).
 *
 * A request that has begun runs to its end, also when its caller is cancelled. All requests run one
 * after the other, so two of them can never spend the same cash or the same lots.
 */
interface OrderRepository {
    /**
     * Brings the state of now, and a new one after every change. The work for it is not done where
     * the collector runs, which can be the main thread.
     */
    val ordersAndAccount: Flow<OrdersAndAccount>

    /**
     * Checks a new order, stores it and sends it. An [id] that is stored already sends nothing and
     * stores nothing, whatever the [draft] says. Its answer is what is known of the first order.
     *
     * Throws [IllegalArgumentException] for a stock that the exchange does not have.
     */
    suspend fun place(id: ClientOrderId, draft: OrderDraft.New): OrderAnswer.ToPlace

    /**
     * Checks a new [price] and new total [lots] for an open order, and sends them. The user has decided
     * on them with the [shown] terms in view. When the order has others by now, nothing is sent.
     *
     * Throws [IllegalArgumentException] when there is no order with this [id].
     */
    suspend fun amend(
        id: ClientOrderId,
        shown: OrderTerms,
        price: Int,
        lots: Lots,
    ): OrderAnswer.ToAmend

    /**
     * Asks the exchange to end an open order. Its cash or lots are free as soon as
     * [ordersAndAccount] shows it as cancelled, and not with the answer.
     *
     * Throws [IllegalArgumentException] when there is no order with this [id].
     */
    suspend fun cancel(id: ClientOrderId): OrderAnswer.ToCancel

    /**
     * Stores what the exchange tells about the orders, until the caller is cancelled. When it starts
     * and after every new connection, it first asks for all orders that are not final. So it also
     * brings what happened in the meantime, and ends the orders that this exchange does not have.
     *
     * It keeps the connection open, so it should run only while the app is visible.
     */
    suspend fun applyOrderEvents()
}
