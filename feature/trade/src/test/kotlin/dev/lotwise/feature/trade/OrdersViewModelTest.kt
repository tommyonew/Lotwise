package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState.Cancelled
import dev.lotwise.core.model.OrderState.Expired
import dev.lotwise.core.model.OrderState.Filled
import dev.lotwise.core.model.OrderState.Partial
import dev.lotwise.core.model.OrderState.Rejected
import dev.lotwise.core.model.OrderState.Sending
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Which orders are in which tab, and what happens when the user cancels one. */
@OptIn(ExperimentalCoroutinesApi::class)
class OrdersViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val orders = FakeOrderRepository()
    private val savedState = SavedStateHandle()
    private val viewModel by lazy { OrdersViewModel(savedState, orders) }
    private val a = ClientOrderId("A")
    private val b = ClientOrderId("B")

    @Test
    fun `Open has all orders that are not final, and History the others, both in their order`() =
        ordersTest {
            // Someone has set the clock of the phone back, so the times are not in that order.
            orders.setWithTimes(
                at(3) to buy("expired", Expired, filled = 4),
                at(9) to buy("sending", Sending),
                at(1) to buy("filled", Filled),
                at(8) to buy("open"),
                at(7) to buy("rejected", Rejected),
                at(2) to buy("partial", Partial),
                at(5) to buy("cancelled", Cancelled),
            )

            assertEquals(listOf("partial", "open", "sending"), state.open.ids())
            assertEquals(listOf("cancelled", "rejected", "filled", "expired"), state.history.ids())
        }

    @Test
    fun `quick taps send one request, and the order is being cancelled until it is final`() =
        ordersTest {
            val answer = CompletableDeferred<OrderAnswer.ToCancel>()
            orders.onCancel = { answer.await() }
            orders.set(buy("A"))

            viewModel.askToCancel(a)
            assertEquals("A", state.asked?.id)
            assertEquals(emptyList<ClientOrderId>(), orders.cancelled)

            viewModel.cancelOrder(a)
            viewModel.cancelOrder(a)
            // The button in the row is still there for a moment.
            viewModel.askToCancel(a)
            viewModel.cancelOrder(a)
            assertNull(state.asked)
            assertEquals(listOf(a), orders.cancelled)
            assertEquals(CancelTry.OnItsWay, state.open.single().cancel)

            answer.complete(OrderAnswer.Accepted)
            assertEquals(CancelTry.OnItsWay, state.open.single().cancel)
            orders.set(buy("A", Partial))
            assertEquals(CancelTry.OnItsWay, state.open.single().cancel)

            orders.set(buy("A", Cancelled, filled = 4))
            assertNull(state.history.single().cancel)
        }

    @Test
    fun `each order has its own answer, which stays until the next try or the end of the order`() =
        ordersTest {
            val answers = mapOf(
                a to CompletableDeferred<OrderAnswer.ToCancel>(),
                b to CompletableDeferred(),
            )
            orders.onCancel = { answers.getValue(orders.cancelled.last()).await() }
            orders.set(buy("A"), buy("B"))
            cancel(a)
            cancel(b)
            assertTries(CancelTry.OnItsWay, CancelTry.OnItsWay)

            answers.getValue(b).complete(OrderAnswer.Unknown)
            assertTries(CancelTry.OnItsWay, CancelTry.NoAnswer)
            answers.getValue(a).complete(OrderAnswer.NotOpen)
            assertTries(CancelTry.NotOpen, CancelTry.NoAnswer)

            // Nothing of this ends a message.
            orders.set(buy("A", Partial), buy("B"))
            viewModel.chooseTab(OrdersTab.History)
            viewModel.chooseTab(OrdersTab.Open)
            viewModel.askToCancel(b)
            viewModel.keepOrder()
            assertTries(CancelTry.NotOpen, CancelTry.NoAnswer)

            orders.onCancel = { awaitCancellation() }
            cancel(b)
            assertTries(CancelTry.NotOpen, CancelTry.OnItsWay)
            orders.set(buy("A", Filled), buy("B"))
            assertNull(state.history.single().cancel)
        }

    @Test
    fun `the question shows the order as it is now, and ends with the order`() = ordersTest {
        orders.set(buy("A"), buy("B"))
        viewModel.askToCancel(a)
        assertEquals(Lots(0), state.asked?.order?.filledLots)

        orders.set(buy("A", Partial), buy("B"))
        assertEquals(Lots(4), state.asked?.order?.filledLots)

        orders.set(buy("A", Filled), buy("B"))
        assertNull(state.asked)
        assertEquals(emptyList<ClientOrderId>(), orders.cancelled)
    }

    @Test
    fun `the tab and the question survive the process, but not a request or its answer`() =
        ordersTest {
            orders.set(buy("A"), buy("B"))
            orders.onCancel = { OrderAnswer.Unknown }
            cancel(a)
            orders.onCancel = { awaitCancellation() }
            cancel(b)
            assertTries(CancelTry.NoAnswer, CancelTry.OnItsWay)
            // The question that the user has answered does not come back.
            assertNull(restored().asked)

            viewModel.chooseTab(OrdersTab.History)
            viewModel.askToCancel(a)
            val restored = restored()
            assertEquals(OrdersTab.History, restored.tab)
            assertEquals("A", restored.asked?.id)
            assertEquals(listOf(null, null), restored.open.map { it.cancel })

            viewModel.keepOrder()
            assertNull(restored().asked)
        }

    private val OrderRow.id get() = order.clientOrderId.value

    private fun List<OrderRow>.ids() = map { it.id }

    private fun at(second: Long) = Instant.fromEpochSeconds(second)

    private fun ordersTest(block: ShownOrders.() -> Unit) = runTest {
        ShownOrders(viewModel, this).block()
    }

    /** The orders on the screen. What it shows is read after everything before has been done. */
    private inner class ShownOrders(
        private val shown: OrdersViewModel,
        private val test: TestScope,
    ) {
        init {
            test.backgroundScope.launch { shown.uiState.collect {} }
        }

        val state: OrdersUiState.Loaded
            get() {
                test.runCurrent()
                return shown.uiState.value as OrdersUiState.Loaded
            }

        fun cancel(id: ClientOrderId) {
            viewModel.askToCancel(id)
            viewModel.cancelOrder(id)
            test.runCurrent()
        }

        /** What the screen shows in a new process. */
        fun restored() = ShownOrders(OrdersViewModel(savedState.restored(), orders), test).state

        /** What became of the last try for the order A, and for B. */
        fun assertTries(ofA: CancelTry, ofB: CancelTry) =
            assertEquals(mapOf("A" to ofA, "B" to ofB), state.open.associate { it.id to it.cancel })
    }
}
