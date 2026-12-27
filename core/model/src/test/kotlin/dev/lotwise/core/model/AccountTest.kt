package dev.lotwise.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The account of SPEC.md §4.4, with numbers worked out by hand. It starts with 100,000,000. */
class AccountTest {
    private val trades = Trades()
    private val account: Account get() = trades.account()

    @Test
    fun `an account without orders has the starting cash and nothing else`() {
        assertEquals(Rupiah(100_000_000), account.cash)
        assertEquals(Rupiah(100_000_000), account.availableCash)
        assertEquals(Rupiah(0), account.heldCash)
        assertEquals(Rupiah(0), account.realisedProfit)
        assertEquals(emptyList<Position>(), account.positions)
        assertEquals(Position(CODE, Lots(0), Rupiah(0), Lots(0)), account.position(CODE))
        assertEquals(Lots(0), account.availableLots(CODE))
        assertEquals(Rupiah(0), account.unrealisedProfit(CODE, Price(1_000)))
    }

    @Test
    fun `buy, buy at another price, sell half, sell all`() {
        // Value 1,000,000 and fee 1,500.
        trades.buy(lots = 10, price = 1_000)
        assertAccount(cash = 98_998_500, lots = 10, basis = 1_001_500, realised = 0)

        // Value 1,100,000 and fee 1,650. The basis is 1,001,500 + 1,101,650.
        trades.buy(lots = 10, price = 1_100)
        assertAccount(cash = 97_896_850, lots = 20, basis = 2_103_150, realised = 0)

        // Value 1,200,000 and fee 3,000, so net 1,197,000. Half of the basis is 1,051,575.
        trades.sell(lots = 10, price = 1_200)
        assertAccount(cash = 99_093_850, lots = 10, basis = 1_051_575, realised = 145_425)

        // Value 900,000 and fee 2,250, so net 897,750. That is 153,825 less than the basis.
        trades.sell(lots = 10, price = 900)
        assertAccount(cash = 99_991_600, lots = 0, basis = 0, realised = -8_400)
        assertEquals(emptyList<Position>(), account.positions)
    }

    @Test
    fun `10 lots bought at 1,000 and sold at 1,100 make a profit of 95,750`() {
        trades.buy(lots = 10, price = 1_000)
        trades.sell(lots = 10, price = 1_100)

        assertAccount(cash = 100_095_750, lots = 0, basis = 0, realised = 95_750)
    }

    @Test
    fun `an open buy holds cash, and a fill below its limit frees some of it`() {
        trades.open("buy", Side.Buy, lots = 10, limit = 1_000)
        assertEquals(Rupiah(1_001_500), account.heldCash)
        assertEquals(Rupiah(98_998_500), account.availableCash)

        trades.fill("buy", lots = 4, price = 995)
        assertAccount(cash = 99_601_403, lots = 4, basis = 398_597, realised = 0)
        assertEquals(Rupiah(600_900), account.heldCash)
        assertEquals(Rupiah(99_000_503), account.availableCash)
    }

    @Test
    fun `an open sell holds the lots that are not sold yet`() {
        trades.buy(lots = 10, price = 1_000)
        trades.open("sell", Side.Sell, lots = 4, limit = 1_100)
        assertLots(owned = 10, held = 4, available = 6)

        trades.fill("sell", lots = 1, price = 1_100)
        assertLots(owned = 9, held = 3, available = 6)

        // It holds nothing of another stock, and no cash.
        assertEquals(Lots(0), account.availableLots(OTHER_CODE))
        assertEquals(Rupiah(0), account.heldCash)
    }

