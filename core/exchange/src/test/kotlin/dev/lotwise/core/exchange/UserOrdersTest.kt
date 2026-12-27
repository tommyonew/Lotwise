package dev.lotwise.core.exchange

import dev.lotwise.core.exchange.MarketUpdate.BookChanged
import dev.lotwise.core.exchange.MarketUpdate.OrderChanged
import dev.lotwise.core.exchange.RefusalReason.FilledLotsDiffer
import dev.lotwise.core.exchange.RefusalReason.LotsAlreadyFilled
import dev.lotwise.core.exchange.RefusalReason.LotsOutOfRange
import dev.lotwise.core.exchange.RefusalReason.OrderIsFinal
import dev.lotwise.core.exchange.RefusalReason.OutsideLimits
import dev.lotwise.core.exchange.RefusalReason.UnknownOrder
import dev.lotwise.core.exchange.RefusalReason.UnknownStock
import dev.lotwise.core.exchange.SubmitResult.Accepted
import dev.lotwise.core.exchange.SubmitResult.Refused
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderState
import dev.lotwise.core.model.OrderState.Cancelled
import dev.lotwise.core.model.OrderState.Expired
import dev.lotwise.core.model.OrderState.Filled
import dev.lotwise.core.model.OrderState.Open
import dev.lotwise.core.model.OrderState.Partial
import dev.lotwise.core.model.OrderState.Rejected
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The user's orders of SPEC.md §5.3 with an order book that the test writes.
 *
 * Each case runs for a buy, which takes offers, and for its mirror image, a sell, which takes bids.
 * Level 0 is a price of 1,000. Each further level is one price step worse for the user: 1,005 and
 * 1,010 for a buy, 995 and 990 for a sell.
 */
class UserOrdersTest {
    @Test
    fun `an order fills in full at the best price, whether that is its limit or better`() =
        bothSides {
            book = levels(5, 10)

            assertEquals(Accepted, submit("at the limit", price(0), 3))
            assertReports(
                OrderChanged(order("at the limit", Filled, price(0), 3, fill(1, price(0), 3))),
                BookChanged(CODE, levels(2, 10)),
            )
            assertEquals(Accepted, submit("better", price(1), 2))
            assertReports(
                OrderChanged(order("better", Filled, price(1), 2, fill(1, price(0), 2, later = 1))),
                BookChanged(CODE, levels(10, first = 1)),
            )
        }

    @Test
    fun `an order fills across two levels at their two prices`() = bothSides {
        book = levels(5, 10, 20)

        assertEquals(Accepted, submit("A", price(2), 12))

        val fills = arrayOf(fill(1, price(0), 5), fill(2, price(1), 7, later = 1))
        assertReports(
            OrderChanged(order("A", Filled, price(2), 12, *fills)),
            BookChanged(CODE, levels(3, 20, first = 1)),
        )
    }

    @Test
    fun `what does not fill stays open and fills in later steps`() = bothSides {
        book = levels(5, 10, 20)

        assertEquals(Accepted, submit("A", price(1), 30))
        val first = arrayOf(fill(1, price(0), 5), fill(2, price(1), 10, later = 1))
        assertReports(
            OrderChanged(order("A", Partial, price(1), 30, *first)),
            BookChanged(CODE, levels(20, first = 2)),
        )

        step(levels(20, first = 2))
        assertReports()

        step(levels(4, 9, first = 1))
        val second = fill(3, price(1), 4)
        assertReports(
            OrderChanged(order("A", Partial, price(1), 30, *first, second)),
            BookChanged(CODE, levels(9, first = 2)),
        )

        step(levels(50))
        val third = fill(4, price(0), 11)
        assertReports(
            OrderChanged(order("A", Filled, price(1), 30, *first, second, third)),
            BookChanged(CODE, levels(39)),
        )

        step(levels(50))
        assertReports()
    }

