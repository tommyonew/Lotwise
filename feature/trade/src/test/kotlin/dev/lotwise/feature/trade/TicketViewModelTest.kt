package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.Side.Buy
import dev.lotwise.core.model.Side.Sell
import dev.lotwise.core.model.StockCode
import dev.lotwise.feature.trade.TicketContent.Form
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** What the ticket makes of the numbers in it, the market and the account. */
@OptIn(ExperimentalCoroutinesApi::class)
class TicketViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val market = market().apply { setPrice(1_000) }
    private val orders = FakeOrderRepository().apply { setOrders(emptyList()) }

    // Loading

    @Test
    fun `it is loading until the quote and the account are there, and starts with 1 lot`() =
        runTest {
            val market = market()
            val orders = FakeOrderRepository()
            ticket(Buy, price = null, market = market, orders = orders).uiState.test {
                assertEquals(TicketUiState(TicketContent.Loading, isFinished = false), awaitItem())

                market.setPrice(1_005)
                runCurrent()
                expectNoEvents()

                orders.setOrders(emptyList())
                val form = Form(
                    code = BANKA,
                    name = "Banka Company",
                    side = Buy,
                    price = input("1005"),
                    lots = input("1", canStepDown = false),
                    canUsePercent = true,
                    // 100 shares at 1,005. The fee is 100,500 × 0.0015 = 150.75.
                    amounts = Amounts(Rupiah(100_500), Rupiah(151), Rupiah(100_651)),
                    funds = Funds.Cash(available = Rupiah(100_000_000), held = Rupiah(0)),
                    isLinkUp = true,
                    canEdit = true,
                    message = null,
                )
                assertEquals(TicketUiState(form, isFinished = false), awaitItem())
                assertTrue(form.canPlace)
            }
        }

    @Test
    fun `without a quote, a lost connection is shown until the quote comes`() {
        val market = market()
        val orders = FakeOrderRepository()
        market.downSince.value = Instant.fromEpochSeconds(0)
        ticketTest(ticket(market = market, orders = orders)) {
            assertEquals(TicketContent.NoConnection, state.content)

            orders.setOrders(emptyList())
            assertEquals(TicketContent.NoConnection, state.content)

            market.downSince.value = null
            assertEquals(TicketContent.Loading, state.content)

            market.setPrice(1_005)
            assertEquals("1000", form.price.digits)
        }
    }

    @Test
    fun `with a quote, a lost connection keeps the ticket, but nothing can be placed`() =
        ticketTest(ticket()) {
            assertTrue(form.isLinkUp && form.canPlace)

            market.downSince.value = Instant.fromEpochSeconds(0)
            assertFalse(form.isLinkUp || form.canPlace)
            assertTrue(form.canEdit)

            market.downSince.value = null
            assertTrue(form.isLinkUp && form.canPlace)
        }

    // The connection to the exchange is open as long as somebody collects the stock.
    @Test
    fun `it follows the market for 5 seconds after the ticket has gone, so a rotation is no gap`() =
        runTest {
            val watchers = market.downSince.subscriptionCount
            ticket().uiState.test {
                runCurrent()
                cancelAndIgnoreRemainingEvents()
            }

            advanceTimeBy(5.seconds - 1.milliseconds)
            assertEquals(1, watchers.value)

            advanceTimeBy(2.milliseconds)
            assertEquals(0, watchers.value)
        }

    // The start price

    @Test
    fun `it starts with the given price, and never follows the market`() =
        ticketTest(ticket(price = 1_100)) {
            assertEquals("1100", form.price.digits)

            market.setPrice(1_010)
            assertEquals("1100", form.price.digits)
        }

    @Test
    fun `without a given price, it starts with the first last price and stays there`() =
        ticketTest(ticket(price = null)) {
            assertEquals("1000", form.price.digits)

            market.setPrice(1_010)
            assertEquals("1000", form.price.digits)

            viewModel.typePrice("")
            market.setPrice(1_015)
            assertEquals("", form.price.digits)
        }

    // Typing

    @Test
    fun `a field keeps only digits, at most nine, and no zeros in front`() = ticketTest(ticket()) {
        mapOf(
            "1005" to "1005",
            "1.005" to "1005",
            " -1a0,5\n" to "105",
            // Some keyboards type the digits of another script. These are 1, 2 and 3.
            "\u0661\u0662\u0663" to "123",
            "007" to "7",
            "000" to "0",
            "0" to "0",
            "999999999" to "999999999",
            "1234567890" to "123456789",
            "00001234567890" to "123456789",
            "abc" to "",
            "" to "",
        ).forEach { (typed, kept) ->
            assertEquals("Price from \"$typed\"", kept, viewModel.typePrice(typed))
            assertEquals("Lots from \"$typed\"", kept, viewModel.typeLots(typed))
            assertEquals("Price from \"$typed\"", kept, form.price.digits)
            assertEquals("Lots from \"$typed\"", kept, form.lots.digits)
        }
    }

    @Test
    fun `another side keeps the price and the lots`() = ticketTest(ticket()) {
        viewModel.typePrice("1010")
        viewModel.typeLots("7")

        viewModel.setSide(Sell)
        assertEquals(
            listOf(Sell, "1010", "7"),
            form.run {
                listOf(side, price.digits, lots.digits)
            },
        )

        viewModel.setSide(Buy)
        assertEquals(listOf(Buy, "1010", "7"), form.run { listOf(side, price.digits, lots.digits) })
    }

    // Value, fee, total, available and held

    /** The first example of SPEC.md §4.3. */
    @Test
    fun `a buy costs its value and the fee`() = ticketTest(ticket(Buy, price = 1_000)) {
        viewModel.typeLots("10")

        assertEquals(
            Amounts(value = Rupiah(1_000_000), fee = Rupiah(1_500), total = Rupiah(1_001_500)),
            form.amounts,
        )
    }

    /** The third example. The fee is 1,100,000 − 1,097,250. */
    @Test
    fun `a sell brings in its value without the fee`() {
        orders.set(TestOrder(Buy, 1_000, 10, fills = listOf(1_000 to 10)))
        ticketTest(ticket(Sell, price = 1_100)) {
            viewModel.typeLots("10")

            assertEquals(
                Amounts(value = Rupiah(1_100_000), fee = Rupiah(2_750), total = Rupiah(1_097_250)),
                form.amounts,
            )
            assertTrue(form.canPlace)
        }
    }

    @Test
    fun `a buy uses the available cash, and a sell the available lots of this stock`() {
        orders.set(
            // The second example of SPEC.md §4.3: it has cost 398,597 and still holds 600,900.
            TestOrder(Buy, 1_000, 10, fills = listOf(995 to 4)),
            TestOrder(Sell, 1_100, 3),
        )
        ticketTest(ticket(Buy)) {
            // 100,000,000 − 398,597 − 600,900
            assertEquals(Funds.Cash(Rupiah(99_000_503), held = Rupiah(600_900)), form.funds)

            viewModel.setSide(Sell)
            assertEquals(Funds.Stock(Lots(1), held = Lots(3)), form.funds)
        }
        market.setQuote(CACAO, stockQuote(64))
        ticketTest(ticket(Sell, code = CACAO)) {
            assertEquals(Funds.Stock(Lots(0), held = Lots(0)), form.funds)
        }
    }

    @Test
    fun `there are no amounts while the price or the lots are not valid by themselves`() =
        ticketTest(ticket(Buy, price = 1_000)) {
            // Too much for the cash, but both numbers are valid.
            viewModel.typeLots("50000")
            // 50,000 × 100 × 1,000, and a fee of 0.15%.
            assertEquals(
                Amounts(Rupiah(5_000_000_000), Rupiah(7_500_000), Rupiah(5_007_500_000)),
                form.amounts,
            )

            listOf("", "0", "50001", "999999999").forEach {
                viewModel.typeLots(it)
                assertNull("$it lots", form.amounts)
            }
            viewModel.typeLots("1")
            // Off its step, below and above the limits, and nothing.
            listOf("1003", "845", "1255", "", "0", "999999999").forEach {
                viewModel.typePrice(it)
                assertNull("At $it", form.amounts)
            }
        }

    // 25 / 50 / 75 / 100%

    @Test
    fun `the percent buttons of a buy set a part of the most lots that the cash is enough for`() =
        ticketTest(ticket(Buy, price = 1_005)) {
            // 993 lots cost 99,796,500 and a fee of 149,694.75, which is 99,946,195 together. One
            // lot more costs 100,046,846. A part of the cash instead would give 745 lots for 75%.
            assertPercent(25 to "248", 50 to "496", 75 to "744", 100 to "993")

            // SPEC.md §4.5
            viewModel.typePrice("1000")
            assertPercent(100 to "998")
            assertTrue(form.canPlace)
        }

    @Test
    fun `the percent buttons of a buy leave alone what open orders hold`() {
        orders.set(TestOrder(Buy, 1_000, 10, fills = listOf(995 to 4)))
        ticketTest(ticket(Buy, price = 1_005)) {
            // Available are 99,000,503. 983 lots cost 98,791,500 + 148,187, and 984 lots 99,040,338.
            assertPercent(100 to "983")
            assertTrue(form.canPlace)
        }
    }

    @Test
    fun `the percent buttons of a sell set a part of the available lots`() {
        orders.set(
            TestOrder(Buy, 1_000, 10, fills = listOf(1_000 to 10)),
            TestOrder(Sell, 1_100, 4),
        )
        ticketTest(ticket(Sell)) {
            // 6 lots are left: 1.5, 3, 4.5 and 6.
            assertPercent(25 to "1", 50 to "3", 75 to "4", 100 to "6")
            assertTrue(form.canPlace)

            // The price of a sell does not limit its lots.
            viewModel.typePrice("")
            assertPercent(50 to "3")
        }
    }

    @Test
    fun `a percent button sets at least 1 lot when 1 is possible`() {
        orders.set(
            TestOrder(Buy, 1_000, 10, fills = listOf(1_000 to 10)),
            TestOrder(Sell, 1_100, 8),
        )
        ticketTest(ticket(Sell)) {
            // 0.5, 1, 1.5 and 2
            assertPercent(25 to "1", 50 to "1", 75 to "1", 100 to "2")
        }
    }

    @Test
    fun `the percent buttons are off when not even 1 lot is possible`() {
        // This one holds 99,949,700, so 50,300 are left. 1 lot costs 100,150.
        orders.set(TestOrder(Buy, 1_000, 998))
        ticketTest(ticket(Buy, price = 1_000)) {
            assertPercentIsOff()

            // There is no position at all.
            viewModel.setSide(Sell)
            assertPercentIsOff()
        }
    }

    @Test
    fun `the percent buttons of a buy are off without a valid price`() = ticketTest(ticket(Buy)) {
        listOf("", "0", "1003", "845", "1255", "999999999").forEach {
            viewModel.typePrice(it)
            assertPercentIsOff()
        }
    }

    @Test
    fun `a percent button sets the lots only once`() = ticketTest(ticket(Buy, 1_000)) {
        assertPercent(100 to "998")

        viewModel.typePrice("850")
        orders.set(TestOrder(Buy, 1_000, 10))
        assertEquals("998", form.lots.digits)
    }

    // Step buttons

    /** The table of SPEC.md §4.1. */
    @Test
    fun `a step of the price is the one of its band, also over the edge of a band`() = listOf(
        Triple(199, 200, 198),
        Triple(200, 202, 199),
        Triple(500, 505, 498),
        Triple(2_000, 2_010, 1_995),
        Triple(5_000, 5_025, 4_990),
    ).forEach { (price, up, down) ->
        market.setPrice(price, reference = price)
        ticketTest(ticket(price = price)) {
            assertStep("$price", Step.Up, "$up")
            assertStep("$price", Step.Down, "$down")
        }
    }

    @Test
    fun `a price between two steps goes to the next valid one`() = ticketTest(ticket()) {
        assertStep("1003", Step.Up, "1005")
        assertStep("1003", Step.Down, "1000")
        assertStep("1249", Step.Up, "1250")
    }

    @Test
    fun `two quick steps move the price twice, although nothing is drawn in between`() =
        ticketTest(ticket(price = 1_000)) {
            viewModel.stepPrice(Step.Up)
            viewModel.stepPrice(Step.Up)
            viewModel.stepLots(Step.Up)
            viewModel.stepLots(Step.Up)

            assertEquals("1010", form.price.digits)
            assertEquals("3", form.lots.digits)
        }

    @Test
    fun `a step never leaves the daily limits`() = ticketTest(ticket()) {
        assertStep("1245", Step.Up, "1250")
        assertNoStep("1250", Step.Up)
        assertStep("1250", Step.Down, "1245")
        assertStep("855", Step.Down, "850")
        assertNoStep("850", Step.Down)
        assertStep("850", Step.Up, "855")
    }

    /** SPEC.md §4.2: for 198, the limits are 169 and 266. For the last price, they would be 213 and 312. */
    @Test
    fun `the daily limits come from the previous close, and not from the last price`() {
        market.setPrice(250, reference = 198)
        ticketTest(ticket(price = 250)) {
            assertStep("264", Step.Up, "266")
            assertNoStep("266", Step.Up)
            assertStep("170", Step.Down, "169")
            assertNoStep("169", Step.Down)

            viewModel.typePrice("168")
            assertProblems(price = listOf(OrderProblem.OutsideLimits(Price(169), Price(266))))
        }
    }

    @Test
    fun `from outside the daily limits, a step goes to the nearer one`() = ticketTest(ticket()) {
        listOf("0", "49", "100", "849").forEach { price ->
            Step.entries.forEach { assertStep(price, it, "850") }
        }
        listOf("1251", "5000", "999999999").forEach { price ->
            Step.entries.forEach { assertStep(price, it, "1250") }
        }
    }

    @Test
    fun `without a price, a step puts in the last price of now`() = ticketTest(ticket()) {
        market.setPrice(1_015)
        assertStep("", Step.Up, "1015")
        assertStep("", Step.Down, "1015")
    }

    @Test
    fun `a step of the lots is 1, from 1 to 50,000 and whatever the cash is`() =
        ticketTest(ticket(Buy, price = 1_000)) {
            mapOf("1" to "2", "998" to "999", "49999" to "50000", "" to "1", "0" to "1")
                .forEach { (lots, next) -> assertLotsStep(lots, Step.Up, next) }
            mapOf("2" to "1", "50000" to "49999", "50001" to "50000", "999999999" to "50000")
                .forEach { (lots, next) -> assertLotsStep(lots, Step.Down, next) }

            viewModel.typeLots("50000")
            assertFalse(form.lots.canStepUp)
            viewModel.stepLots(Step.Up)
            assertEquals("50000", form.lots.digits)

            viewModel.typeLots("1")
            assertFalse(form.lots.canStepDown)
            viewModel.stepLots(Step.Down)
            assertEquals("1", form.lots.digits)
        }

    // Problems

    @Test
    fun `a price between two steps is a problem of the price`() = ticketTest(ticket()) {
        viewModel.typePrice("1003")

        assertProblems(price = listOf(OrderProblem.OffStep(Price(1_000), Price(1_005))))
    }

    @Test
    fun `a price outside the daily limits is a problem of the price`() = ticketTest(ticket()) {
        val problem = OrderProblem.OutsideLimits(Price(850), Price(1_250))
        listOf("845", "1255", "").forEach {
            viewModel.typePrice(it)
            assertProblems(price = listOf(problem))
        }

        // The limits are those of now. For 1,200 they are 1,020 and 1,500.
        viewModel.typePrice("1255")
        market.setPrice(1_200, reference = 1_200)
        assertProblems()
    }

    @Test
    fun `too many or no lots are a problem of the lots`() = ticketTest(ticket(Buy, 1_000)) {
        val problem = OrderProblem.LotsOutOfRange(Lots(1), Lots(50_000))
        viewModel.typeLots("")
        assertProblems(lots = listOf(problem))

        viewModel.typeLots("50001")
        // 5,000,100,000 and a fee of 7,500,150, but there are only 100,000,000.
        val noCash = OrderProblem.NotEnoughCash(Rupiah(4_907_600_150), heldByOthers = Rupiah(0))
        assertProblems(lots = listOf(problem, noCash))
    }

    @Test
    fun `too little cash is a problem of the lots of a buy`() {
        orders.set(TestOrder(Buy, 1_000, 10, fills = listOf(995 to 4)))
        ticketTest(ticket(Buy, price = 1_000)) {
            viewModel.typeLots("989")

            // They cost 98,900,000 + 148,350. Available are 99,000,503.
            val missing = Rupiah(47_847)
            assertProblems(
                lots = listOf(OrderProblem.NotEnoughCash(missing, heldByOthers = Rupiah(600_900))),
            )
        }
    }

    @Test
    fun `too few lots are a problem of the lots of a sell`() {
        orders.set(
            TestOrder(Buy, 1_000, 10, fills = listOf(1_000 to 10)),
            TestOrder(Sell, 1_100, 4),
        )
        ticketTest(ticket(Sell)) {
            viewModel.typeLots("8")
            assertProblems(
                lots = listOf(OrderProblem.NotEnoughLots(Lots(2), heldByOthers = Lots(4))),
            )

            // The same lots are no problem for a buy.
            viewModel.setSide(Buy)
            assertProblems()
        }
    }

    @Test
    fun `every problem is there at the same time`() = ticketTest(ticket(Sell)) {
        viewModel.typePrice("1303")
        viewModel.typeLots("60000")

        assertProblems(
            price = listOf(
                OrderProblem.OffStep(Price(1_300), Price(1_305)),
                OrderProblem.OutsideLimits(Price(850), Price(1_250)),
            ),
            lots = listOf(
                OrderProblem.LotsOutOfRange(Lots(1), Lots(50_000)),
                OrderProblem.NotEnoughLots(Lots(60_000), heldByOthers = Lots(0)),
            ),
        )
    }

    @Test
    fun `no number and no button can break the ticket`() {
        // All cash is held, and there is no position.
        orders.set(TestOrder(Buy, 1_000, 998))
        ticketTest(ticket()) {
            val numbers = listOf("", "0", "1", "49", "50", "1000", "50000", "999999999")
            for (side in Side.entries) {
                for (price in numbers) {
                    for (lots in numbers) {
                        val buttons = listOf(
                            { viewModel.stepPrice(Step.Up) },
                            { viewModel.stepPrice(Step.Down) },
                            { viewModel.stepLots(Step.Up) },
                            { viewModel.stepLots(Step.Down) },
                            { viewModel.usePercent(100) },
                        )
                        for (button in buttons) {
                            viewModel.setSide(side)
                            viewModel.typePrice(price)
                            viewModel.typeLots(lots)
                            assertEquals(price to lots, form.price.digits to form.lots.digits)
                            button()
                            assertTrue(form.canEdit)
                        }
                    }
                }
            }
        }
    }

    private fun ticket(
        side: Side = Buy,
        price: Int? = 1_000,
        code: StockCode = BANKA,
        market: MarketRepository = this.market,
        orders: OrderRepository = this.orders,
    ) = TicketViewModel(code.value, side, price, SavedStateHandle(), market, orders)

    private fun input(digits: String, canStepDown: Boolean = true, canStepUp: Boolean = true) =
        NumberInput(digits, persistentListOf(), canStepDown, canStepUp)

    private fun ShownTicket.assertPercent(vararg expected: Pair<Int, String>) =
        expected.forEach { (percent, lots) ->
            assertTrue(form.canUsePercent)
            viewModel.usePercent(percent)
            assertEquals("$percent%", lots, form.lots.digits)
        }

    private fun ShownTicket.assertPercentIsOff() {
        viewModel.typeLots("7")
        assertFalse("At ${form.price.digits}", form.canUsePercent)
        viewModel.usePercent(100)
        assertEquals("At ${form.price.digits}", "7", form.lots.digits)
    }

    private fun ShownTicket.assertStep(price: String, step: Step, next: String) {
        viewModel.typePrice(price)
        assertTrue("$step from $price", form.price.canStep(step))
        viewModel.stepPrice(step)
        assertEquals("$step from $price", next, form.price.digits)
    }

    private fun ShownTicket.assertNoStep(price: String, step: Step) {
        viewModel.typePrice(price)
        assertFalse("$step from $price", form.price.canStep(step))
        viewModel.stepPrice(step)
        assertEquals("$step from $price", price, form.price.digits)
    }

    private fun ShownTicket.assertLotsStep(lots: String, step: Step, next: String) {
        viewModel.typeLots(lots)
        assertTrue("$step from $lots", form.lots.canStep(step))
        viewModel.stepLots(step)
        assertEquals("$step from $lots", next, form.lots.digits)
    }

    private fun NumberInput.canStep(step: Step) = when (step) {
        Step.Down -> canStepDown
        Step.Up -> canStepUp
    }

    private fun ShownTicket.assertProblems(
        price: List<OrderProblem> = emptyList(),
        lots: List<OrderProblem> = emptyList(),
    ) {
        assertEquals("Under the price", price, form.price.problems)
        assertEquals("Under the lots", lots, form.lots.problems)
        assertEquals(price.isEmpty() && lots.isEmpty(), form.canPlace)
    }
}