    @Test
    fun `an order holds cash or lots from sending until its state is final`() {
        for (state in OrderState.entries) {
            val filled = when (state) {
                OrderState.Sending, OrderState.Open, OrderState.Rejected -> 0
                OrderState.Partial, OrderState.Cancelled, OrderState.Expired -> 4
                OrderState.Filled -> 10
            }
            val holds = state in listOf(OrderState.Sending, OrderState.Open, OrderState.Partial)
            val stock = order("stock", Side.Buy, OrderState.Filled, filled = 10)
            val buy = order("buy", Side.Buy, state, filled)
            val sell = order("sell", Side.Sell, state, filled)
            val fills = listOf("stock" to 10, "buy" to filled, "sell" to filled)
                .filter { (_, lots) -> lots > 0 }
                .map { (id, lots) -> fill(id, lots) }

            val account = Account.of(listOf(stock, buy, sell), fills)

            // 10 lots at 1,000 cost 1,001,500, and 4 of them 400,600.
            val held = if (holds) 1_001_500L - filled * 100_150L else 0
            assertEquals("$state", Rupiah(held), account.heldCash)
            assertEquals("$state", Rupiah(held), buy.heldCash)
            assertEquals("$state", Rupiah(0), sell.heldCash)

            // The fills count in every state: the buy adds as many lots as the sell takes away.
            val heldLots = Lots(if (holds) 10 - filled else 0)
            assertEquals(
                "$state",
                Position(CODE, Lots(10), BASIS, heldLots),
                account.position(CODE),
            )
            assertEquals("$state", heldLots, sell.heldLots)
            assertEquals("$state", Lots(0), buy.heldLots)
        }
    }

    @Test
    fun `the fee of a fill depends on the earlier fills of its own order only`() {
        trades.open("a", Side.Buy, lots = 2, limit = 50)
        trades.open("b", Side.Buy, lots = 2, limit = 50)
        val charged = listOf("a", "b", "a", "b").map { id ->
            val before = account.cash
            trades.fill(id, lots = 1, price = 50)
            before - account.cash
        }

        // One lot is worth 5,000. The fee is 7.5, so 8, for one lot and 15 for two.
        assertEquals(listOf(5_008L, 5_008L, 5_007L, 5_007L).map { Rupiah(it) }, charged)
    }

    @Test
    fun `the order of the fills decides the basis that a sell removes`() {
        trades.buy(lots = 10, price = 1_000)
        trades.open("later", Side.Buy, lots = 10, limit = 1_100)
        trades.sell(lots = 10, price = 1_200)
        trades.fill("later", lots = 10, price = 1_100)

        // The trades of "buy, buy at another price, sell half", but with the sell before the second
        // buy. It removes all of 1,001,500, so the profit is 1,197,000 − 1,001,500. The cash is the
        // same as there.
        assertAccount(cash = 99_093_850, lots = 10, basis = 1_101_650, realised = 195_500)
    }

    @Test
    fun `half a rupiah of the removed basis rounds up`() {
        // 2 lots at 51: value 10,200 and fee 15.3, so the basis is 10,215.
        trades.buy(lots = 2, price = 51)
        trades.open("sell", Side.Sell, lots = 2, limit = 51)

        // Half of the basis is 5,107.5. The value is 5,100 and the fee 12.75, so net 5,087.
        trades.fill("sell", lots = 1, price = 51)
        assertAccount(cash = 99_994_872, lots = 1, basis = 5_107, realised = 5_087 - 5_108)

        // The fee of both lots is 25.5, so 26, and they bring in 10,174. That is 41 below 10,215.
        trades.fill("sell", lots = 1, price = 51)
        assertAccount(cash = 99_999_959, lots = 0, basis = 0, realised = -41)
    }

    @Test
    fun `the removed basis of several lots is rounded once`() {
        // 4 lots at 55: value 22,000 and fee 33, so the basis is 22,033.
        trades.buy(lots = 4, price = 55)

        // Half of the basis is 11,016.5, so 11,017 goes and 11,016 stays. Rounding each lot by
        // itself would remove 5,508 twice. The value is 11,000 and the fee 27.5, so net 10,972.
        trades.sell(lots = 2, price = 55)
        assertAccount(cash = 99_988_939, lots = 2, basis = 11_016, realised = -45)
    }

