package dev.lotwise.core.data

import app.cash.turbine.test
import dev.lotwise.core.data.FakeOrderRepository.Amended
import dev.lotwise.core.data.FakeOrderRepository.Placed
import dev.lotwise.core.model.Fill
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The fake for the tests of the features. */
class FakeOrderRepositoryTest {
    private val fake = FakeOrderRepository()

    @Test
    fun `it is loading until the test sets the orders, and the account fits them`() = runTest {
        // The example of SPEC.md §4.3: 4 of 10 lots at 995 cost 398,597, and the others hold 600,900.
        val order = Order(
            orderId("a"),
            CODE,
            Side.Buy,
            Price(1_000),
            Lots(10),
            Lots(4),
            Rupiah(398_000),
            OrderState.Partial,
        )
        val placed = PlacedOrder(order, NOON, rejectReason = null)

        fake.ordersAndAccount.test {
            expectNoEvents()

            fake.setOrders(emptyList())
            assertEquals(Rupiah(100_000_000), awaitItem().account.availableCash)

            fake.setOrders(listOf(placed), listOf(Fill(order.clientOrderId, Price(995), Lots(4))))
            val now = awaitItem()
            assertEquals(listOf(placed), now.orders)
            assertEquals(Rupiah(99_601_403), now.account.cash)
            assertEquals(Rupiah(600_900), now.account.heldCash)
        }
    }

    @Test
    fun `it remembers every request and gives the answers of the test`() = runTest {
        val id = orderId("a")
        assertEquals(OrderAnswer.Accepted, fake.place(id, buy(995, 10)))
        assertEquals(OrderAnswer.Accepted, fake.amend(id, terms(995, 10), 990, Lots(9)))
        assertEquals(OrderAnswer.Accepted, fake.cancel(id))

        fake.onPlace = { OrderAnswer.NoConnection }
        fake.onAmend = { OrderAnswer.FilledMeanwhile }
        fake.onCancel = { OrderAnswer.NotOpen }
        assertEquals(OrderAnswer.NoConnection, fake.place(id, buy(1, 0)))
        assertEquals(OrderAnswer.FilledMeanwhile, fake.amend(id, terms(990, 9), 1, Lots(0)))
        assertEquals(OrderAnswer.NotOpen, fake.cancel(id))

        assertEquals(listOf(Placed(id, buy(995, 10)), Placed(id, buy(1, 0))), fake.placed)
        val amended = listOf(
            Amended(id, terms(995, 10), 990, Lots(9)),
            Amended(id, terms(990, 9), 1, Lots(0)),
        )
        assertEquals(amended, fake.amended)
        assertEquals(listOf(id, id), fake.cancelled)
    }
}
