package dev.lotwise.core.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Update
import androidx.room3.withReadTransaction
import dev.lotwise.core.model.Account
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Fill
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.times
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** All orders and all fills at one moment, each in the order in which they were inserted. */
internal data class OrdersAndFills(val orders: List<OrderRow>, val fills: List<FillRow>) {
    /** The orders with what is filled of them. Throws when a state does not fit the fills. */
    fun toOrders(): List<Order> {
        val fillsOf = fills.groupBy { it.clientOrderId }
        return orders.map { it.toOrder(fillsOf[it.clientOrderId].orEmpty()) }
    }

    /** The account after all of the fills. Throws when that cannot have happened. */
    fun toAccount(): Account =
        Account.of(toOrders(), fills.map { Fill(it.clientOrderId, it.price, it.lots) })
}

private fun OrderRow.toOrder(fills: List<FillRow>) = Order(
    clientOrderId = clientOrderId,
    code = code,
    side = side,
    limitPrice = limitPrice,
    lots = lots,
    filledLots = fills.fold(Lots(0)) { sum, fill -> sum + fill.lots },
    filledValue = fills.fold(Rupiah(0)) { sum, fill -> sum + fill.price * fill.lots },
    state = state,
)

/**
 * The orders and their fills.
 *
 * A caller whose write depends on what it has read does both inside one
 * `database.withWriteTransaction`. These run one after the other, so nobody else writes in between.
 * It must not wait for the exchange in there, because Room blocks a thread until the transaction
 * ends.
 */
@Dao
internal abstract class OrderDao(private val database: LotwiseDatabase) {
    /** Throws for an id that is there already. */
    @Insert
    abstract suspend fun insert(order: OrderRow)

    /** The order without its fills, or null when there is none with this [id]. */
    @Query("SELECT * FROM orders WHERE clientOrderId = :id")
    abstract suspend fun find(id: ClientOrderId): OrderRow?

    /** Changes only the state. The [reason] must be there for a rejected order, and only then. */
    @Query("UPDATE orders SET state = :state, reason = :reason WHERE clientOrderId = :id")
    abstract suspend fun setState(id: ClientOrderId, state: OrderState, reason: RejectReason?)

    /** Changes only these two, which are what an amend can change. */
    @Query("UPDATE orders SET limitPrice = :price, lots = :lots WHERE clientOrderId = :id")
    abstract suspend fun setPriceAndLots(id: ClientOrderId, price: Price, lots: Lots)

    /** Replaces the row with the same id. Changes nothing when there is none. */
    @Update
    abstract suspend fun update(order: OrderRow)

    /**
     * Adds the [fills] in this order, which must be the one in which they happened. A fill whose
     * number is there already changes nothing. Throws when the order of a fill is not there.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertFills(fills: List<FillRow>)

    // Without the transaction, a write between the two queries would show an order that does not fit
    // its fills.
    suspend fun read(): OrdersAndFills =
        database.withReadTransaction { OrdersAndFills(orderRows(), fillRows()) }

    /**
     * What [read] gives now, and again after a write to one of the two tables. For writes that
     * follow each other quickly, it can be there only once.
     */
    fun observe(): Flow<OrdersAndFills> =
        database.invalidationTracker.createFlow("orders", "fills").map { read() }

    @Query("SELECT * FROM orders ORDER BY rowid")
    protected abstract suspend fun orderRows(): List<OrderRow>

    // Not by time: the phone's clock can be set back, and then a sell would come before its buy.
    // SQLite gives a new row a higher rowid than every row that is there, so this is the order of
    // the inserts. Two things could break it, and nothing here does them: VACUUM can number the
    // rows again, and a migration can copy the table in another order.
    @Query("SELECT * FROM fills ORDER BY rowid")
    protected abstract suspend fun fillRows(): List<FillRow>
}
