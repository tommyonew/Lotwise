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
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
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

    internal val uiState: StateFlow<TicketUiState> =
        combine(known.onEach(::forgetFoundProblems), ticket, ::toUiState).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            TicketUiState(TicketContent.Loading, isFinished = false),
        )

    private var isReported = false

    init {
        // The system can save the ticket now and kill the app right after a tap, with nothing saved in
        // between. The ticket has to find its order then.
        savedState[ID] = ticket.value.id.value
    }

    internal fun setSide(side: Side) = edit { it.copy(side = side) }

    // All that changes a number returns what the ticket has then, and the field shows that at once.
    // If it waited for the next state, it could show another number than the one that a tap sends.

    internal fun typePrice(text: String) = editPrice { it.copy(price = digitsOf(text)) }

    internal fun typeLots(text: String) = editLots { it.copy(lots = digitsOf(text)) }

    internal fun stepPrice(step: Step) = editPrice { ticket ->
        numbers(known.value, ticket)?.priceAfter(step)?.let { ticket.copy(price = "${it.value}") }
    }

    internal fun stepLots(step: Step) = editLots { ticket ->
        numbers(known.value, ticket)?.lotsAfter(step)?.let { ticket.copy(lots = "${it.value}") }
    }

    /** Sets the lots to this [percent] of the most that are possible. */
    internal fun usePercent(percent: Int) = editLots { ticket ->
        numbers(known.value, ticket)?.lotsFor(percent)?.let { ticket.copy(lots = "${it.value}") }
    }

    /** Sends the order that is in the ticket, unless one is on its way or placed already. */
    internal fun place() {
        val sent = ticket.value
        if (sent.progress !is Progress.Editing) return
        update(sent.copy(progress = Progress.Sending, knownAtTap = known.value))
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

    /**
     * Calls [onPlaced] the first time only. A finished ticket can be drawn again, as in a new
     * activity, and its caller would then close something else. After a new start of the app it calls
     * again, because the ticket is open again too.
     */
    internal fun reportOnce(onPlaced: () -> Unit) {
        if (isReported) return
        isReported = true
        onPlaced()
    }

    private fun editPrice(change: (Ticket) -> Ticket?): String {
        edit(change)
        return ticket.value.price.orEmpty()
    }

    private fun editLots(change: (Ticket) -> Ticket?): String {
        edit(change)
        return ticket.value.lots
    }

    /** What the user does is lost while an order is on its way. A change ends all messages. */
    private fun edit(change: (Ticket) -> Ticket?) {
        val now = ticket.value
        if (now.progress !is Progress.Editing) return
        val next = change(now) ?: return
        if (next != now) update(next.copy(progress = Progress.Editing()))
    }

    private fun finish() = update(ticket.value.copy(progress = Progress.Finished))

    private fun resume(progress: Progress.Editing, id: ClientOrderId = ticket.value.id) {
        update(ticket.value.copy(id = id, progress = progress, knownAtTap = null))
        forgetFoundProblems(known.value)
    }

    /** The refused order is stored under its [id], so another try needs a new one. */
    private fun refuse(reason: RejectReason, id: ClientOrderId = ticket.value.id) = resume(
        Progress.Editing(message = TicketMessage.Refused(reason)),
        id = idAfter(id),
    )

    /**
     * An answered problem that the ticket now finds itself is no longer needed, because the ticket also
     * sees when it is solved. The old answer would come back then.
     */
    private fun forgetFoundProblems(known: Known) {
        val progress = ticket.value.progress as? Progress.Editing ?: return
        val left = numbers(known, ticket.value)?.onlyAnswered ?: return
        if (left != progress.problems) {
            update(ticket.value.copy(progress = progress.copy(problems = left)))
        }
    }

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
     *
     * The ticket may have been saved before a refusal, so this goes on to the last try. It does not
     * wait for the next value, because there may never be one.
     */
    private fun findOwnOrder(now: OrdersAndAccount) {
        // The order is stored before the exchange answers. The answer then says more.
        if (ticket.value.progress !is Progress.Editing) return
        val last = generateSequence(ticket.value.id, ::idAfter)
            .map { id -> now.orders.find { it.order.clientOrderId == id } }
            .takeWhile { it != null }
            .lastOrNull() ?: return
        when (val reason = last.rejectReason) {
            null -> finish()
            else -> refuse(reason, last.order.clientOrderId)
        }
    }

    private fun toUiState(known: Known, ticket: Ticket): TicketUiState {
        val (stock, isLinkUp) = known.latest.run { value to (downSince == null) }
        val numbers = numbers(ticket.knownAtTap ?: known, ticket)
        return TicketUiState(
            content = when {
                numbers != null -> form(ticket, numbers, isLinkUp)
                stock == null && !isLinkUp -> TicketContent.NoConnection
                else -> TicketContent.Loading
            },
            isFinished = ticket.progress == Progress.Finished,
        )
    }

    private fun form(
        ticket: Ticket,
        numbers: TicketNumbers,
        isLinkUp: Boolean,
    ): TicketContent.Form {
        val canEdit = ticket.progress is Progress.Editing

        // An order that is found after a new start is in the account, and would be its own problem.
        fun shown(problems: ImmutableList<OrderProblem>) =
            if (canEdit) problems else persistentListOf()
        return TicketContent.Form(
            code = stock.code,
            name = stock.name,
            side = ticket.side,
            price = NumberInput(
                digits = ticket.price.orEmpty(),
                problems = shown(numbers.priceProblems),
                canStepDown = numbers.priceAfter(Step.Down) != null,
                canStepUp = numbers.priceAfter(Step.Up) != null,
            ),
            lots = NumberInput(
                digits = ticket.lots,
                problems = shown(numbers.lotsProblems),
                canStepDown = numbers.lotsAfter(Step.Down) != null,
                canStepUp = numbers.lotsAfter(Step.Up) != null,
            ),
            canUsePercent = numbers.lotsFor(percent = 100) != null,
            amounts = numbers.amounts,
            funds = numbers.funds,
            isLinkUp = isLinkUp,
            canEdit = canEdit,
            message = (ticket.progress as? Progress.Editing)?.message,
        )
    }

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
 *
 * From the tap on, the ticket goes on showing what was [knownAtTap]. The account holds the cash or the
 * lots of the order very soon, and the ticket would count them twice.
 */
private data class Ticket(
    val id: ClientOrderId,
    val side: Side,
    val price: String?,
    val lots: String,
    val progress: Progress = Progress.Editing(),
    val knownAtTap: Known? = null,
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

/**
 * The id for another try after the order with this [id] was refused. It follows from the [id], so that
 * a ticket that comes back with an old one finds the orders after it.
 */
private fun idAfter(id: ClientOrderId) =
    ClientOrderId(UUID.nameUUIDFromBytes(id.value.toByteArray()).toString())

/** What the ticket knows of the market and the account, which comes later than the first quote. */
private class Known(val latest: Latest<StockDetails>, val now: OrdersAndAccount?)