    @Test
    fun `selling lot by lot leaves a basis of exactly 0`() {
        // 7 lots at 51: value 35,700 and fee 53.55, so the basis is 35,754.
        trades.buy(lots = 7, price = 51)
        trades.open("sell", Side.Sell, lots = 7, limit = 51)

        val left = List(7) {
            trades.fill("sell", lots = 1, price = 51)
            account.position(CODE).basis.value
        }

        // Removed: 35,754 / 7 = 5,107.7, then 30,646 / 6 = 5,107.7, 25,538 / 5 = 5,107.6,
        // 20,430 / 4 = 5,107.5, 15,322 / 3 = 5,107.3, 10,215 / 2 = 5,107.5 and 5,107 / 1.
        assertEquals(listOf(30_646L, 25_538L, 20_430L, 15_322L, 10_215L, 5_107L, 0L), left)
    }

    @Test
    fun `the unrealised profit compares the last price with the basis, without a fee`() {
        trades.buy(lots = 10, price = 1_000)

        assertEquals(Rupiah(98_500), account.unrealisedProfit(CODE, Price(1_100)))
        assertEquals(Rupiah(-1_500), account.unrealisedProfit(CODE, Price(1_000)))
        assertEquals(Rupiah(98_500), account.position(CODE).unrealisedProfit(Price(1_100)))

        // Lots that an open sell holds are still in the position.
        trades.open("sell", Side.Sell, lots = 4, limit = 1_200)
        assertEquals(Rupiah(98_500), account.unrealisedProfit(CODE, Price(1_100)))
    }

    @Test
    fun `every stock has its own position, listed by code`() {
        trades.buy(lots = 1, price = 50, code = OTHER_CODE)
        trades.buy(lots = 10, price = 1_000)

        val expected = listOf(
            Position(CODE, Lots(10), BASIS, Lots(0)),
            Position(OTHER_CODE, Lots(1), Rupiah(5_008), Lots(0)),
        )
        assertEquals(expected, account.positions)
        assertEquals(expected, listOf(CODE, OTHER_CODE).map { account.position(it) })
    }

    @Test
    fun `nobody can change an account from outside`() {
        val orders = mutableListOf(order("buy", Side.Buy, OrderState.Filled, filled = 10))
        val fills = mutableListOf(fill("buy", 10))
        val account = Account.of(orders, fills)
        orders.clear()
        fills.clear()

        assertThrows(UnsupportedOperationException::class.java) {
            (account.positions as MutableList<Position>).clear()
        }
        assertEquals(listOf(Position(CODE, Lots(10), BASIS, Lots(0))), account.positions)
    }

    @Test
    fun `a fill has at least 1 lot, and a position holds no more lots than it has`() {
        assertImpossible { Fill(ClientOrderId("buy"), Price(1_000), Lots(0)) }
        assertImpossible { Position(CODE, Lots(3), Rupiah(3_000), heldLots = Lots(4)) }
    }

    @Test
    fun `fills that do not fit their orders throw`() {
        val order = order("buy", Side.Buy, OrderState.Partial, filled = 4)
        val fill = fill("buy", 4)

        assertEquals(Lots(4), Account.of(listOf(order), listOf(fill)).position(CODE).lots)
        // No such order, the same order twice, a missing fill, and the same fill twice.
        assertImpossible { Account.of(emptyList(), listOf(fill)) }
        assertImpossible { Account.of(listOf(order, order), listOf(fill)) }
        assertImpossible { Account.of(listOf(order), emptyList()) }
        assertImpossible { Account.of(listOf(order), listOf(fill, fill)) }
        // 12 of 10 lots: the order itself refuses the third fill.
        assertThrows(IllegalStateException::class.java) {
            Account.of(listOf(order), listOf(fill, fill, fill))
        }
        // The right number of lots, but at another price than the order says.
        assertImpossible { Account.of(listOf(order), listOf(fill.copy(price = Price(995)))) }
    }

