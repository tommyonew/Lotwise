package dev.lotwise.core.model

import dev.lotwise.core.model.OrderState.Cancelled
import dev.lotwise.core.model.OrderState.Expired
import dev.lotwise.core.model.OrderState.Filled
import dev.lotwise.core.model.OrderState.Open
import dev.lotwise.core.model.OrderState.Partial
import dev.lotwise.core.model.OrderState.Rejected
import dev.lotwise.core.model.OrderState.Sending
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Orders and their states, SPEC.md §4.6. */
class OrderTest {
    @Test
    fun `every event in every state does what the diagram says`() {
        val events = mapOf(
            "accepted" to OrderEvent.Accepted,
            "refused" to OrderEvent.Refused,
            "fill some" to OrderEvent.Fill(Price(995), Lots(2)),
            "fill all" to OrderEvent.Fill(Price(995), Lots(6)),
            "cancel" to OrderEvent.Cancel,
            "session end" to OrderEvent.SessionEnd,
        )
        val table = DIAGRAM.trimIndent().lines().map { line -> line.split("|").map { it.trim() } }
        val columns = table.first().drop(1)
        val rows = table.drop(1).associate { it.first() to it.drop(1) }

        // A new state or a new kind of event fails here until the table has cells for it.
        assertEquals(OrderState.entries.map { it.name }, rows.keys.toList())
        assertEquals(events.keys.toList(), columns)
        assertEquals(
            OrderEvent::class.java.permittedSubclasses.toSet(),
            events.values.map { it.javaClass }.toSet(),
        )

        for ((state, cells) in rows) {
            assertEquals("cells for $state", columns.size, cells.size)
            for ((column, expected) in columns.zip(cells)) {
                val order = orderIn(OrderState.valueOf(state))
                val event = events.getValue(column)
                if (expected == "throws") {
                    assertIllegal(order, event)
                } else {
                    val next = order.after(event).state
                    assertEquals("$state, $column", OrderState.valueOf(expected), next)
                }
            }
        }
    }

    @Test
    fun `a fill adds its lots and its value`() {
        val open = order(Open, lots = 10, filled = 0, value = 0)

        // 4 lots at 995 are worth 398,000, and 6 lots at 1,000 are worth 600,000.
        val partial = open.after(OrderEvent.Fill(Price(995), Lots(4)))
        assertEquals(order(Partial, lots = 10, filled = 4, value = 398_000), partial)
        assertEquals(Lots(6), partial.remainingLots)

        val filled = partial.after(OrderEvent.Fill(Price(1_000), Lots(6)))
        assertEquals(order(Filled, lots = 10, filled = 10, value = 998_000), filled)
        assertEquals(Lots(0), filled.remainingLots)
    }

    @Test
    fun `lots already filled survive a cancel and an expiry`() {
        val partial = order(Partial, lots = 10, filled = 4, value = 398_000)

        assertEquals(
            order(Cancelled, lots = 10, filled = 4, value = 398_000),
            partial.after(OrderEvent.Cancel),
        )
        assertEquals(
            order(Expired, lots = 10, filled = 4, value = 398_000),
            partial.after(OrderEvent.SessionEnd),
        )
    }

    @Test
    fun `the answer of the exchange changes only the state`() {
        val sending = order(Sending, lots = 10, filled = 0, value = 0)

        assertEquals(
            order(Open, lots = 10, filled = 0, value = 0),
            sending.after(OrderEvent.Accepted),
        )
        assertEquals(
            order(Rejected, lots = 10, filled = 0, value = 0),
            sending.after(OrderEvent.Refused),
        )
    }

    @Test
    fun `a fill of nothing or of more than the remaining lots throws`() {
        assertThrows(IllegalArgumentException::class.java) { OrderEvent.Fill(Price(995), Lots(0)) }

        // Both have 6 lots left.
        assertIllegal(orderIn(Open), OrderEvent.Fill(Price(995), Lots(7)))
        assertIllegal(orderIn(Partial), OrderEvent.Fill(Price(995), Lots(7)))
    }

