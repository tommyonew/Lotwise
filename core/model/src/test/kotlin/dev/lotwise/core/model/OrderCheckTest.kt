package dev.lotwise.core.model

import dev.lotwise.core.model.OrderProblem.LotsOutOfRange
import dev.lotwise.core.model.OrderProblem.NotEnoughCash
import dev.lotwise.core.model.OrderProblem.NotEnoughLots
import dev.lotwise.core.model.OrderProblem.OffStep
import dev.lotwise.core.model.OrderProblem.OutsideLimits
import dev.lotwise.core.model.Side.Buy
import dev.lotwise.core.model.Side.Sell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The order checks and the amend of SPEC.md §4.5, with numbers worked out by hand. */
class OrderCheckTest {
    // 20 lots bought at 1,200 cost 2,400,000 + 3,600. Sold at 1,280 they bring in 2,560,000 − 6,400.
    // So the cash is 100,150,000, which is exactly the cost of 1,000 lots at 1,000.
    private val profit = arrayOf(
        order(Buy, lots = 20, price = 1_200, filled = 20, code = OTHER_CODE),
        order(Sell, lots = 20, price = 1_280, filled = 20, code = OTHER_CODE),
    )
    private val cash = account(*profit)

    // One lot sold at the highest price brings in more than 200,000,000,000.
    private val fortune = arrayOf(
        order(Buy, lots = 1, price = 50, filled = 1, code = OTHER_CODE),
        order(Sell, lots = 1, price = 2_147_483_625, filled = 1, code = OTHER_CODE),
    )

    // 10 lots, of which an open sell holds 4.
    private val stock = account(
        order(Buy, lots = 10, price = 1_000, filled = 10),
        order(Sell, lots = 4, price = 1_100),
    )

    @Test
    fun `an order has 1 to 50,000 lots`() {
        val rich = account(*fortune)
        for (lots in listOf(1, 50_000)) {
            assertProblems(buy(lots, 1_000), rich)
        }
        for (lots in listOf(0, 50_001)) {
            assertProblems(buy(lots, 1_000), rich, LotsOutOfRange(Lots(1), Lots(50_000)))
        }
    }

    @Test
    fun `a price off its step has a valid price below and above it`() {
        assertProblems(buy(1, 1_005), cash)
        assertProblems(buy(1, 1_003), cash, OffStep(Price(1_000), Price(1_005)))
        // Next to a band edge, the two sides have different steps.
        for ((price, below, above) in listOf(
            Triple(499, 498, 500),
            Triple(1_999, 1_995, 2_000),
            Triple(4_995, 4_990, 5_000),
            Triple(5_010, 5_000, 5_025),
        )) {
            val expected = OffStep(Price(below), Price(above))
            assertProblems(buy(1, price), cash, expected, reference = above)
        }
    }

    @Test
    fun `both limits are allowed, and the price as typed is compared with them`() {
        val outside = OutsideLimits(Price(850), Price(1_250))
        assertProblems(buy(1, 850), cash)
        assertProblems(buy(1, 1_250), cash)
        assertProblems(buy(1, 845), cash, outside)
        assertProblems(buy(1, 1_255), cash, outside)
        // Rounded towards the reference, both would be inside.
        assertProblems(buy(1, 848), cash, OffStep(Price(845), Price(850)), outside)
        assertProblems(buy(1, 1_253), cash, OffStep(Price(1_250), Price(1_255)), outside)
    }

    @Test
    fun `a price below 50 is outside the limits, but not off its step`() {
        // 85% of 50 is less than 50. 135% is 67.5.
        assertProblems(buy(1, 50), cash, reference = 50)
        for (price in listOf(49, 1, 0, -1, Int.MIN_VALUE)) {
            val outside = OutsideLimits(Price(50), Price(67))
            assertProblems(buy(1, price), cash, outside, reference = 50)
        }
        // It costs nothing, so only the 50,000 lots of one order are a limit.
        assertEquals(Lots(50_000), maxOrderLots(buy(1, 0), cash))
    }