    @Test
    fun `selling or holding more lots than there are throws`() {
        assertImpossibleAfter { sell(lots = 1, price = 1_000) }

        trades.buy(lots = 3, price = 1_000)
        assertImpossibleAfter { sell(lots = 4, price = 1_000) }
        assertImpossibleAfter { open("sell", Side.Sell, lots = 4, limit = 1_000) }
        // Enough lots in the end, but not yet when they are sold.
        assertImpossibleAfter {
            sell(lots = 4, price = 1_000)
            buy(lots = 1, price = 1_000)
        }
    }

    @Test
    fun `an order can use the cash to the last rupiah`() {
        // Value 51,000 and fee 76.5, so it costs 51,077. Then value 56,000 and fee 140, so net
        // 55,860. The cash is 4,783 more than at the start.
        trades.buy(lots = 10, price = 51)
        trades.sell(lots = 10, price = 56)
        assertEquals(Rupiah(100_004_783), account.cash)

        // Value 99,855,000 and fee 149,782.5, so it costs 100,004,783.
        trades.open("all", Side.Buy, lots = 19_971, limit = 50)
        assertEquals(Rupiah(100_004_783), account.heldCash)
        assertEquals(Rupiah(0), account.availableCash)

        trades.fill("all", lots = 19_971, price = 50)
        assertAccount(cash = 0, lots = 19_971, basis = 100_004_783, realised = 4_783)
        assertEquals(Rupiah(0), account.availableCash)
    }

    @Test
    fun `a fill may be worse than the limit, because an amend can change the limit after it`() {
        // 4 of 10 lots filled at 1,000 for 400,600. If the other 6 fill at 900, the order has the
        // value 940,000 and the fee 1,410. So it holds 941,410 − 400,600.
        val buy = order("buy", Side.Buy, OrderState.Partial, filled = 4)
            .copy(limitPrice = Price(900))
        val buying = Account.of(listOf(buy), listOf(fill("buy", 4)))
        assertEquals(Rupiah(99_599_400), buying.cash)
        assertEquals(Rupiah(540_810), buying.heldCash)

        // 10 lots for 1,001,500, and 4 of them sold at 1,000: value 400,000 and fee 1,000.
        val stock = order("stock", Side.Buy, OrderState.Filled, filled = 10)
        val sell = order("sell", Side.Sell, OrderState.Partial, filled = 4)
            .copy(limitPrice = Price(1_100))
        val selling = Account.of(listOf(stock, sell), listOf(fill("stock", 10), fill("sell", 4)))
        assertEquals(Rupiah(99_397_500), selling.cash)
        assertEquals(Position(CODE, Lots(6), Rupiah(600_900), Lots(6)), selling.position(CODE))
    }

    @Test
    fun `spending or holding more than the cash throws`() {
        // 998 lots at 1,000 cost 99,949,700. Of the other 50,300, one lot at 500 takes 50,075, and
        // one at 505 would take 50,576.
        trades.open("all", Side.Buy, lots = 998, limit = 1_000)
        assertImpossibleAfter { open("too much", Side.Buy, lots = 1, limit = 505) }
        val fits = trades.copy().apply { open("fits", Side.Buy, lots = 1, limit = 500) }
        assertEquals(Rupiah(225), fits.account().availableCash)

        trades.fill("all", lots = 998, price = 1_000)
        assertImpossibleAfter { buy(lots = 1, price = 505) }
        // Enough cash in the end, but not yet when it is spent.
        assertImpossibleAfter {
            buy(lots = 1, price = 505)
            sell(lots = 1, price = 1_000)
        }
    }

