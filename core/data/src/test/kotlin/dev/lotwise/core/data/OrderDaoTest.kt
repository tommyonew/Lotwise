package dev.lotwise.core.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room3.withWriteTransaction
import app.cash.turbine.test
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Position
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import java.util.concurrent.CyclicBarrier
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/**
 * The orders, their fills and the account that comes from them, on both kinds of database. In a
 * file, SQLite reads while it writes. In memory, it has a single connection for both.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class OrderDaoTest(@Suppress("unused") kind: String, name: String?) {
    private val database = openDatabase(name)
    private val dao = database.orders

    @After
    fun close() = database.close()

    @Test
    fun `an order and its fills give the right account`() = runTest {
        // 1 lot at 995 has the value 99,500 and the fee 149 (149.25), so it costs 99,649.
        // With 2 lots at 985, the value is 296,500 and the fee 445 (444.75): 296,945 in all.
        // The session ended before the 4th lot, but the 3 lots stay.
        dao.insert(orderRow("buy", OrderState.Expired, lots = 4))
        dao.insertFills(listOf(fillRow("buy", 1, lots = 1, price = 995)))
        dao.insertFills(listOf(fillRow("buy", 2, lots = 2, price = 985)))

        // 1 of the 3 lots removes 296,945 / 3 = 98,981.67, so 98,982 of the basis. 197,963 remain.
        // It brings in 110,500 minus the fee 276 (276.25) = 110,224. The profit is 11,242.
        dao.insert(orderRow("sell", OrderState.Partial, lots = 2, side = Side.Sell, limit = 1_100))
        dao.insertFills(listOf(fillRow("sell", 1, lots = 1, price = 1_105)))

        // The example of SPEC.md §4.3: 4 of 10 lots cost 398,597, and the others hold 600,900.
        dao.insert(orderRow("open", OrderState.Partial, lots = 10, code = OTHER_CODE))
        dao.insertFills(listOf(fillRow("open", 1, lots = 4, price = 995)))

        // These two change nothing.
        dao.insert(orderRow("cancelled", OrderState.Cancelled, lots = 900))
        val refused = RejectReason.OutsideLimits
        dao.insert(orderRow("rejected", OrderState.Rejected, lots = 900, reason = refused))

        val stored = dao.read()
        val account = stored.toAccount()

        // 100,000,000 - 296,945 + 110,224 - 398,597
        assertEquals(Rupiah(99_414_682), account.cash)
        assertEquals(Rupiah(600_900), account.heldCash)
        assertEquals(Rupiah(11_242), account.realisedProfit)
        assertEquals(
            listOf(
                Position(CODE, Lots(2), basis = Rupiah(197_963), heldLots = Lots(1)),
                Position(OTHER_CODE, Lots(4), basis = Rupiah(398_597), heldLots = Lots(0)),
            ),
            account.positions,
        )
        assertEquals(
            listOf(
                "buy" to (Lots(3) to Rupiah(296_500)),
                "sell" to (Lots(1) to Rupiah(110_500)),
                "open" to (Lots(4) to Rupiah(398_000)),
                "cancelled" to (Lots(0) to Rupiah(0)),
                "rejected" to (Lots(0) to Rupiah(0)),
            ),
            stored.toOrders().map { it.clientOrderId.value to (it.filledLots to it.filledValue) },
        )
    }

    @Test
    fun `the same fill again changes nothing, and a new one next to it is added`() = runTest {
        val first = fillRow("buy", 1, lots = 1, price = 995)
        val second = fillRow("buy", 2, lots = 1, price = 990)
        dao.insert(orderRow("buy", OrderState.Partial, lots = 4))
        dao.insertFills(listOf(first))

        dao.insertFills(listOf(first))
        assertEquals(listOf(first), dao.read().fills)

        // The number of the fill decides. What is stored under it never changes.
        dao.insertFills(listOf(first.copy(price = second.price), second))
        assertEquals(listOf(first, second), dao.read().fills)
    }

    @Test
    fun `fills count in the order in which they were inserted`() = runTest {
        // The clock was set back between the two, so by time and by id the sell comes first. There
        // was nothing to sell then, and the account would throw.
        val buy = fillRow("b", 1, lots = 1, price = 1_000, at = NOON)
        val sell = fillRow("a", 1, lots = 1, price = 1_100, at = NOON - 1.hours)
        dao.insert(orderRow("b", OrderState.Filled, lots = 1))
        dao.insert(orderRow("a", OrderState.Filled, lots = 1, side = Side.Sell))
        dao.insertFills(listOf(buy, sell))
        assertEquals(listOf(buy, sell), dao.read().fills)

        // Net 110,000 - 275, minus the cost 100,000 + 150. The buy again does not move it.
        dao.insertFills(listOf(buy))
        assertEquals(Rupiah(9_575), dao.read().toAccount().realisedProfit)
    }

    @Test
    fun `a fill without its order and a second order with the same id are errors`() = runTest {
        val order = orderRow("buy", OrderState.Open, lots = 1)
        dao.insert(order)

        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { dao.insertFills(listOf(fillRow("nobody", 1, lots = 1, price = 1_000))) }
        }
        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { dao.insert(order.copy(state = OrderState.Sending)) }
        }
        assertEquals(OrdersAndFills(listOf(order), emptyList()), dao.read())
    }

    @Test
    fun `a collector sees the orders before and after a write, and nothing in between`() = runTest {
        val order = orderRow("buy", OrderState.Sending, lots = 3)
        val partial = order.copy(state = OrderState.Partial)
        dao.insert(order)

        dao.observe().map { it.toOrders().single() }.test {
            assertEquals(OrderState.Sending, awaitItem().state)

            // The exchange accepts the order, so there is no fill.
            dao.update(order.copy(state = OrderState.Open))
            assertEquals(OrderState.Open, awaitItem().state)

            database.withWriteTransaction {
                dao.update(partial)
                dao.insertFills(listOf(fillRow("buy", 1, lots = 1, price = 995)))
            }
            assertEquals(Lots(1), awaitItem().filledLots)

            // The second fill does not change the row of the order.
            dao.insertFills(listOf(fillRow("buy", 2, lots = 1, price = 990)))
            assertEquals(Lots(2), awaitItem().filledLots)
            expectNoEvents()
        }
    }

    @Test
    fun `reading next to a writer gives orders and fills of one moment`() = runTest {
        val ids = List(50) { "buy-$it" }
        ids.forEach { dao.insert(orderRow(it, OrderState.Open, lots = 1)) }

        val writer = launch(Dispatchers.IO) {
            for (id in ids) {
                database.withWriteTransaction {
                    dao.update(orderRow(id, OrderState.Filled, lots = 1))
                    dao.insertFills(listOf(fillRow(id, 1, lots = 1, price = 995)))
                }
            }
        }
        // An order that does not fit its fills makes either of them throw.
        launch(Dispatchers.IO) {
            dao.observe().first { stored ->
                stored.toOrders().all { it.state == OrderState.Filled }
            }
        }
        while (writer.isActive) dao.read().toAccount()
    }

    @Test
    fun `of two orders at once for 60 percent of the cash each, one is accepted`() = runTest {
        repeat(20) { round ->
            val start = CyclicBarrier(2)
            val accepted = List(2) {
                async(Dispatchers.IO) {
                    start.await()
                    place(orderRow("$round-$it", OrderState.Sending, lots = 600))
                }
            }.awaitAll()
            assertEquals(1, accepted.count { it })

            // The next round has all of the cash again.
            dao.update(dao.read().orders.last().copy(state = OrderState.Cancelled))
        }
    }

    /** What SPEC.md §6 says about a new order. 600 lots at 1,000 cost 60,000,000 + 90,000. */
    private suspend fun place(order: OrderRow): Boolean = database.withWriteTransaction {
        val isAffordable = Rupiah(60_090_000) <= dao.read().toAccount().availableCash
        if (isAffordable) dao.insert(order)
        isAffordable
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun kinds() = listOf(arrayOf("in memory", null), arrayOf("in a file", "test.db"))
    }
}
