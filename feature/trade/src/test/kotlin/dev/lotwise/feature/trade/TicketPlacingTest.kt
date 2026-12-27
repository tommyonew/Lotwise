package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.FakeOrderRepository.Placed
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.Side.Buy
import dev.lotwise.core.model.Side.Sell
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** What happens after a tap on the button, and what of the ticket survives the process. */
class TicketPlacingTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val market = market().apply { setPrice(1_000) }
    private val orders = FakeOrderRepository().apply { setOrders(emptyList()) }
    private var savedState = SavedStateHandle()

    /** The request waits for this answer as long as the test does not give it. */
    private val answer = CompletableDeferred<OrderAnswer.ToPlace>()

    // One tap, one order

    @Test
    fun `it sends exactly what is in the ticket, for a buy and for a sell`() {
        orders.set(TestOrder(Buy, 1_000, 10, fills = listOf(1_000 to 10)))

        ticketTest(ticket(Buy, price = 1_000)) {
            viewModel.typeLots("10")
            place()
        }
        ticketTest(TicketViewModel("BANKA", Sell, 1_100, SavedStateHandle(), market, orders)) {
            viewModel.typeLots("4")
            place()
        }

        assertEquals(listOf(draft(Buy, 1_000, 10), draft(Sell, 1_100, 4)), drafts())
        assertEquals("Different ids", 2, ids().toSet().size)
    }

    @Test
    fun `a tap right after a change sends the new numbers`() = ticketTest(ticket()) {
        assertEquals("1000" to "1", form.price.digits to form.lots.digits)

        viewModel.setSide(Sell)
        viewModel.typePrice("1.010")
        viewModel.typeLots("7")
        place()

        assertEquals(listOf(draft(Sell, 1_010, 7)), drafts())
    }

    @Test
    fun `two quick taps place one order`() {
        orders.onPlace = { answer.await() }
        ticketTest(ticket()) {
            viewModel.place()
            viewModel.place()
            assertFalse(form.canPlace)
            assertFalse(state.isFinished)
            viewModel.place()
            assertEquals(1, orders.placed.size)

            answer.complete(OrderAnswer.Accepted)
            assertTrue(state.isFinished)
            assertFalse(form.canPlace)
            place()
            assertEquals(1, orders.placed.size)
        }
    }

    @Test
    fun `nothing can be changed while the order is on its way, nor after that`() {
        orders.onPlace = { answer.await() }
        ticketTest(ticket()) {
            viewModel.typeLots("5")
            val sent = form
            viewModel.place()
            // Not even before the ticket shows that the order is on its way.
            assertNothingChanges(sent)

            answer.complete(OrderAnswer.Accepted)
            assertTrue(state.isFinished)
            assertNothingChanges(sent)
        }
    }

    /** Its cash or lots are held as soon as it is stored, which is before the answer comes. */
    @Test
    fun `the own order changes nothing in the ticket, for a buy and for a sell`() {
        // They cost 99,800,000 and a fee of 149,700, so the cash is not enough for another one.
        assertOwnOrderChangesNothing(Buy, lots = 998)
        // The whole position.
        val bought = TestOrder(Buy, 1_000, 10, fills = listOf(1_000 to 10))
        assertOwnOrderChangesNothing(Sell, lots = 10, bought)
    }

    private fun assertOwnOrderChangesNothing(side: Side, lots: Int, vararg before: TestOrder) =
        listOf(OrderAnswer.Accepted, OrderAnswer.Unknown).forEach { result ->
            val answer = CompletableDeferred<OrderAnswer.ToPlace>()
            savedState = SavedStateHandle()
            market.setPrice(1_000)
            orders.set(*before)
            orders.onPlace = {
                val id = ids().last()
                orders.set(
                    *before,
                    TestOrder(side, 1_000, lots, state = OrderState.Sending, id = id),
                )
                answer.await()
            }
            ticketTest(ticket(side)) {
                viewModel.typeLots("$lots")
                assertTrue(form.canPlace)
                val sent = form.copy(canEdit = false)
                place()
                assertEquals(sent, form)
                // In another session, the price would be too low.
                market.setPrice(2_000, reference = 2_000)
                assertEquals(sent, form)

                answer.complete(result)
                assertEquals(TicketUiState(sent, isFinished = true), state)
            }
        }

    // The answers

    @Test
    fun `when the order was not placed, the ticket goes by the account of now`() = listOf(
        OrderAnswer.Refused(RejectReason.OutsideLimits),
        OrderAnswer.NoConnection,
        OrderAnswer.Problems(
            persistentListOf(OrderProblem.NotEnoughCash(Rupiah(1), heldByOthers = Rupiah(0))),
        ),
    ).forEach { result ->
        savedState = SavedStateHandle()
        orders.setOrders(emptyList())
        orders.onPlace = {
            orders.set(TestOrder(Buy, 1_000, 998))
            result
        }
        ticketTest(ticket()) {
            place()
            // 50,300 are left, and 1 lot costs 100,150.
            assertEquals(Funds.Cash(Rupiah(50_300), Rupiah(99_949_700)), form.funds)
            assertEquals(
                listOf(OrderProblem.NotEnoughCash(Rupiah(49_850), Rupiah(99_949_700))),
                form.lots.problems,
            )

            orders.setOrders(emptyList())
            assertEquals(Funds.Cash(Rupiah(100_000_000), Rupiah(0)), form.funds)
            assertTrue("$result", form.canPlace)
        }
    }

    @Test
    fun `an unknown result finishes the ticket like an accepted order`() = ticketTest(ticket()) {
        orders.onPlace = { OrderAnswer.Unknown }
        place()

        assertTrue(state.isFinished)
        assertNull(form.message)
    }

    @Test
    fun `problems that the exchange finds stay until the ticket changes`() = ticketTest(ticket()) {
        // Another session has begun, and a second order has just taken the cash.
        val limits = OrderProblem.OutsideLimits(Price(1_020), Price(1_500))
        val cash = OrderProblem.NotEnoughCash(Rupiah(150), heldByOthers = Rupiah(99_949_700))
        orders.onPlace = { OrderAnswer.Problems(persistentListOf(limits, cash)) }
        viewModel.place()

        assertFalse(state.isFinished)
        assertEquals(listOf(limits), form.price.problems)
        assertEquals(listOf(cash), form.lots.problems)
        assertNull(form.amounts)
        assertTrue(form.canEdit)
        assertFalse(form.canPlace || form.canUsePercent)

        // The same number again is no change.
        viewModel.typeLots("1")
        assertEquals(listOf(cash), form.lots.problems)

        viewModel.typeLots("2")
        assertEquals(emptyList<OrderProblem>(), form.price.problems + form.lots.problems)
        assertTrue(form.canPlace)
    }

    @Test
    fun `the same problem is not there twice, and the numbers of now win`() =
        ticketTest(ticket(price = 1_000)) {
            val old = OrderProblem.NotEnoughCash(Rupiah(1), heldByOthers = Rupiah(0))
            orders.onPlace = { OrderAnswer.Problems(persistentListOf(old)) }
            viewModel.place()
            assertEquals(listOf(old), form.lots.problems)

            // 50,300 are left, and 1 lot costs 100,150.
            orders.set(TestOrder(Buy, 1_000, 998))
            assertEquals(
                listOf(OrderProblem.NotEnoughCash(Rupiah(49_850), Rupiah(99_949_700))),
                form.lots.problems,
            )
        }

    /** The ticket can find it before the answer comes, or after that. */
    @Test
    fun `an answered problem that the ticket finds itself is gone when that one is`() {
        val old = OrderProblem.NotEnoughCash(Rupiah(1), heldByOthers = Rupiah(0))
        val other = TestOrder(Buy, 1_000, 998)

        orders.onPlace = { OrderAnswer.Problems(persistentListOf(old)) }
        ticketTest(ticket()) {
            place()
            assertEquals(listOf(old), form.lots.problems)
            orders.set(other)
            assertNotEquals(listOf(old), form.lots.problems)

            orders.setOrders(emptyList())
            assertTrue(form.canPlace)
        }

        orders.onPlace = { answer.await() }
        ticketTest(ticket()) {
            place()
            orders.set(other)
            assertFalse(state.isFinished)
            answer.complete(OrderAnswer.Problems(persistentListOf(old)))
            assertNotEquals(listOf(old), form.lots.problems)

            orders.setOrders(emptyList())
            assertTrue(form.canPlace)
        }
    }

    @Test
    fun `a refused order says why until the ticket changes`() = RejectReason.entries.forEach {
        ticketTest(ticket()) {
            orders.onPlace = { OrderAnswer.Refused(it) }
            viewModel.typeLots("1")
            viewModel.place()
            assertFalse(state.isFinished)
            assertEquals(TicketMessage.Refused(it), form.message)
            assertTrue(form.canPlace)

            viewModel.typeLots("2")
            assertNull(form.message)
        }
    }

    @Test
    fun `without a connection, it says that nothing was sent until the next try`() =
        ticketTest(ticket()) {
            orders.onPlace = { OrderAnswer.NoConnection }
            viewModel.place()
            assertFalse(state.isFinished)
            assertEquals(TicketMessage.NotSent, form.message)
            assertTrue(form.canPlace)

            orders.onPlace = { answer.await() }
            viewModel.place()
            assertNull(form.message)
        }

    // The id decides whether the exchange can take a second try for a new order.

    @Test
    fun `the id stays the same as long as nothing was stored`() = ticketTest(ticket()) {
        val cash = OrderProblem.NotEnoughCash(Rupiah(150), heldByOthers = Rupiah(0))
        orders.onPlace = { OrderAnswer.Problems(persistentListOf(cash)) }
        place()
        orders.onPlace = { OrderAnswer.NoConnection }
        viewModel.typeLots("2")
        place()
        place()

        assertEquals(3, ids().size)
        assertEquals(1, ids().toSet().size)
    }

    @Test
    fun `after a refusal, the next try is a new order`() = ticketTest(ticket()) {
        orders.onPlace = { OrderAnswer.Refused(RejectReason.OutsideLimits) }
        place()
        place()

        assertEquals(2, ids().toSet().size)
    }

    @Test
    fun `no two tries after a refusal have the same id, not even in different tickets`() {
        orders.onPlace = { OrderAnswer.Refused(RejectReason.OutsideLimits) }
        repeat(2) {
            savedState = SavedStateHandle()
            ticketTest(ticket()) { repeat(4) { place() } }
        }

        assertEquals(8, ids().size)
        assertEquals(8, ids().toSet().size)
    }

    // After the process was killed

    @Test
    fun `a half-filled ticket comes back`() {
        ticketTest(ticket(Buy, price = 1_000)) {
            viewModel.setSide(Sell)
            viewModel.typePrice("1.0")
            viewModel.typeLots("25")
        }

        // The app opens the ticket with the same side and price as the first time.
        ticketTest(restoredTicket(Buy, price = 1_000)) {
            assertEquals(Sell, form.side)
            assertEquals("10" to "25", form.price.digits to form.lots.digits)
        }
    }

    @Test
    fun `a cleared field stays cleared`() {
        ticketTest(ticket(price = null)) {
            assertEquals("1000", form.price.digits)
            viewModel.typePrice("")
            viewModel.typeLots("")
        }

        ticketTest(restoredTicket(price = null)) {
            assertEquals("" to "", form.price.digits to form.lots.digits)
        }
    }

    @Test
    fun `the start price stays the one of the first time`() {
        ticketTest(ticket(price = null)) { assertEquals("1000", form.price.digits) }
        market.setPrice(1_010)

        ticketTest(restoredTicket(price = null)) { assertEquals("1000", form.price.digits) }
    }

    @Test
    fun `a ticket that has never had a price still gets one`() {
        val loading = market()
        ticketTest(ticket(price = null, market = loading)) {
            assertEquals(TicketContent.Loading, state.content)
        }

        ticketTest(restoredTicket(price = null)) { assertEquals("1000", form.price.digits) }
    }

    @Test
    fun `the id comes back, also a new one after a refusal`() {
        orders.onPlace = { OrderAnswer.NoConnection }
        ticketTest(ticket()) {
            place()
        }
        ticketTest(restoredTicket()) {
            place()
            orders.onPlace = { OrderAnswer.Refused(RejectReason.OutsideLimits) }
            place()
        }
        ticketTest(restoredTicket()) {
            place()
        }

        val (first, second, third, fourth) = ids()
        assertEquals(listOf(first, first), listOf(second, third))
        assertNotEquals(first, fourth)
    }

    /** The system can save it long before the tap, and then kill the app right after the tap. */
    @Test
    fun `the id is saved when the ticket opens`() {
        orders.onPlace = { answer.await() }
        val ticket = ticket()
        val saved = savedState.restored()
        ticketTest(ticket) { place() }
        val id = ids().single()

        savedState = saved.restored()
        ticketTest(restoredTicket()) {
            assertFalse(state.isFinished)
            place()
        }
        assertEquals(listOf(id, id), ids())

        orders.set(TestOrder(Buy, 1_000, 1, state = OrderState.Sending, id = id))
        savedState = saved.restored()
        ticketTest(restoredTicket()) { assertTrue(state.isFinished) }
    }

    @Test
    fun `an order that was sent before the process was killed finishes the ticket`() {
        listOf(OrderState.Sending, OrderState.Open, OrderState.Cancelled).forEach { stored ->
            sendAndKill()

            orders.set(TestOrder(Buy, 1_000, 1, state = stored, id = ids().last()))
            ticketTest(restoredTicket()) {
                assertTrue("$stored", state.isFinished)
                viewModel.typeLots("9")
                place()
            }
            assertEquals("$stored", 1, ids().count { it == ids().last() })
        }
    }

    @Test
    fun `an order from before is no problem of its own ticket`() {
        savedState = SavedStateHandle()
        orders.onPlace = { answer.await() }
        ticketTest(ticket()) {
            viewModel.typeLots("998")
            place()
        }

        orders.set(TestOrder(Buy, 1_000, 998, state = OrderState.Open, id = ids().last()))
        ticketTest(restoredTicket()) {
            assertTrue(state.isFinished)
            assertEquals("998", form.lots.digits)
            assertEquals(emptyList<OrderProblem>(), form.price.problems + form.lots.problems)
        }
    }

    @Test
    fun `without a quote, the order from before is found as well`() {
        sendAndKill()
        orders.set(TestOrder(Buy, 1_000, 1, state = OrderState.Sending, id = ids().last()))
        val loading = market()
        ticketTest(restoredTicket(market = loading)) { assertTrue(state.isFinished) }

        loading.downSince.value = Instant.fromEpochSeconds(0)
        ticketTest(restoredTicket(market = loading)) { assertTrue(state.isFinished) }
    }

    // As when only the screen was destroyed: the request goes on and stores the order a bit later.
    @Test
    fun `an order from before that is stored only now finishes the ticket too`() {
        sendAndKill()
        ticketTest(restoredTicket()) {
            assertFalse(state.isFinished)

            orders.set(TestOrder(Buy, 1_000, 1, state = OrderState.Sending, id = ids().last()))
            assertTrue(state.isFinished)
        }
    }

    @Test
    fun `an order from before that was refused is like a refusal`() {
        sendAndKill()
        val id = ids().last()
        val reason = RejectReason.NeverReceived
        orders.set(
            TestOrder(Buy, 1_000, 1, state = OrderState.Rejected, id = id, reason = reason),
        )
        orders.onPlace = { OrderAnswer.Accepted }

        ticketTest(restoredTicket()) {
            assertFalse(state.isFinished)
            assertEquals(TicketMessage.Refused(reason), form.message)

            viewModel.place()
            assertTrue(state.isFinished)
        }
        assertEquals(2, ids().size)
        assertNotEquals(id, ids().last())
    }

    // Only the id of the first order was saved, so the ticket has to find the second one from there.
    @Test
    fun `an order that was sent after a refusal finishes the ticket`() {
        listOf(
            OrderState.Sending,
            OrderState.Open,
            OrderState.Filled,
            OrderState.Cancelled,
        ).forEach { stored ->
            val (first, second) = refuseSendAndKill()
            orders.set(rejected(first), own(second, stored))
            val sent = ids().size

            ticketTest(restoredTicket()) {
                assertTrue("$stored", state.isFinished)
                assertNull("$stored", form.message)
                viewModel.typeLots("9")
                place()
            }
            assertEquals("$stored", sent, ids().size)
        }
    }

    @Test
    fun `after two refusals, the ticket shows the last one and sends a third order`() {
        val (first, second) = refuseSendAndKill()
        val last = RejectReason.NeverReceived
        orders.set(rejected(first, RejectReason.OutsideLimits), rejected(second, last))
        val saved = savedState

        ticketTest(restoredTicket()) {
            assertFalse(state.isFinished)
            assertEquals(TicketMessage.Refused(last), form.message)
            assertTrue(form.canPlace)
            place()
        }
        val third = ids().last()
        assertEquals(3, setOf(first, second, third).size)

        orders.set(rejected(first), rejected(second, last), own(third, OrderState.Open))
        savedState = saved
        ticketTest(restoredTicket()) { assertTrue(state.isFinished) }
    }

    @Test
    fun `the try after a refusal has the same id after every restart`() {
        val (first, second) = refuseSendAndKill()
        orders.set(rejected(first))
        val saved = savedState

        repeat(2) {
            savedState = saved
            ticketTest(restoredTicket()) {
                assertFalse(state.isFinished)
                assertEquals(TicketMessage.Refused(RejectReason.OutsideLimits), form.message)
                place()
            }
        }
        assertEquals(listOf(first, second, second, second), ids())
    }

    @Test
    fun `the orders of others do not finish the ticket`() {
        orders.set(TestOrder(Buy, 1_000, 1, state = OrderState.Sending))
        ticketTest(ticket()) { assertFalse(state.isFinished) }
    }

    // The repository stores the order before it asks the exchange, so the order is there first.
    @Test
    fun `the own order does not finish the ticket before its answer`() {
        orders.onPlace = { answer.await() }
        ticketTest(ticket()) {
            place()
            orders.set(TestOrder(Buy, 1_000, 1, state = OrderState.Sending, id = ids().last()))
            assertFalse(state.isFinished)

            answer.complete(OrderAnswer.Refused(RejectReason.OutsideLimits))
            assertFalse(state.isFinished)
            assertEquals(TicketMessage.Refused(RejectReason.OutsideLimits), form.message)
        }
    }

    // It is stored as rejected before the answer comes back.
    @Test
    fun `an own order that is rejected before its answer is refused once`() {
        val reason = RejectReason.OutsideLimits
        orders.onPlace = { answer.await() }
        ticketTest(ticket()) {
            place()
            val id = ids().single()
            orders.set(
                TestOrder(Buy, 1_000, 1, state = OrderState.Rejected, id = id, reason = reason),
            )
            assertFalse(form.canEdit || state.isFinished)
            assertNull(form.message)
            place()
            assertEquals(1, ids().size)

            answer.complete(OrderAnswer.Refused(reason))
            assertEquals(TicketMessage.Refused(reason), form.message)
            assertTrue(form.canPlace)
            place()
            assertEquals(2, ids().toSet().size)
        }
    }

    @Test
    fun `the ticket keeps what it shows until it is finished, and then too`() = runTest {
        orders.onPlace = { answer.await() }
        val ticket = ticket()
        ticket.uiState.test {
            assertEquals(TicketUiState(TicketContent.Loading, isFinished = false), awaitItem())
            val editing = awaitItem()
            assertFalse(editing.isFinished)

            ticket.place()
            val form = (editing.content as TicketContent.Form).copy(canEdit = false)
            assertEquals(TicketUiState(form, isFinished = false), awaitItem())

            answer.complete(OrderAnswer.Accepted)
            assertEquals(TicketUiState(form, isFinished = true), awaitItem())
        }
    }

    private fun ticket(
        side: Side = Buy,
        price: Int? = 1_000,
        market: MarketRepository = this.market,
    ) = TicketViewModel(BANKA.value, side, price, savedState, market, orders)

    /** The ticket of a new process, from what the one before it had saved. */
    private fun restoredTicket(
        side: Side = Buy,
        price: Int? = 1_000,
        market: MarketRepository = this.market,
    ): TicketViewModel {
        savedState = savedState.restored()
        return ticket(side, price, market)
    }

    /** The user taps, and the process ends before an answer comes. */
    private fun sendAndKill() {
        savedState = SavedStateHandle()
        orders.onPlace = { answer.await() }
        ticketTest(ticket()) {
            viewModel.place()
            assertFalse(state.isFinished)
        }
    }

    /**
     * The exchange refuses the order, the user taps again, and the process ends before an answer
     * comes. Only what was saved when the ticket opened is left. Returns the ids of both orders.
     */
    private fun refuseSendAndKill(): List<String> {
        savedState = SavedStateHandle()
        val ticket = ticket()
        val saved = savedState.restored()
        ticketTest(ticket) {
            orders.onPlace = { OrderAnswer.Refused(RejectReason.OutsideLimits) }
            place()
            orders.onPlace = { answer.await() }
            place()
        }
        savedState = saved
        return ids().takeLast(2)
    }

    private fun own(id: String, state: OrderState) = TestOrder(
        side = Buy,
        price = 1_000,
        lots = 1,
        fills = if (state == OrderState.Filled) listOf(1_000 to 1) else emptyList(),
        state = state,
        id = id,
    )

    private fun rejected(id: String, reason: RejectReason = RejectReason.OutsideLimits) =
        TestOrder(Buy, 1_000, 1, state = OrderState.Rejected, id = id, reason = reason)

    private fun ids() = orders.placed.map { it.id.value }

    private fun drafts() = orders.placed.map(Placed::draft)

    private fun draft(side: Side, price: Int, lots: Int) =
        OrderDraft.New(BANKA, side, price, Lots(lots))

    private fun ShownTicket.assertNothingChanges(sent: TicketContent.Form) {
        viewModel.setSide(Sell)
        assertEquals("The field keeps", "1000", viewModel.typePrice("1010"))
        assertEquals("The field keeps", "5", viewModel.typeLots("9"))
        Step.entries.forEach {
            viewModel.stepPrice(it)
            viewModel.stepLots(it)
        }
        viewModel.usePercent(100)
        assertEquals(sent.copy(canEdit = false), form)
    }
}