    @Test
    fun `an order waits while the best price is worse than its limit or nobody trades`() =
        bothSides {
            book = levels(5, first = 1)
            assertEquals(Accepted, submit("A", price(0), 5))
            assertReports(OrderChanged(order("A", Open, price(0), 5)))

            step(levels(5, first = 1))
            step(levels())
            assertReports()

            step(levels(5))
            assertReports(
                OrderChanged(order("A", Filled, price(0), 5, fill(1, price(0), 5))),
                BookChanged(CODE, levels()),
            )
        }

    @Test
    fun `a bad order is refused, stays known with its reason and never fills`() = bothSides {
        // The limits of 1,000 are 850 and 1,250.
        val cases = listOf(
            Triple(Price(845), 1, OutsideLimits),
            Triple(Price(1_255), 1, OutsideLimits),
            Triple(price(0), 0, LotsOutOfRange),
            Triple(price(0), 50_001, LotsOutOfRange),
        )
        for ((price, lots, reason) in cases) {
            val id = "$price, $lots"
            assertEquals(id, Refused(reason), submit(id, price, lots))
            assertReports(OrderChanged(order(id, Rejected, price, lots, reason = reason)))
        }

        val other = StockCode("OTHER")
        assertEquals(Refused(UnknownStock), submit("other", price(0), 1, code = other))
        val rejected = order("other", Rejected, price(0), 1, reason = UnknownStock)
        assertReports(OrderChanged(rejected.copy(code = other)))

        step(levels(50))
        assertReports()
    }

    @Test
    fun `both limits and both ends of the lots are allowed`() = bothSides {
        for ((price, lots) in listOf(850 to 1, 1_250 to 1, 1_000 to 50_000)) {
            assertEquals("$price, $lots", Accepted, submit("$price", Price(price), lots))
        }
    }

    @Test
    fun `an amend fills at once, and earlier fills stay although the new limit is better`() =
        bothSides {
            book = levels(5, 10, 20)
            submit("A", price(1), 30)
            val first = arrayOf(fill(1, price(0), 5), fill(2, price(1), 10, later = 1))
            forgetReports()

            assertEquals(Accepted, amend("A", knownFilled = 15, price(2), 40))
            val second = fill(3, price(2), 20, later = 2)
            assertReports(
                OrderChanged(order("A", Partial, price(2), 40, *first, second)),
                BookChanged(CODE, levels()),
            )

            // One lot more than the 35 that are filled.
            assertEquals(Accepted, amend("A", knownFilled = 35, price(0), 36))
            assertReports(OrderChanged(order("A", Partial, price(0), 36, *first, second)))

            step(levels(5, first = 1))
            assertReports()
            step(levels(5))
            val third = fill(4, price(0), 1)
            assertReports(
                OrderChanged(order("A", Filled, price(0), 36, *first, second, third)),
                BookChanged(CODE, levels(4)),
            )
        }

    @Test
    fun `a refused amend changes nothing`() = bothSides {
        book = levels(5)
        submit("A", price(0), 30)
        forgetReports()
        val before = find("A")
        book = levels(9)

        val cases = listOf(
            Triple(Price(845), 40, OutsideLimits),
            Triple(Price(1_255), 40, OutsideLimits),
            Triple(price(1), 0, LotsOutOfRange),
            Triple(price(1), 50_001, LotsOutOfRange),
            Triple(price(1), 4, LotsAlreadyFilled),
            Triple(price(1), 5, LotsAlreadyFilled),
        )
        for ((price, lots, reason) in cases) {
            assertEquals("$price, $lots", Refused(reason), amend("A", knownFilled = 5, price, lots))
        }

        assertReports()
        assertEquals(before, find("A"))
        assertEquals(levels(9), book)
    }

