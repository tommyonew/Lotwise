package dev.lotwise.core.data

import androidx.room3.withWriteTransaction
import dev.lotwise.core.data.ConnectionUpdate.Event
import dev.lotwise.core.data.OrderAnswer.Accepted
import dev.lotwise.core.data.OrderAnswer.NoConnection
import dev.lotwise.core.data.OrderAnswer.NotOpen
import dev.lotwise.core.data.OrderAnswer.Problems
import dev.lotwise.core.data.OrderAnswer.Refused
import dev.lotwise.core.data.OrderAnswer.Unknown
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.LinkDown
import dev.lotwise.core.exchange.MarketEvent.OrderChanged
import dev.lotwise.core.exchange.MarketEvent.Snapshot
import dev.lotwise.core.exchange.OrderRequest
import dev.lotwise.core.exchange.RemoteOrder
import dev.lotwise.core.exchange.SubmitResult
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.model.checkOrder
import kotlin.time.Clock
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The [OrderRepository] on the [database] and the [connection] to the exchange. The [client] is the
 * one of the connection.
 *
 * What is stored can be older than what the exchange knows, but it never holds less cash or fewer
 * lots than the exchange can still use. So the account can always be computed. This rests on:
 *
 * - Everything that changes an order has the [lock] from its first read to its last write.
 * - The price and the lots come only from [place] and from an amend that the exchange has accepted.
 * - An order becomes final only together with all of its fills.
 *
 * The requests run in [scope], and a request that throws must not end it. The account for the
 * collectors is computed in [computation].
 */