    @Test
    fun `an order holds cash or lots until its state is final`() {
        assertEquals(
            listOf(Filled, Cancelled, Expired, Rejected),
            OrderState.entries.filter { it.isFinal },
        )
        assertEquals(
            listOf(Sending, Open, Partial),
            OrderState.entries.filter { it.holdsCashOrLots },
        )
    }

    @Test
    fun `an order exists in every state, but only with filled lots that fit the state`() {
        val possible = mapOf(
            Sending to listOf(0),
            Open to listOf(0),
            Partial to listOf(1, 9),
            Filled to listOf(10),
            Cancelled to listOf(0, 1, 9),
            Expired to listOf(0, 1, 9),
            Rejected to listOf(0),
        )

        for (state in OrderState.entries) {
            for (filled in listOf(0, 1, 9, 10, 11)) {
                val create = { order(state, lots = 10, filled = filled, value = filled * 99_500L) }
                if (filled in possible.getValue(state)) {
                    assertEquals(Lots(filled), create().filledLots)
                } else {
                    assertThrows(
                        "$state with $filled of 10",
                        IllegalArgumentException::class.java,
                    ) {
                        create()
                    }
                }
            }
        }
    }

    @Test
    fun `filled lots have a value, and without them there is none`() {
        for ((filled, value) in listOf(0 to 1L, 0 to -1L, 4 to 0L, 4 to -398_000L)) {
            assertThrows("$filled lots for $value", IllegalArgumentException::class.java) {
                order(Cancelled, lots = 10, filled = filled, value = value)
            }
        }
    }

    @Test
    fun `an order of 0 lots cannot be created`() {
        for (state in OrderState.entries) {
            assertThrows("$state", IllegalArgumentException::class.java) {
                order(state, lots = 0, filled = 0, value = 0)
            }
        }
    }

    @Test
    fun `an order id is not blank`() {
        assertEquals("order-1", ClientOrderId("order-1").value)
        for (text in listOf("", " ")) {
            assertThrows("'$text'", IllegalArgumentException::class.java) { ClientOrderId(text) }
        }
    }

    /** Checks that [event] throws, that the message names both, and that [order] did not change. */
    private fun assertIllegal(order: Order, event: OrderEvent) {
        val before = order.copy()
        val name = "${order.state}, $event"

        val failure = assertThrows(name, IllegalStateException::class.java) { order.after(event) }

        val message = failure.message.orEmpty()
        assertTrue("$name: $message", order.state.name in message && event.toString() in message)
        assertEquals(name, before, order)
    }

    /** An order in this state. If it is not filled, it has 6 lots left. */
    private fun orderIn(state: OrderState): Order = when (state) {
        Sending, Open, Rejected -> order(state, lots = 6, filled = 0, value = 0)
        Partial, Cancelled, Expired -> order(state, lots = 10, filled = 4, value = 398_000)
        Filled -> order(state, lots = 10, filled = 10, value = 995_000)
    }

    private fun order(state: OrderState, lots: Int, filled: Int, value: Long) = Order(
        clientOrderId = ClientOrderId("order-1"),
        code = StockCode("ABCDE"),
        side = Side.Buy,
        limitPrice = Price(1_000),
        lots = Lots(lots),
        filledLots = Lots(filled),
        filledValue = Rupiah(value),
        state = state,
    )

    private companion object {
        /** The diagram of SPEC.md §4.6. A change without an arrow there throws. */
        const val DIAGRAM = """
                      | accepted | refused  | fill some | fill all | cancel    | session end
            Sending   | Open     | Rejected | throws    | throws   | throws    | throws
            Open      | throws   | throws   | Partial   | Filled   | Cancelled | Expired
            Partial   | throws   | throws   | Partial   | Filled   | Cancelled | Expired
            Filled    | throws   | throws   | throws    | throws   | throws    | throws
            Cancelled | throws   | throws   | throws    | throws   | throws    | throws
            Expired   | throws   | throws   | throws    | throws   | throws    | throws
            Rejected  | throws   | throws   | throws    | throws   | throws    | throws
        """
    }
}