    @Test
    fun `an amend that is based on other filled lots is refused before everything else`() =
        bothSides {
            book = levels(5)
            submit("A", price(0), 30)
            forgetReports()
            val before = find("A")
            book = levels(9)

            // The app does not know the fill, or only a part of it, or it knows too much.
            for (known in listOf(0, 4, 6, 30)) {
                assertEquals("$known", Refused(FilledLotsDiffer), amend("A", known, price(1), 40))
            }
            // Each of these has another problem as well.
            for ((price, lots) in listOf(Price(845) to 40, price(1) to 0, price(1) to 5)) {
                val answer = amend("A", knownFilled = 4, price, lots)
                assertEquals("$price, $lots", Refused(FilledLotsDiffer), answer)
            }

            assertReports()
            assertEquals(before, find("A"))
            assertEquals(levels(9), book)

            // With the fill that it knows now, the same amend is accepted.
            assertEquals(Accepted, amend("A", knownFilled = 5, price(1), 40))
        }

    @Test
    fun `a cancel ends an order and keeps its filled lots`() = bothSides {
        book = levels(5)
        submit("partial", price(0), 30)
        submit("open", price(0), 30)
        val fill = fill(1, price(0), 5)
        forgetReports()

        assertEquals(Accepted, cancel("partial"))
        assertEquals(Accepted, cancel("open"))

        assertReports(
            OrderChanged(order("partial", Cancelled, price(0), 30, fill)),
            OrderChanged(order("open", Cancelled, price(0), 30)),
        )
        step(levels(50))
        assertReports()
    }

    @Test
    fun `an unknown or final order can be neither amended nor cancelled`() = bothSides {
        book = levels(5)
        submit("filled", price(0), 5)
        submit("cancelled", price(0), 5)
        cancel("cancelled")
        submit("rejected", price(0), 0)
        submit("expired", price(0), 5)
        orders.endSession(reports::add)
        val final = listOf("filled", "cancelled", "rejected", "expired")
        val before = final.map(::find)
        forgetReports()

        for ((id, reason) in final.map { it to OrderIsFinal } + ("unknown" to UnknownOrder)) {
            // One of them has 5 filled lots, but that it is final comes first.
            assertEquals(id, Refused(reason), amend(id, knownFilled = 0, price(1), 10))
            assertEquals(id, Refused(reason), cancel(id))
        }

        assertReports()
        assertEquals(before, final.map(::find))
        assertNull(find("unknown"))
    }

    @Test
    fun `at the end of a session open orders expire, and the next one has its own limits`() =
        bothSides {
            book = levels(8)
            submit("filled", price(0), 3)
            submit("partial", price(0), 30)
            submit("open", price(0), 30)
            submit("cancelled", price(0), 30)
            cancel("cancelled")
            val fill = fill(1, price(0), 5, later = 1)
            forgetReports()

            orders.endSession(reports::add)
            assertReports(
                OrderChanged(order("partial", Expired, price(0), 30, fill)),
                OrderChanged(order("open", Expired, price(0), 30)),
            )

            // From 1,020 to 1,500.
            limits = DailyLimits(Price(1_200))
            step(levels(50))
            orders.endSession(reports::add)
            assertReports()
            assertEquals(Refused(OutsideLimits), submit("old limits", Price(1_015), 1))
            assertEquals(Accepted, submit("new limits", Price(1_500), 1))
        }

    @Test
    fun `an id that is sent again gets the first answer and changes nothing`() = bothSides {
        book = levels(5, 10)
        submit("filled", price(0), 5)
        submit("open", price(0), 5)
        submit("cancelled", price(0), 5)
        cancel("cancelled")
        submit("rejected", price(0), 0)
        val answers = mapOf(
            "filled" to Accepted,
            "open" to Accepted,
            "cancelled" to Accepted,
            "rejected" to Refused(LotsOutOfRange),
        )
        val before = answers.keys.map(::find)
        forgetReports()

        for ((id, answer) in answers) {
            assertEquals(id, answer, submit(id, price(0), 5))
            // Alone, each of these two would get another answer or a fill.
            assertEquals(id, answer, submit(id, Price(845), 0))
            assertEquals(id, answer, submit(id, price(1), 7))
        }

        assertReports()
        assertEquals(before, answers.keys.map(::find))
        assertEquals(levels(10, first = 1), book)
    }