    @Test
    fun `a basis that is too large to divide throws instead of wrapping around`() {
        // The sell brings in about 4.3 × 10^15, and the second buy costs about 4.1 × 10^15.
        trades.buy(lots = 19_900, price = 50)
        trades.sell(lots = 19_900, price = 2_147_483_625)
        trades.buy(lots = 19_000, price = 2_147_483_625)
        assertEquals(Lots(19_000), account.position(CODE).lots)

        // 4.1 × 10^15 × 10,000 is more than the 9.2 × 10^18 that a Long holds.
        trades.sell(lots = 10_000, price = 50)
        assertThrows(ArithmeticException::class.java) { account }
    }

    private fun assertAccount(cash: Long, lots: Int, basis: Long, realised: Long) {
        assertEquals("cash", Rupiah(cash), account.cash)
        assertEquals("lots", Lots(lots), account.position(CODE).lots)
        assertEquals("basis", Rupiah(basis), account.position(CODE).basis)
        assertEquals("realised profit", Rupiah(realised), account.realisedProfit)
    }

    private fun assertLots(owned: Int, held: Int, available: Int) {
        assertEquals("owned", Lots(owned), account.position(CODE).lots)
        assertEquals("held", Lots(held), account.position(CODE).heldLots)
        assertEquals("available", Lots(available), account.availableLots(CODE))
    }

    /** Checks that there is no account after [more] orders and fills. */
    private fun assertImpossibleAfter(more: Trades.() -> Unit) {
        val next = trades.copy().apply(more)
        assertImpossible { next.account() }
    }

    private fun assertImpossible(create: () -> Any) {
        assertThrows(IllegalArgumentException::class.java) { create() }
    }

    /** An order of 10 lots at 1,000. */
    private fun order(id: String, side: Side, state: OrderState, filled: Int) = Order(
        clientOrderId = ClientOrderId(id),
        code = CODE,
        side = side,
        limitPrice = Price(1_000),
        lots = Lots(10),
        filledLots = Lots(filled),
        filledValue = Rupiah(filled * 100_000L),
        state = state,
    )

    private fun fill(id: String, lots: Int) = Fill(ClientOrderId(id), Price(1_000), Lots(lots))

    /** Orders at the exchange and their fills, written down as they happen. */
    private class Trades(
        private var orders: Map<ClientOrderId, Order> = emptyMap(),
        private var fills: List<Fill> = emptyList(),
    ) {
        fun account(): Account = Account.of(orders.values.toList(), fills)

        fun copy() = Trades(orders, fills)

        fun open(id: String, side: Side, lots: Int, limit: Int, code: StockCode = CODE) {
            val order = Order(
                clientOrderId = ClientOrderId(id),
                code = code,
                side = side,
                limitPrice = Price(limit),
                lots = Lots(lots),
                filledLots = Lots(0),
                filledValue = Rupiah(0),
                state = OrderState.Open,
            )
            orders = orders + (order.clientOrderId to order)
        }

        fun fill(id: String, lots: Int, price: Int) {
            val fill = Fill(ClientOrderId(id), Price(price), Lots(lots))
            val order = orders.getValue(fill.clientOrderId)
            orders = orders +
                (fill.clientOrderId to order.after(OrderEvent.Fill(fill.price, fill.lots)))
            fills = fills + fill
        }

        /** An order that fills completely at its limit. */
        fun buy(lots: Int, price: Int, code: StockCode = CODE) = trade(Side.Buy, lots, price, code)

        fun sell(lots: Int, price: Int) = trade(Side.Sell, lots, price, CODE)

        private fun trade(side: Side, lots: Int, price: Int, code: StockCode) {
            val id = "$side ${orders.size}"
            open(id, side, lots, price, code)
            fill(id, lots, price)
        }
    }

    private companion object {
        val CODE = StockCode("ABCDE")
        val OTHER_CODE = StockCode("VWXYZ")

        /** What 10 lots at 1,000 cost. */
        val BASIS = Rupiah(1_001_500)
    }
}
