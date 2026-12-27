package dev.lotwise.core.model

import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.list
import kotlin.random.Random

/**
 * All orders and all fills up to one moment.
 *
 * What is available is worked out from the totals of the orders and not fill by fill. So it can
 * check an [Account], which is a fold over the fills.
 */
data class AccountMoment(val orders: List<Order>, val fills: List<Fill>) {
    val availableCash: Rupiah
        get() = orders.fold(Rupiah(100_000_000)) { cash, order ->
            when (order.side) {
                Side.Buy -> cash - buyCost(order.filledValue + order.limitPrice * order.openLots())
                Side.Sell -> cash + sellNet(order.filledValue)
            }
        }

    fun availableLots(code: StockCode): Lots {
        val changes = orders.filter { it.code == code }.map {
            if (it.side == Side.Buy) it.filledLots.value else -(it.filledLots + it.openLots()).value
        }
        return Lots(changes.sum())
    }

    private fun Order.openLots(): Lots = if (state.holdsCashOrLots) remainingLots else Lots(0)
}

/**
 * The moments of a valid history, from an empty account on. Between two moments one order is
 * placed, answered, filled or cancelled, or the session ends. So there is at most one new fill.
 * Two moments are equal when there was nothing to do.
 *
 * No order needs more cash or lots than are available when it is placed, and no fill is worse than
 * the limit. No order is amended.
 */
fun Arb.Companion.accountHistory(): Arb<List<AccountMoment>> = arbitrary { source ->
    val prices = Arb.list(Arb.price(), 1..4).bind()
    val stocks = listOf("AAAAA", "BBBBB", "CCCCC", "DDDDD").map { StockCode(it) }.zip(prices)
    val start = AccountMoment(orders = emptyList(), fills = emptyList())
    generateSequence(start) { it.next(stocks, source.random) }
        .take(source.random.nextInt(1, MOST_MOMENTS + 1))
        .toList()
}

private const val MOST_MOMENTS = 100

private fun AccountMoment.next(
    stocks: List<Pair<StockCode, Price>>,
    random: Random,
): AccountMoment {
    val sending = orders.filter { it.state == OrderState.Sending }.randomOrNull(random)
    val atExchange = orders.filter { it.state.holdsCashOrLots && it.state != OrderState.Sending }
    val target = atExchange.randomOrNull(random)

    return when (random.nextInt(20)) {
        in 0..2 -> placed(stocks, random)

        in 3..8 -> sending?.let {
            changed(it, if (random.nextInt(10) == 0) OrderEvent.Refused else OrderEvent.Accepted)
        }

        in 9..17 -> target?.let { filled(it, random) }

        18 -> target?.let { changed(it, OrderEvent.Cancel) }

        else -> copy(
            orders = orders.map { if (it in atExchange) it.after(OrderEvent.SessionEnd) else it },
        )
    } ?: placed(stocks, random) ?: this
}

private fun AccountMoment.changed(order: Order, event: OrderEvent): AccountMoment =
    copy(orders = orders.map { if (it == order) order.after(event) else it })

private fun AccountMoment.filled(order: Order, random: Random): AccountMoment {
    // Half of the fills are at the limit, and the others are up to 10% better for the user.
    val better = if (random.nextBoolean()) random.nextInt(11) else 0
    val price = when (order.side) {
        Side.Buy -> Price.floorToStep(order.limitPrice.value * (100L - better) / 100) ?: Price(50)
        Side.Sell -> Price.ceilToStep(order.limitPrice.value * (100L + better) / 100)
    }
    val lots = random.lotsUpTo(order.remainingLots)
    return changed(order, OrderEvent.Fill(price, lots))
        .copy(fills = fills + Fill(order.clientOrderId, price, lots))
}

/** This moment with a new order, or null when there is nothing left to buy or to sell with. */
private fun AccountMoment.placed(
    stocks: List<Pair<StockCode, Price>>,
    random: Random,
): AccountMoment? {
    val (code, usualPrice) = stocks.random(random)
    val limit = Price.ceilToStep(usualPrice.value * random.nextLong(70, 131) / 100)
    val owned = availableLots(code)
    val side = if (owned > Lots(0) && random.nextInt(5) < 3) Side.Sell else Side.Buy
    val most = if (side == Side.Sell) owned else maxLots(limit, availableCash)
    if (most == Lots(0)) return null

    val order = Order(
        clientOrderId = ClientOrderId("order-${orders.size + 1}"),
        code = code,
        side = side,
        limitPrice = limit,
        lots = random.lotsUpTo(minOf(most, Lots(50_000))),
        filledLots = Lots(0),
        filledValue = Rupiah(0),
        state = OrderState.Sending,
    )
    return copy(orders = orders + order)
}

/** 1 lot, where rounding matters most, a few lots, any number of lots, or all of them. */
private fun Random.lotsUpTo(most: Lots): Lots = when (nextInt(5)) {
    0 -> Lots(1)
    1 -> Lots(nextInt(1, minOf(most.value, 10) + 1))
    2 -> Lots(nextInt(1, most.value + 1))
    else -> most
}
