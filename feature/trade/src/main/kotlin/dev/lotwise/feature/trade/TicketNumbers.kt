package dev.lotwise.feature.trade

import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.model.Account
import dev.lotwise.core.model.DailyLimits
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.model.OrderProblem.LotsOutOfRange
import dev.lotwise.core.model.OrderProblem.OffStep
import dev.lotwise.core.model.OrderProblem.OutsideLimits
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.buyCharge
import dev.lotwise.core.model.checkOrder
import dev.lotwise.core.model.maxOrderLots
import dev.lotwise.core.model.sellProceeds
import dev.lotwise.core.model.times
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/** With more digits, a number would not always fit an Int. */
private const val MAX_DIGITS = 9

/** What a step button does to a number. */
internal enum class Step { Down, Up }

/**
 * The digits that a field keeps of a [text] that was typed or pasted. Some keyboards have the digits
 * of another script, so those count too.
 */
internal fun digitsOf(text: String): String {
    val digits = text.mapNotNull { it.digitToIntOrNull() }.joinToString("")
    // A 0 that stands alone is a number, and not one in front of a number.
    return digits.trimStart('0').ifEmpty { digits.take(1) }.take(MAX_DIGITS)
}

/** The number of a field. An empty one counts as 0, which is never a valid price or number of lots. */
internal fun String.toNumber(): Int = toIntOrNull() ?: 0

/**
 * What follows from the [draft] in the ticket, the [quote] and the [account]. The rules are all in
 * `:core:model`, and this only asks them.
 *
 * [hasPrice] is false while the field of the price is empty. The [answered] problems are those that
 * the repository has found in the same draft. It can know of a newer quote or account.
 *
 * An order that the draft amends must be from the same moment as the [account].
 */
internal class TicketNumbers(
    val draft: OrderDraft,
    private val hasPrice: Boolean,
    private val quote: StockQuote,
    private val account: Account,
    answered: List<OrderProblem>,
) {
    private val limits = DailyLimits(quote.reference)

    /** The order that the draft amends. */
    val order: Order? = (draft as? OrderDraft.Amend)?.order

    private val filledLots = order?.filledLots ?: Lots(0)

    private val found = checkOrder(draft, account, limits)

    /** The answered problems of a kind that is not found here as well. */
    val onlyAnswered: List<OrderProblem> =
        answered.filter { old -> found.none { it::class == old::class } }

    private val problems = found + onlyAnswered

    val priceProblems: ImmutableList<OrderProblem> =
        problems.filter { it is OffStep || it is OutsideLimits }.toImmutableList()

    val lotsProblems: ImmutableList<OrderProblem> = (problems - priceProblems).toImmutableList()

    /**
     * Those of the lots that are not filled yet. Null for numbers that cannot be an order. Their
     * product may not even fit a Long.
     */
    val amounts: Amounts? =
        if (priceProblems.isEmpty() && problems.none { it is LotsOutOfRange }) {
            val price = Price(draft.price)
            val lots = draft.lots - filledLots
            val value = price * lots
            // The fee runs on the total of the order, so that of the rest is not one of its own.
            val filledValue = order?.filledValue ?: Rupiah(0)
            when (draft.side) {
                Side.Buy -> buyCharge(filledValue, price, lots)
                    .let { cost -> Amounts(value, fee = cost - value, total = cost) }

                Side.Sell -> sellProceeds(filledValue, price, lots)
                    .let { net -> Amounts(value, fee = value - net, total = net) }
            }
        } else {
            null
        }

    /** What the order itself holds is available, because the amend replaces it (SPEC.md §4.5). */
    val funds: Funds = when (draft.side) {
        Side.Buy -> {
            val own = order?.heldCash ?: Rupiah(0)
            Funds.Cash(account.availableCash + own, held = account.heldCash - own)
        }

        Side.Sell -> {
            val own = order?.heldLots ?: Lots(0)
            val position = account.position(draft.code)
            Funds.Stock(position.availableLots + own, held = position.heldLots - own)
        }
    }

    /** The price after a [step], or null when the step changes nothing. */
    fun priceAfter(step: Step): Price? {
        val next = when {
            !hasPrice -> quote.price

            // The next valid price, also from a number that is not one itself.
            step == Step.Up -> Price.ceilToStep(draft.price + 1L)

            else -> Price.floorToStep(draft.price - 1L) ?: limits.lower
        }
        return next.coerceIn(limits.lower, limits.upper)
            .takeIf { !hasPrice || it.value != draft.price }
    }

    /** The lots after a [step], or null when the step changes nothing. */
    fun lotsAfter(step: Step): Lots? {
        // The check knows how many lots an order can have, and says so for 0 lots.
        val none = when (draft) {
            is OrderDraft.New -> draft.copy(lots = Lots(0))
            is OrderDraft.Amend -> draft.copy(lots = Lots(0))
        }
        val range = checkOrder(none, account, limits)
            .firstNotNullOf { it as? LotsOutOfRange }
        val next = when (step) {
            Step.Down -> draft.lots.value - 1
            Step.Up -> draft.lots.value + 1
        }
        return Lots(next.coerceIn(range.lowest.value, range.highest.value))
            .takeIf { it != draft.lots }
    }

    /**
     * This [percent] of the most lots that are possible, but at least one that is not filled yet. Null
     * when that is not possible.
     */
    fun lotsFor(percent: Int): Lots? {
        // How many lots the cash is enough for depends on the price. For a sell, it does not matter.
        if (draft.side == Side.Buy && priceProblems.isNotEmpty()) return null
        val most = maxOrderLots(draft, account).value
        return if (most == 0) null else Lots(maxOf(most * percent / 100, filledLots.value + 1))
    }
}

/** The ticket with these numbers. The [price] and the [lots] are the digits in its fields. */
internal fun TicketNumbers.toForm(
    name: String,
    price: String,
    lots: String,
    progress: Progress,
    isLinkUp: Boolean,
): TicketContent.Form {
    val canEdit = progress is Progress.Editing

    // An order that is found after a new start is in the account, and would be its own problem.
    fun shown(problems: ImmutableList<OrderProblem>) = if (canEdit) problems else persistentListOf()
    return TicketContent.Form(
        code = draft.code,
        name = name,
        side = draft.side,
        price = NumberInput(
            digits = price,
            problems = shown(priceProblems),
            canStepDown = priceAfter(Step.Down) != null,
            canStepUp = priceAfter(Step.Up) != null,
        ),
        lots = NumberInput(
            digits = lots,
            problems = shown(lotsProblems),
            canStepDown = lotsAfter(Step.Down) != null,
            canStepUp = lotsAfter(Step.Up) != null,
        ),
        canUsePercent = lotsFor(percent = 100) != null,
        amounts = amounts,
        funds = funds,
        isLinkUp = isLinkUp,
        canEdit = canEdit,
        message = (progress as? Progress.Editing)?.message,
        order = order,
    )
}
