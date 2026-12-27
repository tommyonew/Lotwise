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
    fun `the most lots have no problem, and one lot more has one`() = checkDrafts { case ->
        val isPossible = case.draft.lots > case.filledLots && case.draft.lots <= case.most

        assertEquals("$case", isPossible, case.problems.isEmpty())
    }

    @Test
    fun `an order has no problem exactly when the account can hold it`() = checkDrafts { case ->
        val lots = case.draft.lots
        if (lots <= case.filledLots || lots > Lots(50_000)) return@checkDrafts

        val next = case.nextMoment()
        if (case.problems.isEmpty()) {
            Account.of(next.orders, next.fills)
        } else {
            assertThrows("$case", IllegalArgumentException::class.java) {
                Account.of(next.orders, next.fills)
            }
            when (val problem = case.problems.single()) {
                // The cash that the account would be short of.
                is OrderProblem.NotEnoughCash ->
                    assertEquals("$case", Rupiah(0) - next.availableCash, problem.missing)

                is OrderProblem.NotEnoughLots ->
                    assertEquals("$case", lots - case.most, problem.missing)

                else -> throw AssertionError("$case")
            }
        }
    }

    private data class Case(val moment: AccountMoment, val draft: OrderDraft) {
        private val account = Account.of(moment.orders, moment.fills)
        val most = maxOrderLots(draft, account)
        val filledLots = if (draft is OrderDraft.Amend) draft.order.filledLots else Lots(0)

        /** The limits are those of a day that started at the price of the draft, so it is valid. */
        val problems = checkOrder(draft, account, DailyLimits(Price(draft.price)))

        /** What the case is about, for example "Partial Buy, refused". */
        val name = (if (draft is OrderDraft.Amend) "${draft.order.state}" else "New") +
            " ${draft.side}, " + (if (problems.isEmpty()) "accepted" else "refused")

        fun with(lots: Lots): Case = when (draft) {
            is OrderDraft.New -> copy(draft = draft.copy(lots = lots))
            is OrderDraft.Amend -> copy(draft = draft.copy(lots = lots))
        }

        /** The moment after the order is sent or amended. */
        fun nextMoment(): AccountMoment = when (draft) {
            is OrderDraft.New -> moment.copy(
                orders = moment.orders + Order(
                    clientOrderId = ClientOrderId("new"),
                    code = draft.code,
                    side = draft.side,
                    limitPrice = Price(draft.price),
                    lots = draft.lots,
                    filledLots = Lots(0),
                    filledValue = Rupiah(0),
                    state = OrderState.Sending,
                ),
            )

            is OrderDraft.Amend -> {
                val amended = draft.order.copy(limitPrice = Price(draft.price), lots = draft.lots)
                moment.copy(orders = moment.orders.map { if (it == draft.order) amended else it })
            }
        }
    }

    /**
     * Runs [check] for a new buy, a new sell and an amend of every open order, at every moment of
     * the histories. The prices are up to 30% from an earlier one. The lots are the most that are
     * possible, one more, and any number.
     *
     * Then it checks that each kind of case came up at least 200 times, because a property says
     * nothing about a case that never does.
     */
    private fun checkDrafts(check: (Case) -> Unit) = runTest {
        val counts = mutableMapOf<String, Int>()
        val percent = Arb.int(70..130)
        checkAll(FIXED_SEED, Arb.accountHistory(), percent, Arb.lots()) { history, part, lots ->
            for (moment in history.filter { it.orders.isNotEmpty() }) {
                val open = moment.orders.filter { it.state in AMENDABLE }
                val last = moment.orders.last()
                val drafts = open.map { OrderDraft.Amend(it, it.priceAt(part), lots) } +
                    Side.entries.map { OrderDraft.New(last.code, it, last.priceAt(part), lots) }
                for (draft in drafts) {
                    val any = Case(moment, draft)
                    val next = maxOf(any.most, any.filledLots) + Lots(1)
                    for (case in listOf(any, any.with(any.most), any.with(next))) {
                        check(case)
                        counts.merge(case.name, 1, Int::plus)
                    }
                }
            }
        }

        // New, open and partly filled orders, for buy and sell, accepted and refused.
        assertEquals("$counts", 12, counts.size)
        assertTrue("$counts", counts.values.all { it >= 200 })
    }

    private companion object {
        // A fixed seed gives the same histories in every run, so that a failure can be repeated.
        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1, iterations = 1_000)

        val AMENDABLE = listOf(OrderState.Open, OrderState.Partial)

        fun Order.priceAt(percent: Int): Int =
            Price.ceilToStep(limitPrice.value * percent.toLong() / 100).value
    }
}
