package dev.lotwise.core.data

import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

@Suppress("UnusedPrivateProperty", "unused")
internal class DefaultOrderRepository(
    private val connection: ExchangeConnection,
    private val client: ExchangeClient,
    private val database: LotwiseDatabase,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val computation: CoroutineDispatcher,
) : OrderRepository {
    override val ordersAndAccount: Flow<OrdersAndAccount> get() = TODO()

    override suspend fun place(id: ClientOrderId, draft: OrderDraft.New): OrderAnswer.ToPlace =
        TODO()

    override suspend fun amend(id: ClientOrderId, price: Int, lots: Lots): OrderAnswer.ToAmend =
        TODO()

    override suspend fun cancel(id: ClientOrderId): OrderAnswer.ToCancel = TODO()

    override suspend fun applyOrderEvents(): Unit = TODO()
}
