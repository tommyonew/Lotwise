package dev.lotwise.core.data

import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Fill
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import kotlinx.coroutines.flow.Flow

class FakeOrderRepository : OrderRepository {
    override val ordersAndAccount: Flow<OrdersAndAccount> get() = TODO()

    var onPlace: suspend () -> OrderAnswer.ToPlace = { OrderAnswer.Accepted }

    var onAmend: suspend () -> OrderAnswer.ToAmend = { OrderAnswer.Accepted }

    var onCancel: suspend () -> OrderAnswer.ToCancel = { OrderAnswer.Accepted }

    val placed: List<Placed> get() = TODO()

    val amended: List<Amended> get() = TODO()

    val cancelled: List<ClientOrderId> get() = TODO()

    @Suppress("UNUSED_PARAMETER")
    fun setOrders(orders: List<PlacedOrder>, fills: List<Fill> = emptyList()): Unit = TODO()

    override suspend fun place(id: ClientOrderId, draft: OrderDraft.New): OrderAnswer.ToPlace =
        TODO()

    override suspend fun amend(id: ClientOrderId, price: Int, lots: Lots): OrderAnswer.ToAmend =
        TODO()

    override suspend fun cancel(id: ClientOrderId): OrderAnswer.ToCancel = TODO()

    override suspend fun applyOrderEvents(): Unit = TODO()

    data class Placed(val id: ClientOrderId, val draft: OrderDraft.New)

    data class Amended(val id: ClientOrderId, val price: Int, val lots: Lots)
}
