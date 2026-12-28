package dev.lotwise.core.data

import dev.lotwise.core.model.Account
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Fill
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

/**
 * Orders and answers that a test sets. It starts as still loading, and accepts every request.
 *
 * It only remembers the requests. Neither do they change the orders, nor does it notice an id that
 * is placed twice.
 */
class FakeOrderRepository : OrderRepository {
    private val state = MutableStateFlow<OrdersAndAccount?>(null)

    override val ordersAndAccount: Flow<OrdersAndAccount> = state.filterNotNull()

    // What the next requests answer. A test can also wait in there, and then the request is still on
    // its way.

    var onPlace: suspend () -> OrderAnswer.ToPlace = { OrderAnswer.Accepted }

    var onAmend: suspend () -> OrderAnswer.ToAmend = { OrderAnswer.Accepted }

    var onCancel: suspend () -> OrderAnswer.ToCancel = { OrderAnswer.Accepted }

    private val mutablePlaced = mutableListOf<Placed>()

    private val mutableAmended = mutableListOf<Amended>()

    private val mutableCancelled = mutableListOf<ClientOrderId>()

    /** Every call of [place], from the first to the last, whatever the answer was. */
    val placed: List<Placed> get() = mutablePlaced.toList()

    val amended: List<Amended> get() = mutableAmended.toList()

    val cancelled: List<ClientOrderId> get() = mutableCancelled.toList()

    /**
     * Sets the [orders], from the newest to the oldest, with the account that they make. The [fills]
     * are those of the orders, from the first to the last. Throws when they do not fit each other.
     */
    fun setOrders(orders: List<PlacedOrder>, fills: List<Fill> = emptyList()) {
        val account = Account.of(orders.map { it.order }, fills)
        state.value = OrdersAndAccount(orders.toImmutableList(), account)
    }

    override suspend fun place(id: ClientOrderId, draft: OrderDraft.New): OrderAnswer.ToPlace {
        mutablePlaced += Placed(id, draft)
        return onPlace()
    }

    override suspend fun amend(
        id: ClientOrderId,
        shown: OrderTerms,
        price: Int,
        lots: Lots,
    ): OrderAnswer.ToAmend {
        mutableAmended += Amended(id, shown, price, lots)
        return onAmend()
    }

    override suspend fun cancel(id: ClientOrderId): OrderAnswer.ToCancel {
        mutableCancelled += id
        return onCancel()
    }

    /** Does nothing until it is cancelled, because no feature calls it. */
    override suspend fun applyOrderEvents() = awaitCancellation()

    data class Placed(val id: ClientOrderId, val draft: OrderDraft.New)

    data class Amended(
        val id: ClientOrderId,
        val shown: OrderTerms,
        val price: Int,
        val lots: Lots,
    )
}