    @Test
    fun `orders are served in the order in which they came in, also after an amend`() = bothSides {
        book = levels(5, first = 2)
        submit("A", price(0), 4)
        // A better limit for the market does not put an order in front.
        submit("B", price(1), 4)
        submit("C", price(1), 4)
        amend("A", knownFilled = 0, price(0), 6)
        forgetReports()

        step(levels(9, first = 0))

        // B gets only what A has left, and C gets nothing.
        assertReports(
            OrderChanged(order("A", Filled, price(0), 6, fill(1, price(0), 6))),
            BookChanged(CODE, levels(3)),
            OrderChanged(order("B", Partial, price(1), 4, fill(1, price(0), 3, later = 1))),
            BookChanged(CODE, levels()),
        )
        assertEquals(order("C", Open, price(1), 4), find("C"))
    }

    @Test
    fun `a buy and a sell of the user do not trade with each other`() {
        for (first in Side.entries) {
            val script = Script(first)
            script.submit("first", Price(1_000), 5)
            script.submit("second", Price(1_000), 5, side = Side.entries.single { it != first })
            script.step(script.levels())

            for (id in listOf("first", "second")) assertEquals(Open, script.find(id)?.state)
        }
    }

    @Test
    fun `fills stay 1 millisecond apart until the clock has caught up with them`() = bothSides {
        val start = now
        // What the clock says, and the time that the fill gets, both from the start on.
        val times = listOf(
            0.milliseconds to 0.milliseconds,
            // The database keeps only whole milliseconds, so a smaller distance would get lost.
            900.microseconds to 1.milliseconds,
            1_999.microseconds to 2.milliseconds,
            // The clock is set back, and goes on from there.
            (-1).hours to 3.milliseconds,
            (-1).hours + 250.milliseconds to 4.milliseconds,
            // It is right again, but the last fill is still too close.
            4_999.microseconds to 5.milliseconds,
            6.milliseconds to 6.milliseconds,
            7_500.microseconds to 7_500.microseconds,
            250.milliseconds to 250.milliseconds,
        )
        for ((index, time) in times.withIndex()) {
            val (clock, expected) = time
            now = start + clock
            // New orders and market steps take turns.
            val isStep = index % 2 == 1
            book = if (isStep) levels() else levels(1)
            submit("$index", price(0), 1)
            if (isStep) {
                book = levels(1)
                orders.match(CODE, now, reports::add)
            }

            assertEquals("$time", start + expected, find("$index")?.fills?.single()?.at)
        }
    }

    @Test
    fun `the end of a session between two fills changes nothing about their times`() = bothSides {
        book = levels(1)
        submit("A", price(0), 1)
        orders.endSession(reports::add)
        book = levels(1)
        submit("B", price(0), 1)

        assertEquals(listOf(fill(1, price(0), 1)), find("A")?.fills)
        assertEquals(listOf(fill(1, price(0), 1, later = 1)), find("B")?.fills)
    }

    @Test
    fun `a request without a fill uses up no time`() = bothSides {
        fun sendWithoutFill(id: String) {
            assertEquals(Accepted, submit("open $id", price(0), 5))
            assertEquals(Accepted, submit("open $id", price(0), 5))
            assertEquals(Refused(LotsOutOfRange), submit("refused $id", price(0), 0))
            assertEquals(Accepted, amend("open $id", knownFilled = 0, price(0), 6))
            assertEquals(Refused(LotsOutOfRange), amend("open $id", knownFilled = 0, price(0), 0))
            orders.match(CODE, now, reports::add)
            assertEquals(Accepted, cancel("open $id"))
        }

        sendWithoutFill("1")
        book = levels(1)
        submit("A", price(0), 1)
        sendWithoutFill("2")
        book = levels(1)
        submit("B", price(0), 1)

        assertEquals(listOf(fill(1, price(0), 1)), find("A")?.fills)
        assertEquals(listOf(fill(1, price(0), 1, later = 1)), find("B")?.fills)
    }