    @Test
    fun `a buy can use the last rupiah, and not one more`() {
        assertProblems(buy(1_000, 1_000), cash)
        // Value 100,100,000 and fee 150,150.
        val missing = NotEnoughCash(Rupiah(100_150), heldByOthers = Rupiah(0))
        assertProblems(buy(1_001, 1_000), cash, missing)
        // Value 5,000,100,000 and fee 7,500,150. Too many lots do not hide what is missing.
        val range = LotsOutOfRange(Lots(1), Lots(50_000))
        val muchMissing = NotEnoughCash(Rupiah(4_907_450_150), heldByOthers = Rupiah(0))
        assertProblems(buy(50_001, 1_000), cash, range, muchMissing)

        // The open buy has the value 285,000 and the fee 427.5, so it leaves 99,864,572. The new one
        // has the value 99,715,000 and the fee 149,572.5, so it costs 99,864,573.
        val less = account(*profit, order(Buy, lots = 3, price = 950))
        assertProblems(buy(1_078, 925), less, NotEnoughCash(Rupiah(1), Rupiah(285_428)))
        assertProblems(buy(1_077, 925), less)
    }

    @Test
    fun `a sell can use all available lots of its stock, and not one more`() {
        assertProblems(sell(6, 1_000), stock)
        assertProblems(sell(7, 1_000), stock, NotEnoughLots(Lots(1), heldByOthers = Lots(4)))

        val other = OrderDraft.New(OTHER_CODE, Sell, 1_000, Lots(1))
        assertProblems(other, stock, NotEnoughLots(Lots(1), heldByOthers = Lots(0)))
    }

    @Test
    fun `several problems come together and in order`() {
        val offStep = OffStep(Price(1_250), Price(1_255))
        val outside = OutsideLimits(Price(850), Price(1_250))

        // Value 125,300,000 and fee 187,950, for the price as typed.
        val noCash = NotEnoughCash(Rupiah(25_337_950), Rupiah(0))
        assertProblems(buy(1_000, 1_253), cash, offStep, outside, noCash)

        val lots = LotsOutOfRange(Lots(1), Lots(50_000))
        val noLots = NotEnoughLots(Lots(49_995), Lots(4))
        assertProblems(sell(50_001, 1_253), stock, lots, offStep, outside, noLots)
    }

    @Test
    fun `the largest numbers that fit an Int are problems and not errors`() {
        val most = Int.MAX_VALUE
        val lots = LotsOutOfRange(Lots(1), Lots(50_000))
        // The next step after 2,147,483,625 does not fit an Int.
        val offStep = OffStep(Price(2_147_483_625), above = null)
        val outside = OutsideLimits(Price(850), Price(1_250))

        val tooLarge = NotEnoughCash(missing = null, heldByOthers = Rupiah(0))
        assertProblems(buy(most, most), cash, lots, offStep, outside, tooLarge)
        // The value of about 2.1 × 10^18 fits a Long, but 15 times that, for the fee, does not.
        assertProblems(buy(10_000_000, most), cash, lots, offStep, outside, tooLarge)
        val noLots = NotEnoughLots(Lots(most), Lots(0))
        assertProblems(sell(most, most), cash, lots, offStep, outside, noLots)

        // Up to 50,000 lots the amount is always known: here the value is 10,737,418,235,000,000
        // and the fee 16,106,127,352,500.
        val missing = NotEnoughCash(Rupiah(10_753_524_262_202_500), Rupiah(0))
        assertProblems(buy(50_000, most), cash, offStep, outside, missing)

        val lastStep = OffStep(Price(2_147_483_600), Price(2_147_483_625))
        assertProblems(sell(1, most - 23), stock, lastStep, outside)
    }

