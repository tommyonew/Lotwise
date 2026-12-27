package dev.lotwise.core.model

import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The order checks of SPEC.md §4.5 against the account itself, over 1,000 random histories. */
class OrderCheckPropertyTest {
    @Test
    fun `the most lots have no problem, and one lot more has one`() = checkDrafts { draft, _ ->
        val most = maxOrderLots(draft, account)

        if (most > Lots(0)) assertEquals("$draft", emptyList<OrderProblem>(), problems(draft, most))
        val next = maxOf(most, draft.filledLots()) + Lots(1)
        assertTrue("$next of $draft", problems(draft, next).isNotEmpty())
        "${draft.kind()} ${if (most > Lots(0)) "possible" else "impossible"}"
    }

    @Test
    fun `an order has no problem exactly when the account can hold it`() =
        checkDrafts { draft, anyLots ->
            // Close to the edge half of the time.
            val most = maxOrderLots(draft, account)
            val lots = if (anyLots.value % 2 == 0) most + Lots(anyLots.value % 3) else anyLots
            if (lots <= draft.filledLots() || lots > Lots(50_000)) return@checkDrafts null

            val problems = problems(draft, lots)
            val next = moment.with(draft, lots)
            if (problems.isEmpty()) {
                Account.of(next.orders, next.fills)
            } else {
                assertThrows("$lots of $draft", IllegalArgumentException::class.java) {
                    Account.of(next.orders, next.fills)
                }
            }
            when (val problem = problems.singleOrNull()) {
                // What is missing is what the account would be short of.
                is OrderProblem.NotEnoughCash ->
                    assertEquals("$draft", Rupiah(0) - next.availableCash, problem.missing)

                is OrderProblem.NotEnoughLots -> if (most > Lots(0)) {
                    assertEquals("$draft", lots - most, problem.missing)
                }

                else -> assertEquals("$lots of $draft", emptyList<OrderProblem>(), problems)
            }
            "${draft.kind()} ${if (problems.isEmpty()) "accepted" else "refused"}"
        }

    private class Scene(val moment: AccountMoment) {
        val account = Account.of(moment.orders, moment.fills)

        /** The limits are those of a day that started at the price of the draft, so it is valid. */
        fun problems(draft: OrderDraft, lots: Lots): List<OrderProblem> {
            val changed = when (draft) {
                is OrderDraft.New -> draft.copy(lots = lots)
                is OrderDraft.Amend -> draft.copy(lots = lots)
            }
            return checkOrder(changed, account, DailyLimits(Price(draft.price)))
        }
    }

    /**
     * Runs [check] for a new buy, a new sell and an amend at the end of every history, at up to 30%
     * from an earlier price. It returns the name of the case, and each case must come up at least
     * 200 times, because a property says nothing about a case that never does.
     */
    private fun checkDrafts(check: Scene.(draft: OrderDraft, anyLots: Lots) -> String?) = runTest {
        val counts = mutableMapOf<String, Int>()
        val percent = Arb.int(70..130)
        checkAll(FIXED_SEED, Arb.accountHistory(), percent, Arb.lots()) { history, part, lots ->
            val scene = Scene(history.last())
            for (order in scene.moment.orders) {
                val price = Price.ceilToStep(order.limitPrice.value * part.toLong() / 100).value
                val drafts = Side.entries.map { OrderDraft.New(order.code, it, price, lots) } +
                    listOf(order).filter { it.state in AMENDABLE }
                        .map { OrderDraft.Amend(it, price, lots) }
                for (draft in drafts) {
                    scene.check(draft, lots)?.let { counts.merge(it, 1, Int::plus) }
                }
            }
        }

        // New, open and partly filled orders, for buy and sell, each with two outcomes.
        assertEquals("$counts", 12, counts.size)
        assertTrue("$counts", counts.values.all { it >= 200 })
    }

    private companion object {
        // A fixed seed gives the same histories in every run, so that a failure can be repeated.
        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1, iterations = 1_000)

        val AMENDABLE = listOf(OrderState.Open, OrderState.Partial)

        fun OrderDraft.filledLots(): Lots =
            if (this is OrderDraft.Amend) order.filledLots else Lots(0)

        fun OrderDraft.kind(): String =
            "${if (this is OrderDraft.Amend) order.state else "New"} $side"

        /** This moment after the order is sent or amended. */
        fun AccountMoment.with(draft: OrderDraft, lots: Lots): AccountMoment = when (draft) {
            is OrderDraft.New -> copy(
                orders = orders + Order(
                    clientOrderId = ClientOrderId("new"),
                    code = draft.code,
                    side = draft.side,
                    limitPrice = Price(draft.price),
                    lots = lots,
                    filledLots = Lots(0),
                    filledValue = Rupiah(0),
                    state = OrderState.Sending,
                ),
            )

            is OrderDraft.Amend -> {
                val amended = draft.order.copy(limitPrice = Price(draft.price), lots = lots)
                copy(orders = orders.map { if (it == draft.order) amended else it })
            }
        }
    }
}