    @Test
    fun `an order that was read or reported before never changes`() = bothSides {
        book = levels(5)
        submit("A", price(0), 30)
        val early = checkNotNull(find("A"))
        val fill = fill(1, price(0), 5)

        step(levels(5))
        cancel("A")

        assertEquals(order("A", Partial, price(0), 30, fill), early)
        val fills = checkNotNull(find("A")).fills
        assertThrows(UnsupportedOperationException::class.java) {
            (fills as MutableList<RemoteFill>).clear()
        }
    }

    private fun bothSides(test: Script.() -> Unit) {
        for (side in Side.entries) Script(side).test()
    }

    /** A stock whose book is written by the test, and the user's orders on this [side] of it. */
    private class Script(private val side: Side) : TradedStock {
        override var limits = DailyLimits(Price(1_000))

        override var book = levels()

        val orders = UserOrders(mapOf(CODE to this))

        val reports = mutableListOf<MarketUpdate>()

        var now = Instant.parse("2026-12-27T10:00:00Z")

        override fun take(trade: Trade) {
            book = book.after(trade)
        }

        fun price(level: Int) = Price(1_000 + if (side == Side.Buy) 5 * level else -5 * level)

        /**
         * A book with these [lots], level by level from [first] on. It also has a level on the
         * other side, which no order of this side may touch.
         */
        fun levels(vararg lots: Int, first: Int = 0): OrderBook {
            val taken = lots.mapIndexed { index, it -> BookLevel(price(first + index), Lots(it)) }
            val others = listOf(BookLevel(price(-1), Lots(7)))
            return if (side == Side.Buy) OrderBook(others, taken) else OrderBook(taken, others)
        }

        fun submit(
            id: String,
            price: Price,
            lots: Int,
            code: StockCode = CODE,
            side: Side = this.side,
        ): SubmitResult {
            val request = OrderRequest(ClientOrderId(id), code, side, price, Lots(lots))
            return orders.submit(request, now, reports::add)
        }

        fun amend(id: String, knownFilled: Int, price: Price, lots: Int): SubmitResult =
            orders.amend(
                ClientOrderId(id),
                Lots(knownFilled),
                price,
                Lots(lots),
                now,
                reports::add,
            )

        fun cancel(id: String): SubmitResult = orders.cancel(ClientOrderId(id), reports::add)

        fun find(id: String): RemoteOrder? = orders.find(ClientOrderId(id))

        /** A market step that leaves this [book]. */
        fun step(book: OrderBook) {
            now += 250.milliseconds
            this.book = book
            orders.match(CODE, now, reports::add)
        }

        fun order(
            id: String,
            state: OrderState,
            price: Price,
            lots: Int,
            vararg fills: RemoteFill,
            reason: RefusalReason? = null,
        ) = RemoteOrder(
            ClientOrderId(id),
            CODE,
            side,
            price,
            Lots(lots),
            state,
            reason,
            fills.toList(),
        )

        /** A fill of this moment, or so many milliseconds [later] than the clock says. */
        fun fill(fillNo: Int, price: Price, lots: Int, later: Int = 0) =
            RemoteFill(fillNo, price, Lots(lots), now + later.milliseconds)

        /** Checks everything that was reported since the last call. */
        fun assertReports(vararg expected: MarketUpdate) {
            assertEquals(expected.toList(), reports)
            for ((order) in expected.filterIsInstance<OrderChanged>()) {
                assertEquals(order, orders.find(order.clientOrderId))
            }
            expected.filterIsInstance<BookChanged>().lastOrNull()?.let {
                assertEquals(it.book, book)
            }
            forgetReports()
        }

        fun forgetReports() = reports.clear()
    }

    private companion object {
        val CODE = StockCode("ABCDE")
    }
}