    @Test
    fun `an amend can raise an order that already holds all the cash`() {
        // Both are worth 100,000,000 and cost 100,150,000.
        val order = order(Buy, lots = 800, price = 1_250)
        val account = account(*profit, order)
        assertEquals(Rupiah(0), account.availableCash)

        assertProblems(amend(order, 1_000, 1_000), account)
        val missing = NotEnoughCash(Rupiah(100_150), heldByOthers = Rupiah(0))
        assertProblems(amend(order, 1_001, 1_000), account, missing)
    }

    @Test
    fun `an amend has every problem that a new order can have`() {
        // The order holds all of the 100,150,000.
        val order = order(Buy, lots = 800, price = 1_250)
        val account = account(*profit, order)

        // Value 6,265,125,300 and fee 9,397,687.95, so it costs 6,274,522,988.
        assertProblems(
            amend(order, 50_001, 1_253),
            account,
            LotsOutOfRange(Lots(1), Lots(50_000)),
            OffStep(Price(1_250), Price(1_255)),
            OutsideLimits(Price(850), Price(1_250)),
            NotEnoughCash(Rupiah(6_174_372_988), heldByOthers = Rupiah(0)),
        )
    }

    @Test
    fun `the fee of an amended buy runs on the total of the order`() {
        // The filled lot cost 6,200 + 9, and the other one holds 12,400 + 19 − 6,209 = 6,210. The
        // other orders hold 99,981,000 + 149,972 and 6,500 + 10. That leaves 99 of 100,150,000.
        val order = order(Buy, lots = 2, price = 62, filled = 1)
        val others =
            arrayOf(order(Buy, lots = 1_058, price = 945), order(Buy, lots = 1, price = 65))
        val account = account(*profit, order, *others)
        assertEquals(Rupiah(99), account.availableCash)

        // So the amend can use 6,309. At 63 it needs 12,500 + 19 − 6,209 = 6,310, although a new
        // order for one lot would cost 6,300 + 9.
        assertProblems(amend(order, 2, 62), account, reference = 60)
        val missing = NotEnoughCash(Rupiah(1), heldByOthers = Rupiah(100_137_482))
        assertProblems(amend(order, 2, 63), account, missing, reference = 60)

        assertEquals(Lots(2), maxOrderLots(amend(order, 9, 62), account))
        assertEquals(Lots(0), maxOrderLots(amend(order, 9, 63), account))
    }

    @Test
    fun `an amended sell can use its own lots, but not those of other orders`() {
        // 2 of 10 lots are sold. The order holds 3 of the other 8, and another order holds 4.
        val order = order(Sell, lots = 5, price = 1_100, filled = 2)
        val account = account(
            order(Buy, lots = 10, price = 1_000, filled = 10),
            order,
            order(Sell, lots = 4, price = 1_100),
        )

        assertProblems(amend(order, 6, 1_000), account)
        val missing = NotEnoughLots(Lots(1), heldByOthers = Lots(4))
        assertProblems(amend(order, 7, 1_000), account, missing)
        assertEquals(Lots(6), maxOrderLots(amend(order, 9, 1_000), account))
    }

    @Test
    fun `the own lots of an amended sell are not held by others before its first fill`() {
        val order = order(Sell, lots = 5, price = 1_100)
        val account = account(
            order(Buy, lots = 10, price = 1_000, filled = 10),
            order,
            order(Sell, lots = 4, price = 1_100),
        )

        val missing = NotEnoughLots(Lots(1), heldByOthers = Lots(4))
        assertProblems(amend(order, 7, 1_000), account, missing)
    }

    @Test
    fun `an amend must have more lots than are filled`() {
        val order = order(Buy, lots = 10, price = 1_000, filled = 4)
        val account = account(*fortune, order)

        for (lots in listOf(5, 50_000)) {
            assertProblems(amend(order, lots, 1_000), account)
        }
        for (lots in listOf(0, 4, 50_001)) {
            val range = LotsOutOfRange(Lots(5), Lots(50_000))
            assertProblems(amend(order, lots, 1_000), account, range)
        }
        // The filled lots count towards the 50,000.
        assertEquals(Lots(50_000), maxOrderLots(amend(order, 5, 1_000), account))
    }

