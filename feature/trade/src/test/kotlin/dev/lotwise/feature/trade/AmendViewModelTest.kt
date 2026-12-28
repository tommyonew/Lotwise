package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.FakeOrderRepository.Amended
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.data.terms
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.Side.Buy
import dev.lotwise.core.model.Side.Sell
import dev.lotwise.feature.trade.TicketContent.Form
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The numbers in the ticket that changes an order, and what becomes of a try to send them. */
class AmendViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val market = market().apply { setPrice(1_000) }
    private val orders = FakeOrderRepository()

    // The numbers

    @Test
    fun `it starts with the numbers of the order, and only others can be sent`() {
        val own = own(1_000, 10)
        orders.set(own)
        amendTest(ticket()) {
            fun input(digits: String) = NumberInput(digits, persistentListOf(), true, true)
            val form = Form(
                code = BANKA,
                name = "Banka Company",
                side = Buy,
                price = input("1000"),
                lots = input("10"),
                canUsePercent = true,
                // The first example of SPEC.md §4.3. What the order holds itself is available.
                amounts = Amounts(Rupiah(1_000_000), Rupiah(1_500), Rupiah(1_001_500)),
                funds = Funds.Cash(available = Rupiah(100_000_000), held = Rupiah(0)),
                isLinkUp = true,
                canEdit = true,
                message = null,
                order = own.placed.order,
            )
            assertEquals(TicketUiState(form, isFinished = false), state)
            assertFalse(form.canPlace)

            viewModel.stepLots(Step.Up)
            assertTrue(this.form.canPlace)
            viewModel.stepLots(Step.Down)
            assertFalse(this.form.canPlace)
            viewModel.stepPrice(Step.Up)
            assertTrue(this.form.canPlace)
            market.downSince.value = Instant.fromEpochSeconds(0)
            assertFalse(this.form.canPlace)
        }
    }

    /**
     * The 4 filled lots are worth 99,500 + 300,000, and their fee of 599.25 is rounded to 599. So
     * the cash is 99,599,901, and the other order holds 1,001,500 of it.
     */
    @Test
    fun `a partly filled buy counts the lots that are left, and rounds the whole fee once`() {
        val other = TestOrder(Buy, 1_000, 10)
        orders.set(own(1_000, 10), other)
        amendTest(ticket()) {
            orders.set(own(1_000, 10, fills = listOf(995 to 1, 1_000 to 3)), other)
            assertEquals("1000" to "10", digits)
            assertEquals(Funds.Cash(Rupiah(98_598_401), held = Rupiah(1_001_500)), form.funds)

            // The other 979 lots are 98,389,500. The fee of all 98,789,000 is 148,183.5, so 148,184,
            // and 599 of it are paid. 984 lots would cost 98,637,735.
            viewModel.typePrice("1005")
            assertEquals("983", viewModel.usePercent(100))
            assertEquals(Rupiah(98_537_085), form.amounts?.total)
            assertTrue(form.canPlace)

            // 7 lots at 1,005 are 703,500. The fee of all 1,103,000 is 1,654.5, so 1,655, and 599 of
            // it are paid. The 7 lots alone would have a fee of 1,055.25.
            viewModel.typeLots("11")
            assertEquals(Amounts(Rupiah(703_500), Rupiah(1_056), Rupiah(704_556)), form.amounts)
            assertTrue(form.canPlace)

            // 996 lots are 100,098,000. The fee of all 100,497,500 is 150,746, so they cost
            // 100,248,147.
            viewModel.typeLots("1000")
            val problem = OrderProblem.NotEnoughCash(Rupiah(1_649_746), Rupiah(1_001_500))
            assertEquals(listOf(problem), form.lots.problems)
        }
    }

    /** 10 lots are bought. This order has sold 4 of them, and another one holds 2. */
    @Test
    fun `a partly filled sell uses its own lots again, and a percent button leaves some to fill`() {
        setPartlyFilledSell()
        amendTest(ticket()) {
            assertEquals(Funds.Stock(available = Lots(4), held = Lots(2)), form.funds)
            viewModel.typeLots("9")
            assertEquals(
                listOf(OrderProblem.NotEnoughLots(Lots(1), heldByOthers = Lots(2))),
                form.lots.problems,
            )

            // The most are 8 with the 4 that are filled: 2, 4, 6 and 8, but not less than 5.
            listOf(100 to "8", 75 to "6", 50 to "5", 25 to "5").forEach { (percent, lots) ->
                assertEquals("$percent%", lots, viewModel.usePercent(percent))
            }

            // The 4 lots are worth 110,500 + 330,000, with a fee of 1,101.25. The fee of all 551,000
            // is 1,377.5, so 1,378 − 1,101 are left. 1 lot alone would have a fee of 276.25.
            viewModel.typePrice("1105")
            assertEquals(Amounts(Rupiah(110_500), Rupiah(277), Rupiah(110_223)), form.amounts)
            assertTrue(form.canPlace)
        }
    }

    /** It holds 99,949,700, so only 50,300 are free. */
    @Test
    fun `an order that uses all the cash can get another price and more lots`() {
        orders.set(own(1_000, 998))
        amendTest(ticket()) {
            // 99,900,000 and a fee of 149,850
            viewModel.typeLots("999")
            val problem = OrderProblem.NotEnoughCash(Rupiah(49_850), heldByOthers = Rupiah(0))
            assertEquals(listOf(problem), form.lots.problems)

            viewModel.typeLots("998")
            viewModel.typePrice("995")
            assertTrue(form.canPlace)
            // 1,003 lots cost 99,798,500 + 149,698, and 1,004 lots 99,898,000 + 149,847.
            viewModel.usePercent(100)
            assertEquals("995" to "1003", digits)
            assertTrue(form.canPlace)
        }
    }

    @Test
    fun `the lots stay above the filled ones, and no number can break the ticket`() {
        setPartlyFilledSell()
        amendTest(ticket()) {
            listOf("", "0", "4").forEach { lots ->
                viewModel.typeLots(lots)
                assertEquals(
                    listOf(OrderProblem.LotsOutOfRange(Lots(5), Lots(50_000))),
                    form.lots.problems,
                )
                assertNull(form.amounts)
                Step.entries.forEach {
                    viewModel.typeLots(lots)
                    assertEquals("5", viewModel.stepLots(it))
                }
            }
            assertFalse(form.lots.canStepDown)

            val numbers = listOf("", "0", "1", "1000", "50000", "999999999")
            for (price in numbers) {
                for (lots in numbers) {
                    viewModel.typePrice(price)
                    viewModel.typeLots(lots)
                    assertEquals(price to lots, digits)
                    Step.entries.forEach(viewModel::stepLots)
                    viewModel.usePercent(25)
                    Step.entries.forEach(viewModel::stepPrice)
                    assertTrue(form.canEdit)
                }
            }
        }
    }

    @Test
    fun `only a number that the user has changed stays when the order changes`() {
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            // A tap into the field does this too.
            viewModel.typePrice("1000")
            viewModel.typeLots("12")
            orders.set(own(1_010, 11))
            assertEquals("1010" to "12", digits)
            // The next step starts there.
            assertEquals("1015", viewModel.stepPrice(Step.Up))
            orders.set(own(990, 13))
            assertEquals("1015" to "12", digits)
            place()
        }
        // The ticket has shown each number until the user changed it.
        assertEquals(listOf(Amended(ID, terms(1_010, 10), 1_015, Lots(12))), orders.amended)
    }

    // One try to send them

    @Test
    fun `quick taps send one request, and the ticket stands still from then on`() {
        val answer = CompletableDeferred<OrderAnswer.ToAmend>()
        orders.onAmend = { answer.await() }
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typeLots("12")
            val sent = form.copy(canEdit = false)
            viewModel.place()
            viewModel.place()
            viewModel.typePrice("1010")
            viewModel.usePercent(100)
            assertEquals(TicketUiState(sent, isFinished = false), state)

            // The change is stored before the answer comes, and the order goes on.
            orders.set(own(1_000, 12, fills = listOf(1_000 to 5)))
            assertEquals(TicketUiState(sent, isFinished = false), state)

            answer.complete(OrderAnswer.Accepted)
            assertEquals(TicketUiState(sent, isFinished = true), state)
            place()
            val amended = Amended(ID, terms(1_000, 10), 1_000, Lots(12))
            assertEquals(listOf(amended), orders.amended)
        }
    }

    @Test
    fun `any other answer opens the ticket again, and the next number ends its message`() {
        orders.set(own(1_000, 10))
        mapOf(
            OrderAnswer.Refused(RejectReason.OutsideLimits) to
                TicketMessage.ChangeRefused(RejectReason.OutsideLimits),
            OrderAnswer.FilledMeanwhile to TicketMessage.FilledMeanwhile,
            OrderAnswer.NotOpen to TicketMessage.NotOpen,
            OrderAnswer.NoConnection to TicketMessage.ChangeNotSent,
            OrderAnswer.Unknown to TicketMessage.MayHaveChanged,
        ).forEach { (answer, message) ->
            orders.onAmend = { answer }
            amendTest(ticket()) {
                viewModel.typeLots("12")
                place()
                assertEquals(message, form.message)
                assertTrue("$answer", form.canPlace)
                assertFalse("$answer", state.isFinished)

                viewModel.typeLots("13")
                assertNull(form.message)
            }
        }

        // The second try is not sent, but the first one may have changed the order.
        amendTest(ticket()) {
            viewModel.typeLots("12")
            listOf(
                OrderAnswer.Unknown,
                OrderAnswer.NoConnection,
                OrderAnswer.NoConnection,
            ).forEach {
                place(it)
                assertEquals(TicketMessage.MayHaveChanged, form.message)
            }
            viewModel.typeLots("13")
            place(OrderAnswer.NoConnection)
            assertEquals(TicketMessage.ChangeNotSent, form.message)
        }

        val limits = OrderProblem.OutsideLimits(Price(1_020), Price(1_500))
        orders.onAmend = { OrderAnswer.Problems(persistentListOf(limits)) }
        amendTest(ticket()) {
            viewModel.typeLots("12")
            place()
            assertEquals(listOf(limits), form.price.problems)
            assertFalse(form.canPlace)
            viewModel.typeLots("13")
            assertTrue(form.canPlace)

            // For a while, the ticket finds the same problem itself, and then it is solved.
            place()
            market.setPrice(1_200, reference = 1_200)
            assertEquals(listOf(limits), form.price.problems)
            market.setPrice(1_000)
            assertTrue(form.canPlace)
        }
    }

    @Test
    fun `after the order has filled further, the ticket shows that and can try again`() {
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typePrice("1005")
            viewModel.typeLots("12")
            place(OrderAnswer.FilledMeanwhile)
            val filled = own(1_000, 10, fills = listOf(995 to 1))
            orders.set(filled)
            assertEquals("1005" to "12", digits)
            assertEquals(filled.placed.order, form.order)
            assertEquals(Lots(11), form.lotsLeft)
            // 11 lots at 1,005 are 1,105,500. The fee of all 1,205,000 is 1,807.5, so 1,808, and 149
            // for the 99,500 are paid. The 11 lots alone would have a fee of 1,658.25.
            assertEquals(Amounts(Rupiah(1_105_500), Rupiah(1_659), Rupiah(1_107_159)), form.amounts)

            place(OrderAnswer.Accepted)
            assertTrue(state.isFinished)
        }
        // More filled lots are not other terms.
        val amended = Amended(ID, terms(1_000, 10), 1_005, Lots(12))
        assertEquals(List(2) { amended }, orders.amended)
    }

    /**
     * The example of NOTES.md. The lots follow the order, so they say which ones were shown. The price
     * does not, so the ticket never shows that of the new order.
     */
    @Test
    fun `a try says which terms the ticket has shown, whenever the order changes`() {
        // The new lots need some steps from the repository to the ticket. The tap is after each one.
        val amended = (0..20).map { steps ->
            orders.set(own(1_000, 10))
            amendTest(ticket()) {
                viewModel.typePrice("1010")
                orders.set(own(1_005, 5))
                repeat(steps) { yield() }
                place()
            }
            orders.amended.last()
        }
        assertEquals(setOf(Lots(10), Lots(5)), amended.map { it.lots }.toSet())
        amended.forEach { assertEquals(terms(1_000, it.lots.value), it.shown) }
    }

    /** 10 lots at 1,010 cost 1,010,000 + 1,515, and 5 lots 505,000 + 757.5, which is rounded up. */
    @Test
    fun `when the order has changed, the ticket says why, shows that and can try again`() {
        val changed = OrderAnswer.ChangedMeanwhile(terms(1_000, 5))
        val message = TicketMessage.ChangedMeanwhile(terms(1_000, 5))
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typePrice("1010")
            assertEquals(Rupiah(1_011_515), form.amounts?.total)
            // The answer is here before the new lots are, so the second tap is based on the old ones.
            repeat(2) {
                place(changed)
                assertEquals(message, form.message)
                assertEquals("1010" to "10", digits)
            }

            orders.set(own(1_000, 5))
            assertEquals("1010" to "5", digits)
            assertEquals(Rupiah(505_758), form.amounts?.total)
            assertEquals(message, form.message)
            assertTrue(form.canPlace)
            place(OrderAnswer.Accepted)
            assertTrue(state.isFinished)
        }
        val old = Amended(ID, terms(1_000, 10), 1_010, Lots(10))
        val new = Amended(ID, terms(1_000, 5), 1_010, Lots(5))
        assertEquals(listOf(old, old, new), orders.amended)

        // With both numbers typed over, only the message has the new terms.
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typePrice("1010")
            viewModel.typeLots("12")
            place(changed)
            orders.set(own(1_000, 5))
            assertEquals("1010" to "12", digits)
            assertEquals(message, form.message)
            viewModel.typeLots("13")
            assertNull(form.message)
        }
    }

    /** The total is that of 10 lots, as above, while the order has 5. */
    @Test
    fun `a change of the order that no field shows is in a message before anything is sent`() {
        val changed = OrderAnswer.ChangedMeanwhile(terms(1_000, 5))
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typePrice("1010")
            // The same number again, but now it is one of the user.
            Step.entries.forEach(viewModel::stepLots)
            orders.set(own(1_000, 5))
            assertEquals("1010" to "10", digits)
            // What the user types says nothing about the order, and neither does another answer.
            Step.entries.forEach(viewModel::stepLots)
            assertEquals(Rupiah(1_011_515), form.amounts?.total)
            assertNull(form.message)
            place(OrderAnswer.NoConnection)
            place(changed)
            assertEquals(TicketMessage.ChangedMeanwhile(changed.now), form.message)
            place(OrderAnswer.Accepted)
            assertTrue(state.isFinished)
        }
        val first = Amended(ID, terms(1_000, 10), 1_010, Lots(10))
        val last = first.copy(shown = terms(1_000, 5))
        assertEquals(listOf(first, first, last), orders.amended)

        // The same for the price. It changes again, and the answer is here before that is.
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typePrice("1010")
            orders.set(own(1_005, 10))
            assertEquals("1010" to "10", digits)
            viewModel.typePrice("1015")
            place(OrderAnswer.ChangedMeanwhile(terms(995, 10)))
            place(OrderAnswer.Accepted)
        }
        val shown = orders.amended.takeLast(2).map { it.shown }
        assertEquals(listOf(terms(1_000, 10), terms(995, 10)), shown)
    }

    @Test
    fun `after the process was killed, the ticket knows which terms it has shown`() {
        val savedState = SavedStateHandle()
        orders.set(own(1_000, 10))
        amendTest(ticket(savedState)) {
            viewModel.typePrice("1010")
            viewModel.typeLots("12")
            orders.set(own(1_005, 5))
            assertEquals("1010" to "12", digits)
        }
        val nextState = savedState.restored()
        amendTest(ticket(nextState)) { place(OrderAnswer.ChangedMeanwhile(terms(1_005, 5))) }
        // Its message is gone now, but the user has seen it.
        amendTest(ticket(nextState.restored())) { place(OrderAnswer.Accepted) }
        assertEquals(listOf(terms(1_000, 10), terms(1_005, 5)), orders.amended.map { it.shown })
    }

    // A change without an answer

    /** The order can only get them because the user has sent them, whatever a later answer says. */
    @Test
    fun `it is done as soon as the order has both numbers that were sent`() {
        val problem = OrderProblem.NotEnoughCash(Rupiah(1), heldByOthers = Rupiah(0))
        listOf(
            OrderAnswer.Unknown,
            OrderAnswer.NoConnection,
            OrderAnswer.NotOpen,
            OrderAnswer.Refused(RejectReason.OutsideLimits),
            OrderAnswer.FilledMeanwhile,
            OrderAnswer.Problems(persistentListOf(problem)),
        ).forEach { second ->
            orders.set(own(1_000, 10))
            amendTest(ticket()) {
                viewModel.typePrice("1010")
                viewModel.typeLots("12")
                listOf(OrderAnswer.Unknown, second).forEach {
                    place(it)
                    assertFalse("$second", state.isFinished)
                }
                listOf(own(1_010, 10), own(1_000, 12)).forEach {
                    orders.set(it)
                    assertFalse("$second", state.isFinished)
                }
                orders.set(own(1_010, 12))
                assertTrue("$second", state.isFinished)
            }
        }

        // The repository finds the 12 lots before the second try, and then the order fills further.
        // The answer to that can be here before the 12 lots are.
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typeLots("12")
            place(OrderAnswer.Unknown)
            place(OrderAnswer.FilledMeanwhile)
            assertEquals(TicketMessage.FilledMeanwhile, form.message)
            orders.set(own(1_000, 12, fills = listOf(1_000 to 4)))
            assertTrue(state.isFinished)
        }
    }

    /** Each of these answers says that the order did not get the numbers from this try. */
    @Test
    fun `a try that changed nothing is over, but an earlier one with a lost answer is not`() {
        val limits = OrderProblem.OutsideLimits(Price(1_020), Price(1_500))
        listOf(
            OrderAnswer.NoConnection,
            OrderAnswer.NotOpen,
            OrderAnswer.Problems(persistentListOf(limits)),
            OrderAnswer.Refused(RejectReason.OutsideLimits),
            OrderAnswer.FilledMeanwhile,
            OrderAnswer.ChangedMeanwhile(terms(1_000, 5)),
        ).forEach { answer ->
            for (tries in listOf(listOf(answer), listOf(OrderAnswer.Unknown, answer))) {
                val savedState = SavedStateHandle()
                orders.set(own(1_000, 10))
                amendTest(ticket(savedState)) {
                    viewModel.typeLots("12")
                    tries.forEach { place(it) }
                    assertFalse("$tries", state.isFinished)
                    // An older ticket can have sent the same numbers.
                    orders.set(own(1_000, 12))
                    assertEquals("$tries", tries.size == 2, state.isFinished)
                }
                // The same after the process was killed.
                amendTest(ticket(savedState.restored())) {
                    assertEquals("$tries", tries.size == 2, state.isFinished)
                }
            }
        }
    }

    @Test
    fun `when the new terms are those that the ticket has sent, the change is done`() {
        val arrived = OrderAnswer.ChangedMeanwhile(terms(1_000, 12))
        // Another ticket has sent the same, or an earlier try has arrived.
        listOf(listOf(arrived), listOf(OrderAnswer.Unknown, arrived)).forEach { tries ->
            orders.set(own(1_000, 10))
            amendTest(ticket()) {
                viewModel.typeLots("12")
                val sent = form.copy(canEdit = false)
                tries.forEach { place(it) }
                assertEquals(TicketUiState(sent, isFinished = true), state)
            }
        }

        // The price of the second try follows the order, but the user still wants the same.
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typeLots("12")
            place(OrderAnswer.Unknown)
            orders.set(own(1_010, 10))
            assertEquals("1010" to "12", digits)
            place(arrived)
            assertTrue(state.isFinished)
        }

        // Now it is something else, so the user has to hear of the 12 lots first.
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typeLots("12")
            place(OrderAnswer.Unknown)
            viewModel.typeLots("13")
            orders.set(own(1_000, 12))
            assertFalse(state.isFinished)
            place(arrived)
            assertEquals(Amended(ID, terms(1_000, 10), 1_000, Lots(13)), orders.amended.last())
            assertEquals(TicketMessage.ChangedMeanwhile(arrived.now), form.message)
        }
    }

    /** Before a second try, the repository finds out what became of the first one. */
    @Test
    fun `a change that arrives before the next answer is done with that answer`() =
        listOf(OrderAnswer.Unknown, OrderAnswer.FilledMeanwhile).forEach { result ->
            val answer = CompletableDeferred<OrderAnswer.ToAmend>()
            orders.onAmend = { answer.await() }
            orders.set(own(1_000, 10))
            amendTest(ticket()) {
                viewModel.typeLots("12")
                val sent = form.copy(canEdit = false)
                place()
                orders.set(own(1_000, 12))
                assertEquals(TicketUiState(sent, isFinished = false), state)
                answer.complete(result)
                assertEquals("$result", TicketUiState(sent, isFinished = true), state)
            }
        }

    @Test
    fun `after another number, the user is no longer waiting for the old ones`() {
        orders.set(own(1_000, 10))
        orders.onAmend = { OrderAnswer.Unknown }
        amendTest(ticket()) {
            viewModel.typeLots("12")
            place()
            viewModel.stepLots(Step.Up)
            viewModel.stepLots(Step.Down)
            orders.set(own(1_000, 12))
            assertFalse(state.isFinished)
        }
    }

    @Test
    fun `after the process was killed, the ticket knows its numbers and what it has sent`() {
        orders.set(own(1_000, 10))
        orders.onAmend = { awaitCancellation() }
        val savedState = SavedStateHandle()
        amendTest(ticket(savedState)) {
            viewModel.typeLots("12")
            viewModel.place()
        }

        amendTest(ticket(savedState.restored())) {
            assertEquals("1000" to "12", digits)
            assertTrue(form.canPlace)
            orders.set(own(1_010, 10))
            assertEquals("1010" to "12", digits)
            assertFalse(state.isFinished)
            orders.set(own(1_000, 12))
            assertTrue(state.isFinished)
        }
        // It has arrived in the meantime. That needs no quote.
        amendTest(ticket(savedState.restored(), market = market())) { assertTrue(state.isFinished) }

        val otherState = SavedStateHandle()
        amendTest(ticket(otherState)) { viewModel.typePrice("1015") }
        orders.set(own(1_000, 11))
        amendTest(ticket(otherState.restored())) { assertEquals("1015" to "11", digits) }
    }

    // What is not there yet, or no longer

    @Test
    fun `an ended order cannot be changed, but a change on its way gets its answer first`() {
        listOf(
            own(1_000, 10, fills = listOf(1_000 to 10)),
            own(1_000, 10, fills = listOf(1_000 to 4), state = OrderState.Cancelled),
            // The change has not arrived, or it has and the order has ended after that.
            own(1_000, 10, state = OrderState.Expired),
            own(1_000, 12, state = OrderState.Expired),
            own(1_000, 12, fills = listOf(1_000 to 4), state = OrderState.Cancelled),
        ).forEach { ended ->
            val content = TicketContent.Ended("Banka Company", ended.placed.order)
            val savedState = SavedStateHandle()
            val answer = CompletableDeferred<OrderAnswer.ToAmend>()
            orders.onAmend = { answer.await() }
            orders.set(own(1_000, 10))
            amendTest(ticket(savedState)) {
                viewModel.typeLots("12")
                val sent = form.copy(canEdit = false)
                place()
                orders.set(ended)
                assertEquals(sent, form)

                answer.complete(OrderAnswer.NotOpen)
                assertEquals(TicketUiState(content, isFinished = false), state)
                place()
                assertEquals(content, state.content)
            }
            amendTest(ticket(savedState.restored())) {
                assertEquals(TicketUiState(content, isFinished = false), state)
            }
        }
        assertEquals(5, orders.amended.size)
    }

    @Test
    fun `a lost change that has filled is done, but not one that has expired`() = mapOf(
        own(1_000, 12, fills = listOf(1_000 to 12)) to true,
        own(1_000, 12, state = OrderState.Expired) to false,
    ).forEach { (arrived, isDone) ->
        orders.set(own(1_000, 10))
        amendTest(ticket()) {
            viewModel.typeLots("12")
            place(OrderAnswer.Unknown)
            orders.set(arrived)
            assertEquals(isDone, state.isFinished)
            // The user gets what the tap was for, or reads that the order has ended.
            assertEquals("${state.content}", isDone, state.content is Form)
        }
    }

    @Test
    fun `it is loading until the order is at the exchange and has a quote`() {
        val market = market()
        amendTest(ticket(market = market)) {
            assertEquals(TicketContent.Loading, state.content)
            market.downSince.value = Instant.fromEpochSeconds(0)
            assertEquals(TicketContent.NoConnection, state.content)
            orders.set(own(1_000, 10, state = OrderState.Sending))
            market.downSince.value = null
            market.setPrice(1_000)
            assertEquals(TicketContent.Loading, state.content)

            orders.set(own(1_000, 10))
            assertEquals("1000" to "10", digits)
        }
    }

    @Test
    fun `an id that no order has is a mistake of the caller`() {
        orders.setOrders(emptyList())
        val error = assertThrows(IllegalArgumentException::class.java) { amendTest(ticket()) {} }
        assertEquals("There is no order $ID", error.message)
    }

    /** One tap that gets this [answer]. */
    private fun ShownAmend.place(answer: OrderAnswer.ToAmend) {
        orders.onAmend = { answer }
        place()
    }

    private fun ticket(
        savedState: SavedStateHandle = SavedStateHandle(),
        market: MarketRepository = this.market,
    ) = AmendViewModel(ID.value, savedState, market, orders)

    private fun own(
        price: Int,
        lots: Int,
        side: Side = Buy,
        fills: List<Pair<Int, Int>> = emptyList(),
        state: OrderState? = null,
    ) = TestOrder(side, price, lots, fills, state, id = ID.value)

    private fun setPartlyFilledSell() = orders.set(
        TestOrder(Buy, 1_000, 10, fills = listOf(1_000 to 10)),
        own(1_100, 8, Sell, fills = listOf(1_105 to 1, 1_100 to 3)),
        TestOrder(Sell, 1_250, 2),
    )

    private val ShownAmend.digits get() = form.price.digits to form.lots.digits

    private companion object {
        val ID = ClientOrderId("own")
    }
}
