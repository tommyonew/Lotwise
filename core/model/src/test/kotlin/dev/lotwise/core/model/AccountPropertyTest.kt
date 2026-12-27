package dev.lotwise.core.model

import io.kotest.common.ExperimentalKotest
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.checkAll
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P1, P2 and the other rules of SPEC.md §4.4, over 1,000 random histories. */
class AccountPropertyTest {
    @Test
    fun `P1 - cash and all bases are the starting cash and the realised profit`() =
        checkHistories { history ->
            for (moment in history.moments) {
                val account = moment.account()
                val bases = account.positions.fold(Rupiah(0)) { sum, row -> sum + row.basis }

                assertEquals(Rupiah(100_000_000) + account.realisedProfit, account.cash + bases)
            }
        }

    @Test
    fun `P2 - a fill never lowers the available cash`() = checkHistories { history ->
        for (step in history.fills) {
            val before = step.before.account().availableCash
            val after = step.after.account().availableCash

            assertTrue("${step.fill}: $before, then $after", after >= before)
        }
    }

    @Test
    fun `the account fits the totals of the orders, and a sold stock leaves nothing`() =
        checkHistories { history ->
            for (moment in history.moments) {
                val account = moment.account()
                assertEquals(moment.availableCash, account.availableCash)

                for (code in moment.orders.map { it.code }.distinct()) {
                    val position = account.position(code)
                    val isOwned = position.lots > Lots(0)
                    assertEquals(moment.availableLots(code), account.availableLots(code))
                    assertEquals("$position", isOwned, position.basis > Rupiah(0))
                    assertEquals("$position", isOwned, position in account.positions)
                }
            }
        }

    @Test
    fun `every basis and the realised profit are those of decimal arithmetic`() =
        checkHistories { history ->
            for (step in history.fills) {
                val account = step.after.account()
                val expected = DecimalBooks(step.after)

                assertEquals(expected.bases, account.positions.associate { it.code to it.basis })
                assertEquals(expected.realisedProfit, account.realisedProfit)
            }
        }

    /**
     * Runs [check] on 1,000 histories. Then it checks that each of [CASES] is in at least 200 of
     * them, because a property says nothing about a case that never comes up.
     */
    private fun checkHistories(check: (History) -> Unit) = runTest {
        val counts = CASES.keys.associateWith { 0 }.toMutableMap()
        checkAll(FIXED_SEED, Arb.accountHistory()) { moments ->
            val history = History(moments)
            check(history)
            for ((name, isIn) in CASES) {
                if (isIn(history)) counts[name] = counts.getValue(name) + 1
            }
        }

        assertTrue("Histories with each case: $counts", counts.values.all { it >= 200 })
    }

    private class History(val moments: List<AccountMoment>) {
        val orders = moments.last().orders
        val fills = moments.zipWithNext { before, after -> FillStep(before, after) }
            .filter { it.after.fills.size > it.before.fills.size }
        val buys = fills.filter { it.order.side == Side.Buy }
        val sells = fills.filter { it.order.side == Side.Sell }

        fun hasPartlyFilled(state: OrderState): Boolean =
            orders.any { it.state == state && it.filledLots > Lots(0) }
    }

    /** What a fill changed. [order] and [position] are from before it. */
    private class FillStep(val before: AccountMoment, val after: AccountMoment) {
        val fill by lazy { after.fills.last() }
        val order by lazy { before.orders.first { it.clientOrderId == fill.clientOrderId } }
        val position by lazy { before.account().position(order.code) }
        val hasOtherOpenOrders get() = before.orders.count { it.state.holdsCashOrLots } > 1
    }

    /**
     * The bases and the profit of SPEC.md §4.4 once more, but in decimals that are rounded by the
     * Java library. P1 cannot see a wrong rounding, because the same amount leaves the basis and
     * the profit.
     */
    private class DecimalBooks(moment: AccountMoment) {
        private val lots = mutableMapOf<StockCode, BigDecimal>()
        private val costs = mutableMapOf<StockCode, BigDecimal>()
        private var profit = BigDecimal.ZERO

        val bases get() = costs.filterValues { it.signum() != 0 }.mapValues { it.value.toRupiah() }
        val realisedProfit get() = profit.toRupiah()

        init {
            val orders = moment.orders.associateBy { it.clientOrderId }
            val values = mutableMapOf<ClientOrderId, BigDecimal>()
            for (fill in moment.fills) {
                val order = orders.getValue(fill.clientOrderId)
                val old = values[fill.clientOrderId] ?: BigDecimal.ZERO
                val new = old + BigDecimal(fill.price.value) * BigDecimal(100 * fill.lots.value)
                values[fill.clientOrderId] = new

                val count = BigDecimal(fill.lots.value)
                val owned = lots[order.code] ?: BigDecimal.ZERO
                val cost = costs[order.code] ?: BigDecimal.ZERO
                if (order.side == Side.Buy) {
                    lots[order.code] = owned + count
                    costs[order.code] = cost + (new + percent("0.15", new)) -
                        (old + percent("0.15", old))
                } else {
                    val removed = (cost * count).divide(owned, 0, RoundingMode.HALF_UP)
                    lots[order.code] = owned - count
                    costs[order.code] = cost - removed
                    profit += (new - percent("0.25", new)) - (old - percent("0.25", old)) - removed
                }
            }
        }

        private fun percent(rate: String, value: BigDecimal): BigDecimal =
            (value * BigDecimal(rate)).movePointLeft(2).setScale(0, RoundingMode.HALF_UP)

        private fun BigDecimal.toRupiah() = Rupiah(longValueExact())
    }

    private companion object {
        // A fixed seed gives the same histories in every run, so that a failure can be repeated.
        @OptIn(ExperimentalKotest::class)
        val FIXED_SEED = PropTestConfig(seed = 1, iterations = 1_000)

        val CASES = mapOf<String, (History) -> Boolean>(
            "fills of several stocks" to {
                it.fills.distinctBy { step -> step.order.code }.size > 1
            },
            "buy fill next to other open orders" to {
                it.buys.any { step -> step.hasOtherOpenOrders }
            },
            "sell fill next to other open orders" to {
                it.sells.any { step -> step.hasOtherOpenOrders }
            },
            // An order that comes back after a fill of another one.
            "alternating fills" to { history ->
                val ids = history.fills.map { it.fill.clientOrderId }
                ids.zipWithNext().count { (id, next) -> id != next } >= ids.distinct().size
            },
            "partial fill" to {
                it.fills.any { step -> step.fill.lots < step.order.remainingLots }
            },
            "buy fill below the limit" to {
                it.buys.any { step -> step.fill.price < step.order.limitPrice }
            },
            "cancel after a partial fill" to { it.hasPartlyFilled(OrderState.Cancelled) },
            "expiry after a partial fill" to { it.hasPartlyFilled(OrderState.Expired) },
            "sell of a part" to {
                it.sells.any { step -> step.fill.lots < step.position.lots }
            },
            "sell of everything" to {
                it.sells.any { step -> step.fill.lots == step.position.lots }
            },
            // Of more than 1 lot, because rounding lot by lot would be right for 1.
            "rounded basis of several lots" to {
                it.sells.any { step ->
                    val scaled = step.position.basis.value * step.fill.lots.value
                    step.fill.lots > Lots(1) && scaled % step.position.lots.value != 0L
                }
            },
        )

        fun AccountMoment.account(): Account = Account.of(orders, fills)
    }
}