    @Test
    fun `only an order that is open at the exchange can be amended`() {
        val open = order(Buy, lots = 10, price = 1_000)
        val partial = order(Buy, lots = 10, price = 1_000, filled = 4)
        val filled = order(Buy, lots = 10, price = 1_000, filled = 10)

        assertEquals(listOf(CODE, Buy), amend(open, 1, 1_000).run { listOf(code, side) })
        amend(partial, 5, 1_000)
        val others = listOf(
            filled,
            open.copy(state = OrderState.Sending),
            open.copy(state = OrderState.Rejected),
            partial.copy(state = OrderState.Cancelled),
            partial.copy(state = OrderState.Expired),
        )
        for (order in others) {
            assertImpossible { amend(order, 20, 1_000) }
        }
    }

    @Test
    fun `an amend of an order that the account does not hold throws`() {
        for (side in Side.entries) {
            val draft = amend(order(side, lots = 5, price = 1_000), 1, 1_000)
            assertImpossible { checkOrder(draft, stock, DailyLimits(Price(1_000))) }
        }
    }

    @Test
    fun `the most lots are those that fit the cash, the stock and one order`() {
        assertEquals(Lots(1_000), maxOrderLots(buy(0, 1_000), cash))
        // 798 lots cost 99,989,400 + 149,984, and 799 cost 100,114,700 + 150,172.
        assertEquals(Lots(798), maxOrderLots(buy(1, 1_253), cash))
        assertEquals(Lots(0), maxOrderLots(buy(1, Int.MAX_VALUE), cash))
        assertEquals(Lots(6), maxOrderLots(sell(1, 1_000), stock))
        assertEquals(Lots(0), maxOrderLots(sell(1, 1_000), cash))

        val rich = account(
            *fortune,
            order(Buy, lots = 50_000, price = 1_000, filled = 50_000),
            order(Buy, lots = 1, price = 1_000, filled = 1),
        )
        assertEquals(Lots(50_000), maxOrderLots(buy(1, 1_000), rich))
        assertEquals(Lots(50_000), maxOrderLots(sell(1, 1_000), rich))
    }

    private fun assertProblems(
        draft: OrderDraft,
        account: Account,
        vararg expected: OrderProblem,
        reference: Int = 1_000,
    ) {
        val problems = checkOrder(draft, account, DailyLimits(Price(reference)))
        assertEquals("$draft", expected.toList(), problems)
    }

    private fun assertImpossible(create: () -> Any) {
        assertThrows(IllegalArgumentException::class.java) { create() }
    }

    private fun buy(lots: Int, price: Int) = OrderDraft.New(CODE, Buy, price, Lots(lots))

    private fun sell(lots: Int, price: Int) = OrderDraft.New(CODE, Sell, price, Lots(lots))

    private fun amend(order: Order, lots: Int, price: Int) =
        OrderDraft.Amend(order, price, Lots(lots))

    /** An order at the exchange. What is [filled] of it was filled at its limit [price]. */
    private fun order(side: Side, lots: Int, price: Int, filled: Int = 0, code: StockCode = CODE) =
        Order(
            clientOrderId = ClientOrderId("$side $lots $code at $price"),
            code = code,
            side = side,
            limitPrice = Price(price),
            lots = Lots(lots),
            filledLots = Lots(filled),
            filledValue = Price(price) * Lots(filled),
            state = when (filled) {
                0 -> OrderState.Open
                lots -> OrderState.Filled
                else -> OrderState.Partial
            },
        )

    /** The account with these orders, which were filled one after the other. */
    private fun account(vararg orders: Order): Account {
        val fills = orders.filter { it.filledLots > Lots(0) }
            .map { Fill(it.clientOrderId, it.limitPrice, it.filledLots) }
        return Account.of(orders.toList(), fills)
    }

    private companion object {
        val CODE = StockCode("ABCDE")
        val OTHER_CODE = StockCode("VWXYZ")
    }
}
