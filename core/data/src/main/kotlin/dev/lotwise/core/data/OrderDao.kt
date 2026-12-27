package dev.lotwise.core.data

import dev.lotwise.core.model.Account
import dev.lotwise.core.model.Order
import kotlinx.coroutines.flow.Flow

internal data class OrdersAndFills(val orders: List<OrderRow>, val fills: List<FillRow>) {
    fun toOrders(): List<Order> = TODO()

    fun toAccount(): Account = TODO()
}

internal class OrderDao {
    suspend fun insert(order: OrderRow): Unit = TODO()

    suspend fun update(order: OrderRow): Unit = TODO()

    suspend fun insertFills(fills: List<FillRow>): Unit = TODO()

    suspend fun read(): OrdersAndFills = TODO()

    fun observe(): Flow<OrdersAndFills> = TODO()
}
