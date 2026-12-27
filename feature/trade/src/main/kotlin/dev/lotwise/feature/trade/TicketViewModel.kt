package dev.lotwise.feature.trade

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.Latest
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.data.OrdersAndAccount
import dev.lotwise.core.data.RejectReason
import dev.lotwise.core.data.StockDetails
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The ticket for one new order. The code and the price are not a [StockCode] and a [Price], because
 * Hilt cannot pass on a value class.
 *
 * Everything here runs on the main thread, so a tap sees what the one before it has done.
 */
@HiltViewModel(assistedFactory = TicketViewModel.Factory::class)
class TicketViewModel @AssistedInject constructor(
    @Assisted code: String,
    @Assisted side: Side,
    @Assisted price: Int?,
    private val savedState: SavedStateHandle,
    market: MarketRepository,
    private val orders: OrderRepository,
) : ViewModel() {
    private val stock = market.stocks.first { it.code.value == code }

    private val ticket = MutableStateFlow(
        Ticket(
            id = ClientOrderId(savedState[ID] ?: newId()),
            side = savedState[SIDE] ?: side,
            price = savedState[PRICE] ?: price?.toString(),
            lots = savedState[LOTS] ?: "1",
        ),
    )

    private val known: StateFlow<Known> = combine(
        market.stock(stock.code).onEach(::setStartPrice),
        // Without a quote, a lost connection is shown before the account is there.
        orders.ordersAndAccount.onEach(::findOwnOrder)
            .onStart<OrdersAndAccount?> { emit(null) },
        ::Known,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), Known(Latest(null, null), null))

    internal val uiState: StateFlow<TicketUiState> = combine(known, ticket, ::toUiState).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        TicketUiState(TicketContent.Loading, isFinished = false),
    )

    internal fun setSide(side: Side) = edit { it.copy(side = side) }

    /** Returns what the ticket keeps of the [text]. The field has to show that instead. */
    internal fun typePrice(text: String): String {
        edit { it.copy(price = digitsOf(text)) }
        return ticket.value.price.orEmpty()
    }

    /** Returns what the ticket keeps of the [text]. The field has to show that instead. */
    internal fun typeLots(text: String): String {
        edit { it.copy(lots = digitsOf(text)) }
        return ticket.value.lots
    }

    internal fun stepPrice(step: Step) = edit { ticket ->
        numbers(known.value, ticket)?.priceAfter(step)?.let { ticket.copy(price = "${it.value}") }
    }

    internal fun stepLots(step: Step) = edit { ticket ->
        numbers(known.value, ticket)?.lotsAfter(step)?.let { ticket.copy(lots = "${it.value}") }
    }

    /** Sets the lots to this [percent] of the most that are possible. */
    internal fun usePercent(percent: Int) = edit { ticket ->
        numbers(known.value, ticket)?.lotsFor(percent)?.let { ticket.copy(lots = "${it.value}") }
    }

    /** Sends the order that is in the ticket, unless one is on its way or placed already. */
    internal fun place() {
        val sent = ticket.value
        if (sent.progress !is Progress.Editing) return
        update(sent.copy(progress = Progress.Sending))
        viewModelScope.launch {
            when (val answer = orders.place(sent.id, draft(sent))) {
                // It is in Orders now, which also says when its result is unknown.
                OrderAnswer.Accepted, OrderAnswer.Unknown -> finish()

                is OrderAnswer.Problems -> resume(Progress.Editing(answer.problems))

                is OrderAnswer.Refused -> refuse(answer.reason)

                OrderAnswer.NoConnection ->
                    resume(Progress.Editing(message = TicketMessage.NotSent))
            }
        }
    }

    /** What the user does is lost while an order is on its way. A change ends all messages. */
    private fun edit(change: (Ticket) -> Ticket?) {
        val now = ticket.value
        if (now.progress !is Progress.Editing) return
        val next = change(now) ?: return
        if (next != now) update(next.copy(progress = Progress.Editing()))
    }

    private fun finish() = update(ticket.value.copy(progress = Progress.Finished))

    private fun resume(progress: Progress.Editing) = update(ticket.value.copy(progress = progress))

    /** The refused order is stored under its id, so another try needs a new one. */
    private fun refuse(reason: RejectReason) = update(
        ticket.value.copy(
            id = ClientOrderId(newId()),
            progress = Progress.Editing(message = TicketMessage.Refused(reason)),
        ),
    )

    /** A tap comes through here too, so the id is saved before its order can be stored. */
    private fun update(ticket: Ticket) {
        savedState[ID] = ticket.id.value
        savedState[SIDE] = ticket.side
        savedState[PRICE] = ticket.price
        savedState[LOTS] = ticket.lots
        this.ticket.value = ticket
    }

    private fun setStartPrice(latest: Latest<StockDetails>) {
        val last = latest.value?.quote?.price ?: return
        if (ticket.value.price == null) update(ticket.value.copy(price = "${last.value}"))
    }

    /**
     * Finds the order when the ticket comes back after the app was killed while it was on its way.
     * Otherwise, the user could change the numbers and believe that a second tap has sent them.
     */
    private fun findOwnOrder(now: OrdersAndAccount) {
        // The order is stored before the exchange answers. The answer then says more.
        if (ticket.value.progress !is Progress.Editing) return
        val own = now.orders.find { it.order.clientOrderId == ticket.value.id } ?: return
        when (val reason = own.rejectReason) {
            null -> finish()
            else -> refuse(reason)
        }
    }

    private fun toUiState(known: Known, ticket: Ticket): TicketUiState {
        val (stock, isLinkUp) = known.latest.run { value to (downSince == null) }
        val numbers = numbers(known, ticket)
        return TicketUiState(
            content = when {
                numbers != null -> form(ticket, numbers, isLinkUp)
                stock == null && !isLinkUp -> TicketContent.NoConnection
                else -> TicketContent.Loading
            },
            isFinished = ticket.progress == Progress.Finished,
        )
    }

    private fun form(ticket: Ticket, numbers: TicketNumbers, isLinkUp: Boolean) =
        TicketContent.Form(
            code = stock.code,
            name = stock.name,
            side = ticket.side,
            price = NumberInput(
                digits = ticket.price.orEmpty(),
                problems = numbers.priceProblems,
                canStepDown = numbers.priceAfter(Step.Down) != null,
                canStepUp = numbers.priceAfter(Step.Up) != null,
            ),
            lots = NumberInput(
                digits = ticket.lots,
                problems = numbers.lotsProblems,
                canStepDown = numbers.lotsAfter(Step.Down) != null,
                canStepUp = numbers.lotsAfter(Step.Up) != null,
            ),
            canUsePercent = numbers.lotsFor(percent = 100) != null,
            amounts = numbers.amounts,
            funds = numbers.funds,
            isLinkUp = isLinkUp,
            canEdit = ticket.progress is Progress.Editing,
            message = (ticket.progress as? Progress.Editing)?.message,
        )

    /** Null until everything is known that the ticket needs. */
    private fun numbers(known: Known, ticket: Ticket): TicketNumbers? {
        val quote = known.latest.value?.quote
        val account = known.now?.account
        if (quote == null || account == null || ticket.price == null) return null
        val answered = (ticket.progress as? Progress.Editing)?.problems.orEmpty()
        return TicketNumbers(draft(ticket), ticket.price.isNotEmpty(), quote, account, answered)
    }

    private fun draft(ticket: Ticket) = OrderDraft.New(
        code = stock.code,
        side = ticket.side,
        price = ticket.price.orEmpty().toNumber(),
        lots = Lots(ticket.lots.toNumber()),
    )

    @AssistedFactory
    interface Factory {
        fun create(code: String, side: Side, price: Int?): TicketViewModel
    }

    private companion object {
        const val ID = "id"
        const val SIDE = "side"
        const val PRICE = "price"
        const val LOTS = "lots"
    }
}

/**
 * What the user has put in, and what became of it. The [price] and the [lots] are the digits in the
 * fields. The price is null until the last price is known, when the ticket has to start with that.
 */
private data class Ticket(
    val id: ClientOrderId,
    val side: Side,
    val price: String?,
    val lots: String,
    val progress: Progress = Progress.Editing(),
)

private sealed interface Progress {
    /** The [problems] and the [message] are from the last try. */
    data class Editing(
        val problems: List<OrderProblem> = emptyList(),
        val message: TicketMessage? = null,
    ) : Progress

    data object Sending : Progress

    data object Finished : Progress
}

private fun newId() = UUID.randomUUID().toString()

/** What the ticket knows of the market and the account, which comes later than the first quote. */
private class Known(val latest: Latest<StockDetails>, val now: OrdersAndAccount?)
