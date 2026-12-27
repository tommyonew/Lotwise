package dev.lotwise.feature.trade

import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Order
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlinx.collections.immutable.ImmutableList

/**
 * What the ticket shows. It [isFinished] when the exchange has the order or may have it: the order is
 * in Orders then, and says there what is known of it.
 */
internal data class TicketUiState(val content: TicketContent, val isFinished: Boolean)

internal sealed interface TicketContent {
    /** The quote or the account is not there yet. */
    data object Loading : TicketContent

    /** The link is down, and there has not been a quote yet. */
    data object NoConnection : TicketContent

    /**
     * [canUsePercent] is about the buttons for a part of the most possible lots. The [amounts] are
     * null while the price or the lots are not valid by themselves. The user [canEdit] until the
     * order is on its way, and again when it could not be placed.
     */
    data class Form(
        val code: StockCode,
        val name: String,
        val side: Side,
        val price: NumberInput,
        val lots: NumberInput,
        val canUsePercent: Boolean,
        val amounts: Amounts?,
        val funds: Funds,
        val isLinkUp: Boolean,
        val canEdit: Boolean,
        val message: TicketMessage?,
        val order: Order? = null,
    ) : TicketContent {
        val canPlace: Boolean
            get() = canEdit && isLinkUp && price.problems.isEmpty() && lots.problems.isEmpty()
    }

    data class Ended(val name: String, val order: Order) : TicketContent
}

/** A number that the user types: its [digits], which can be empty, and what is wrong with it. */
internal data class NumberInput(
    val digits: String,
    val problems: ImmutableList<OrderProblem>,
    val canStepDown: Boolean,
    val canStepUp: Boolean,
)

/** What the order is worth. The [total] is what a buy costs, or what a sell brings in. */
internal data class Amounts(val value: Rupiah, val fee: Rupiah, val total: Rupiah)

/** What a new order can use, and what open orders hold. */
internal sealed interface Funds {
    data class Cash(val available: Rupiah, val held: Rupiah) : Funds

    /** The lots of the stock of the ticket. */
    data class Stock(val available: Lots, val held: Lots) : Funds
}

/** Why the order could not be placed, when the numbers in the ticket are not the reason. */
internal sealed interface TicketMessage {
    data class Refused(val reason: RejectReason) : TicketMessage

    /** Without a connection, the app could not check the order, and has not sent it. */
    data object NotSent : TicketMessage

    data class ChangeRefused(val reason: RejectReason) : TicketMessage

    data object ChangeNotSent : TicketMessage

    data object FilledMeanwhile : TicketMessage

    data object NotOpen : TicketMessage

    data object MayHaveChanged : TicketMessage
}