internal class DefaultOrderRepository(
    private val connection: ExchangeConnection,
    private val client: ExchangeClient,
    private val database: LotwiseDatabase,
    private val clock: Clock,
    private val scope: CoroutineScope,
    computation: CoroutineDispatcher,
) : OrderRepository {
    private val dao = database.orders

    private val lock = Mutex()

    /**
     * The orders with an amend of which the result is not known or not stored. At the exchange they
     * can hold more than what is stored here. It is used only inside the [lock]. It does not have to
     * survive the process, because the exchange does not either.
     */
    private val unclear = mutableSetOf<ClientOrderId>()

    override val ordersAndAccount: Flow<OrdersAndAccount> =
        dao.observe().map { it.toOrdersAndAccount() }.flowOn(computation)

    override suspend fun place(id: ClientOrderId, draft: OrderDraft.New): OrderAnswer.ToPlace =
        request {
            // The transaction ends before the exchange is asked, because it must not wait for it.
            database.withWriteTransaction { checkAndInsert(id, draft) } ?: submit(id, draft)
        }

    /** Stores a new order as on its way. If it must not be sent, returns the answer instead. */
    private suspend fun checkAndInsert(
        id: ClientOrderId,
        draft: OrderDraft.New,
    ): OrderAnswer.ToPlace? {
        dao.find(id)?.let { return it.firstAnswer() }
        val market = knownMarket() ?: return NoConnection
        val problems = checkOrder(draft, dao.read().toAccount(), market.limitsOf(draft.code))
        if (problems.isNotEmpty()) return Problems(problems.toImmutableList())

        dao.insert(
            OrderRow(
                clientOrderId = id,
                code = draft.code,
                side = draft.side,
                limitPrice = Price(draft.price),
                lots = draft.lots,
                state = OrderState.Sending,
                reason = null,
                createdAt = clock.now(),
                sessionId = market.sessionId,
            ),
        )
        return null
    }

    private suspend fun submit(id: ClientOrderId, draft: OrderDraft.New): OrderAnswer.ToPlace {
        val order = OrderRequest(id, draft.code, draft.side, Price(draft.price), draft.lots)
        val result = try {
            client.submit(order)
        } catch (_: LinkDown) {
            return Unknown
        }
        return when (result) {
            SubmitResult.Accepted -> {
                dao.setState(id, OrderState.Open, reason = null)
                Accepted
            }

            is SubmitResult.Refused -> {
                val reason = result.reason.toRejectReason()
                dao.setState(id, OrderState.Rejected, reason)
                Refused(reason)
            }
        }
    }

    override suspend fun amend(id: ClientOrderId, price: Int, lots: Lots): OrderAnswer.ToAmend =
        request {
            val stored = dao.read()
            val order = stored.toOrders().find { it.clientOrderId == id } ?: throw noOrder(id)
            if (!order.state.isAtExchange) return@request NotOpen
            val market = knownMarket() ?: return@request NoConnection
            val draft = OrderDraft.Amend(order, price, lots)
            val problems = checkOrder(draft, stored.toAccount(), market.limitsOf(order.code))
            if (problems.isNotEmpty()) return@request Problems(problems.toImmutableList())

            // It stays there when anything below fails, also the write of an accepted amend.
            unclear += id
            val result = try {
                client.amend(id, order.filledLots, Price(price), lots)
            } catch (_: LinkDown) {
                return@request Unknown
            }
            val answer = when (result) {
                SubmitResult.Accepted -> {
                    // Not before the answer: until then a fill at the old price can still come.
                    dao.setPriceAndLots(id, Price(price), lots)
                    Accepted
                }

                is SubmitResult.Refused -> result.reason.toAmendAnswer()
            }
            unclear -= id
            answer
        }

    override suspend fun cancel(id: ClientOrderId): OrderAnswer.ToCancel = request {
        val order = dao.find(id) ?: throw noOrder(id)
        if (!order.state.isAtExchange) return@request NotOpen
        val result = try {
            client.cancel(id)
        } catch (_: LinkDown) {
            return@request Unknown
        }
        when (result) {
            // Nothing is stored here. There can be a fill that the app does not know yet, and the
            // cash for it would look free. The event brings the end together with all fills.
            SubmitResult.Accepted -> Accepted

            // The only reasons are that the exchange has ended the order or does not have it.
            is SubmitResult.Refused -> NotOpen
        }
    }

    override suspend fun applyOrderEvents() {
        connection.updates.collect { update ->
            val event = (update as? Event)?.event
            if (event is OrderChanged) lock.withLock { apply(event.order) }
        }
    }

    /** Stores what an event says. It has all fills so far, but it can be older than the rows. */
    private suspend fun apply(remote: RemoteOrder) {
        val id = remote.clientOrderId
        database.withWriteTransaction {
            val stored = checkNotNull(dao.find(id)) { "The exchange has an unknown order: $remote" }
            if (stored.state.isFinal) return@withWriteTransaction
            // From after an unclear amend, so the fills may not fit what is stored. Those from before
            // it do, and they must not wait: the profit of a sell depends on the buys before it.
            val isAmended = remote.limitPrice != stored.limitPrice || remote.lots != stored.lots
            if (id in unclear && isAmended) return@withWriteTransaction

            dao.insertFills(remote.fills.map { FillRow(id, it.fillNo, it.price, it.lots, it.at) })
            // An old event does not know the fills that are stored already.
            val isOld = remote.state == OrderState.Open && stored.state == OrderState.Partial
            if (!isOld) dao.setState(id, remote.state, remote.reason?.toRejectReason())
        }
    }

    /** Runs [block] when no other request and no event is at work, and always to its end. */
    private suspend fun <T> request(block: suspend () -> T): T =
        // If the caller could cancel it, an amend could be accepted and never stored.
        scope.async { lock.withLock { block() } }.await()

    /**
     * What the exchange said last, or null when that is not enough for a check: before the first
     * snapshot, and while the hold of an order is not known.
     */
    private fun knownMarket(): Snapshot? = connection.lastSnapshot.takeIf { unclear.isEmpty() }
}

private fun OrdersAndFills.toOrdersAndAccount() = OrdersAndAccount(
    orders = orders.zip(toOrders()) { row, order -> PlacedOrder(order, row.createdAt, row.reason) }
        .asReversed()
        .toImmutableList(),
    account = toAccount(),
)

/** What the user got to know, or would have, when this order was sent. */
private fun OrderRow.firstAnswer(): OrderAnswer.ToPlace = when {
    reason != null -> Refused(reason)
    state == OrderState.Sending -> Unknown
    else -> Accepted
}

private fun Snapshot.limitsOf(code: StockCode): DailyLimits {
    val stock = requireNotNull(stocks[code]) { "There is no stock $code" }
    return DailyLimits(stock.quote.reference)
}

private fun noOrder(id: ClientOrderId) = IllegalArgumentException("There is no order $id")
